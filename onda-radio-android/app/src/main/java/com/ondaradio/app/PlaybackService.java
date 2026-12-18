package com.ondaradio.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

import androidx.core.app.NotificationCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import java.util.ArrayList;
import java.util.List;

/**
 * Servicio de reproduccion (MediaSession): ExoPlayer detras, notificacion
 * en pantalla bloqueada y controles del sistema. Sin CORS, sin pestanas.
 * Los fallos saltan solos a la siguiente variante (failStep equivalente).
 */
public class PlaybackService extends MediaSessionService {

    public static final String ACTION_PLAY_STATION = "com.ondaradio.app.PLAY_STATION";
    public static final String ACTION_PLAY_URL = "com.ondaradio.app.PLAY_URL";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_UUID = "uuid";
    public static final String EXTRA_HLS = "hls";
    public static final String EXTRA_VARIANTS = "variants";

    public interface Callback {
        void onStateChanged(boolean playing, String title);
        void onError(String message);
        void onSongChanged(String title);
    }

    private MediaSession session;
    private ExoPlayer player;
    private Callback callback;

    private Station currentStation;
    private List<Station> variants = new ArrayList<>();
    private int variantIndex = -1;
    private int netRetries = 0;
    private static final int MAX_NET_RETRY = 3;

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int state) {
            if (callback == null) return;
            boolean playing = player != null && player.isPlaying();
            String title = currentStation != null ? currentStation.name : "";
            callback.onStateChanged(playing, title);
            if (state == Player.STATE_READY && player != null && player.getPlayWhenReady()) {
                netRetries = 0;
                updateMediaMetadata(title, "");
            }
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            if (callback != null) callback.onError("Error de señal (" + errorTypeName(error) + ")");
            // salto automatico: reintento de red (RB failStep) y luego siguiente variante
            int code = error.errorCode;
            boolean isNet = code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                    || code == PlaybackException.ERROR_CODE_IO_TIMEOUT
                    || code == PlaybackException.ERROR_CODE_IO_FAILED_HTTP_DATA_SOURCE_OPEN;
            if (isNet && netRetries < MAX_NET_RETRY) {
                netRetries++;
                long wait = (long) (Math.pow(2, netRetries) * 1000);
                handler.postDelayed(() -> {
                    if (player != null && currentStation != null) playUrl(currentStation.effectiveUrl(), currentStation);
                }, wait);
                return;
            }
            playNextVariant();
        }

        @Override
        public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
            if (callback != null) {
                boolean playing = player != null && player.isPlaying();
                callback.onStateChanged(playing, currentStation != null ? currentStation.name : "");
            }
        }
    };

    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());

    private String errorTypeName(PlaybackException e) {
        switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
            case PlaybackException.ERROR_CODE_IO_TIMEOUT:
            case PlaybackException.ERROR_CODE_IO_FAILED_HTTP_DATA_SOURCE_OPEN:
                return "red";
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED:
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED:
            case PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED:
                return "formato";
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FAILED:
                return "codec";
            default:
                return "desconocido";
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("OndaRadio/1.0 (Android)")
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(true);

        DefaultMediaSourceFactory mediaFactory = new DefaultMediaSourceFactory(this)
                .setDataSourceFactory(httpFactory);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(mediaFactory)
                .build();
        player.addListener(playerListener);

        session = new MediaSession.Builder(this, player).build();
    }

    private void createChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel("playback", "Reproducción", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("OndaRadio sonando");
        nm.createNotificationChannel(ch);
    }

    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo controllerInfo) {
        return session;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_PLAY_STATION.equals(action)) {
                playStationFromIntent(intent);
            } else if (ACTION_PLAY_URL.equals(action)) {
                String url = intent.getStringExtra(EXTRA_URL);
                String name = intent.getStringExtra(EXTRA_NAME);
                if (url != null && !url.isEmpty()) {
                    Station s = new Station();
                    s.name = name != null ? name : "Radio";
                    s.url = url;
                    s.hls = intent.getIntExtra(EXTRA_HLS, 0);
                    playStation(s, null);
                }
            }
        }
        return super.onStartCommand(intent, flags, startId);
    }

    private void playStationFromIntent(Intent intent) {
        Station s = new Station();
        s.name = intent.getStringExtra(EXTRA_NAME);
        s.url = intent.getStringExtra(EXTRA_URL);
        s.uuid = intent.getStringExtra(EXTRA_UUID);
        s.hls = intent.getIntExtra(EXTRA_HLS, 0);
        ArrayList<String> vars = intent.getStringArrayListExtra(EXTRA_VARIANTS);
        List<Station> varList = null;
        if (vars != null && !vars.isEmpty()) {
            varList = new ArrayList<>();
            for (String u : vars) {
                if (u == null || u.isEmpty()) continue;
                Station v = new Station();
                v.name = s.name;
                v.url = u;
                v.uuid = s.uuid;
                varList.add(v);
            }
        }
        playStation(s, varList);
    }

    public void setCallback(Callback cb) {
        this.callback = cb;
    }

    public Callback getCallback() {
        return callback;
    }

    public Station currentStation() {
        return currentStation;
    }

    public ExoPlayer player() {
        return player;
    }

    public void playStation(Station station, List<Station> variantList) {
        if (station == null || station.effectiveUrl() == null || station.effectiveUrl().isEmpty()) return;
        currentStation = station;
        variants = variantList != null ? new ArrayList<>(variantList) : new ArrayList<>();
        if (!variants.contains(station)) {
            // asegurar que la estacion actual esta en la lista de variantes
            boolean found = false;
            String cur = station.effectiveUrl();
            for (Station v : variants) if (cur.equals(v.effectiveUrl())) { found = true; break; }
            if (!found) variants.add(0, station);
        }
        variantIndex = indexOfUrl(station.effectiveUrl());
        netRetries = 0;
        playUrl(station.effectiveUrl(), station);
    }

    private int indexOfUrl(String url) {
        for (int i = 0; i < variants.size(); i++) {
            if (url.equals(variants.get(i).effectiveUrl())) return i;
        }
        return -1;
    }

    private void playUrl(String url, Station station) {
        if (player == null || url == null || url.isEmpty()) return;
        try { player.stop(); } catch (Exception ignored) {}
        MediaItem item = new MediaItem.Builder()
                .setUri(url)
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(station != null && station.name != null ? station.name : "Radio")
                        .setDisplayTitle(station != null && station.name != null ? station.name : "Radio")
                        .build())
                .build();
        player.setMediaItem(item);
        player.prepare();
        player.setPlayWhenReady(true);
        updateMediaMetadata(station != null ? station.name : "", "");
        startForegroundNotification(station);
    }

    private void playNextVariant() {
        if (variants == null || variants.isEmpty()) return;
        int next = variantIndex + 1;
        if (next < variants.size()) {
            variantIndex = next;
            Station nxt = variants.get(next);
            if (nxt.effectiveUrl().equals(currentStation != null ? currentStation.effectiveUrl() : "")) {
                playNextVariant();
                return;
            }
            currentStation = nxt;
            netRetries = 0;
            handler.postDelayed(() -> playUrl(nxt.effectiveUrl(), nxt), 350);
        } else if (callback != null) {
            callback.onError("Ninguna señal respondió");
        }
    }

    public void play() {
        if (player != null) player.setPlayWhenReady(true);
    }

    public void pause() {
        if (player != null) player.setPlayWhenReady(false);
    }

    public boolean isPlaying() {
        return player != null && player.isPlaying();
    }

    public Station nextVariantStation() {
        if (variants == null || variantIndex + 1 >= variants.size()) return null;
        return variants.get(variantIndex + 1);
    }

    public int variantIndex() {
        return variantIndex;
    }

    public List<Station> variants() {
        return variants;
    }

    private void updateMediaMetadata(String title, String subtitle) {
        if (player == null || session == null) return;
        try {
            MediaMetadata md = new MediaMetadata.Builder()
                    .setTitle(title != null && !title.isEmpty() ? title : "OndaRadio")
                    .setDisplayTitle(title != null && !title.isEmpty() ? title : "OndaRadio")
                    .setSubtitle(subtitle != null ? subtitle : "")
                    .build();
            player.setMediaMetadata(md);
        } catch (Exception ignored) {
        }
    }

    public void notifySong(String songTitle) {
        if (callback != null) callback.onSongChanged(songTitle);
        String stationName = currentStation != null ? currentStation.name : "OndaRadio";
        updateMediaMetadata(songTitle != null && !songTitle.isEmpty() ? songTitle : stationName,
                songTitle != null && !songTitle.isEmpty() ? stationName : "");
    }

    private void startForegroundNotification(Station station) {
        try {
            Intent launch = new Intent(this, MainActivity.class);
            launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, 0, launch,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            String title = station != null && station.name != null ? station.name : "OndaRadio";
            Notification n = new NotificationCompat.Builder(this, "playback")
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle(title)
                    .setContentText("En vivo · OndaRadio")
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .build();

            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1001, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(1001, n);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (session != null) {
            session.release();
            session = null;
        }
        if (player != null) {
            player.removeListener(playerListener);
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // seguir sonando con la app cerrada (como un reproductor)
        super.onTaskRemoved(rootIntent);
    }
}
