package com.ondaradio.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.media.AudioManager;
import android.media.audiofx.DynamicsProcessing;
import android.os.Build;
import android.os.Bundle;

import androidx.core.app.NotificationCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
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
@UnstableApi
public class PlaybackService extends MediaSessionService {

    public static final String ACTION_PLAY_STATION = "com.ondaradio.app.PLAY_STATION";
    public static final String ACTION_PLAY_URL = "com.ondaradio.app.PLAY_URL";
    public static final String ACTION_SET_EQ = "com.ondaradio.app.SET_EQ";
    public static final String ACTION_UPDATE_METADATA = "com.ondaradio.app.UPDATE_METADATA";
    public static final String EXTRA_MEDIA_TITLE = "media_title";
    public static final String EXTRA_MEDIA_ARTIST = "media_artist";
    public static final String EXTRA_MEDIA_ARTWORK = "media_artwork";
    public static final String EXTRA_EQ_ENABLED = "eq_enabled";
    public static final String EXTRA_EQ_BANDS = "eq_bands";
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

    private static volatile PlaybackService instance;
    public static PlaybackService getInstance() { return instance; }

    private MediaSession session;
    private ExoPlayer player;
    private Callback callback;
    private DynamicsProcessing dynamicsProcessing;
    private int audioSessionId = 0;
    private boolean eqEnabled = false;
    private float[] eqGains = new float[]{0,0,0,0,0,0,0,0,0,0};
    private static final float[] EQ_FREQUENCIES = new float[]{31.25f,62.5f,125f,250f,500f,1000f,2000f,4000f,8000f,16000f};

    private Station currentStation;
    private List<Station> variants = new ArrayList<>();
    private String lastMetaTitle = "";
    private String lastMetaSubtitle = "";
    // Paso 49: ultima cancion notificada; no reenviar duplicados a la Activity.
    private String lastNotifiedSong = null;
    private int variantIndex = -1;
    private int netRetries = 0;
    private static final int MAX_NET_RETRY = 3;

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int state) {
            CrashDiagnostics.record("player.state", "state=" + state + " playing=" + (player != null && player.isPlaying()) + " playWhenReady=" + (player != null && player.getPlayWhenReady()));
            boolean playing = player != null && player.isPlaying();
            String title = currentStation != null ? currentStation.name : "";
            // Los metadatos pertenecen al servicio/sesion, no a la Activity.
            // Deben actualizarse aunque la interfaz este detenida o destruida.
            if (state == Player.STATE_READY && player != null && player.getPlayWhenReady()) {
                netRetries = 0;
                updateMediaMetadata(title, "", null);
            }
            if (callback != null) callback.onStateChanged(playing, title);
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            CrashDiagnostics.recordException("player.error", "code=" + error.errorCode + " name=" + error.getErrorCodeName(), error);
            if (callback != null) callback.onError("Error de señal (" + errorTypeName(error) + ")");
            // salto automatico: reintento de red (RB failStep) y luego siguiente variante
            int code = error.errorCode;
            boolean isNet = code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                    || code == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                    || code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED;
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
            case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS:
            case PlaybackException.ERROR_CODE_IO_UNSPECIFIED:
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
        instance = this;
        CrashDiagnostics.record("service.onCreate", "playback service created");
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
        initializeAudioEffects();

        android.content.Intent launch = new android.content.Intent(this, MainActivity.class);
        launch.setFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
        android.app.PendingIntent sessionActivity = android.app.PendingIntent.getActivity(this, 1002, launch,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
        session = new MediaSession.Builder(this, player).setSessionActivity(sessionActivity).build();
    }


    private void initializeAudioEffects() {
        if (Build.VERSION.SDK_INT < 28 || player == null) return;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            if (am == null) return;
            audioSessionId = am.generateAudioSessionId();
            if (audioSessionId <= 0) return;
            player.setAudioSessionId(audioSessionId);

            android.content.SharedPreferences p = getSharedPreferences("ondaradio", MODE_PRIVATE);
            eqEnabled = p.getBoolean("eq_enabled", false);
            String saved = p.getString("eq_bands", "0,0,0,0,0,0,0,0,0,0");
            String[] parts = saved.split(",");
            for (int i = 0; i < eqGains.length && i < parts.length; i++) {
                try { eqGains[i] = Math.max(-12f, Math.min(12f, Float.parseFloat(parts[i]))); }
                catch (Exception ignored) { eqGains[i] = 0f; }
            }
            createDynamicsProcessing();
        } catch (Throwable e) {
            android.util.Log.w("OndaRadio", "No se pudo inicializar el ecualizador", e);
            dynamicsProcessing = null;
        }
    }

    private void createDynamicsProcessing() {
        if (Build.VERSION.SDK_INT < 28 || audioSessionId <= 0) return;
        try {
            DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, EQ_FREQUENCIES.length);
            for (int i = 0; i < EQ_FREQUENCIES.length; i++) {
                eq.setBand(i, new DynamicsProcessing.EqBand(true, EQ_FREQUENCIES[i], eqGains[i]));
            }
            DynamicsProcessing.Config cfg = new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2, false, 0, false, 0, true, EQ_FREQUENCIES.length, false)
                    .setPostEqByChannelIndex(0, eq)
                    .setPostEqByChannelIndex(1, eq)
                    .build();
            if (dynamicsProcessing != null) {
                dynamicsProcessing.release();
                dynamicsProcessing = null;
            }
            dynamicsProcessing = new DynamicsProcessing(0, audioSessionId, cfg);
            dynamicsProcessing.setEnabled(eqEnabled);
        } catch (Throwable e) {
            android.util.Log.w("OndaRadio", "DynamicsProcessing no disponible", e);
            dynamicsProcessing = null;
        }
    }

    private void applyEqualizerSettings(boolean enabled, float[] gains) {
        eqEnabled = enabled;
        if (gains != null && gains.length == EQ_FREQUENCIES.length) {
            for (int i = 0; i < eqGains.length; i++) {
                eqGains[i] = Math.max(-12f, Math.min(12f, gains[i]));
            }
        }
        StringBuilder encoded = new StringBuilder();
        for (int i = 0; i < eqGains.length; i++) {
            if (i > 0) encoded.append(',');
            encoded.append(eqGains[i]);
        }
        getSharedPreferences("ondaradio", MODE_PRIVATE).edit()
                .putBoolean("eq_enabled", eqEnabled)
                .putString("eq_bands", encoded.toString())
                .apply();

        if (dynamicsProcessing == null) {
            createDynamicsProcessing();
            return;
        }
        try {
            for (int ch = 0; ch < 2; ch++) {
                for (int i = 0; i < EQ_FREQUENCIES.length; i++) {
                    dynamicsProcessing.setPostEqBandByChannelIndex(
                            ch, i, new DynamicsProcessing.EqBand(true, EQ_FREQUENCIES[i], eqGains[i]));
                }
            }
            dynamicsProcessing.setEnabled(eqEnabled);
        } catch (Throwable e) {
            android.util.Log.w("OndaRadio", "No se pudo aplicar el ecualizador", e);
        }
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
            } else if (ACTION_SET_EQ.equals(action)) {
                boolean enabled = intent.getBooleanExtra(EXTRA_EQ_ENABLED, false);
                float[] gains = intent.getFloatArrayExtra(EXTRA_EQ_BANDS);
                applyEqualizerSettings(enabled, gains);
            } else if (ACTION_UPDATE_METADATA.equals(action)) {
                updateMediaMetadata(intent.getStringExtra(EXTRA_MEDIA_TITLE),
                        intent.getStringExtra(EXTRA_MEDIA_ARTIST), intent.getByteArrayExtra(EXTRA_MEDIA_ARTWORK));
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
        CrashDiagnostics.record("playback.stationSelected", "stationPresent=" + (station != null) + " variants=" + (variantList == null ? 0 : variantList.size()));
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
        lastNotifiedSong = null; // Paso 49: nueva emisora, permitir reaviso
        playUrl(station.effectiveUrl(), station);
    }

    private int indexOfUrl(String url) {
        for (int i = 0; i < variants.size(); i++) {
            if (url.equals(variants.get(i).effectiveUrl())) return i;
        }
        return -1;
    }

    private void playUrl(String url, Station station) {
        CrashDiagnostics.record("playback.streamAttempt", "stationPresent=" + (station != null) + " variantIndex=" + variantIndex);
        if (player == null || url == null || url.isEmpty()) return;
        try { player.stop(); } catch (Exception ignored) {}
        MediaItem item = new MediaItem.Builder()
                .setUri(url)
                .setMediaMetadata(new MediaMetadata.Builder()
                        .setTitle(station != null && station.name != null ? station.name : "Radio")
                        .setDisplayTitle(station != null && station.name != null ? station.name : "Radio")
                        .setArtist("En vivo · OndaRadio")
                        .build())
                .build();
        player.setMediaItem(item);
        player.prepare();
        player.setPlayWhenReady(true);
        updateMediaMetadata(station != null ? station.name : "Radio", "", null);
        // MediaSessionService administra la notificación y el estado foreground.
        // No llamar a startForeground() manualmente: el gestor interno de Media3
        // debe conocer el estado foreground para conservar el servicio al quitar
        // la tarea de Recientes (onTaskRemoved).
    }

    private void playNextVariant() {
        CrashDiagnostics.record("playback.variantFallback", "variantIndex=" + variantIndex + " variantCount=" + (variants == null ? 0 : variants.size()));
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

    public void updateMediaMetadata(String title, String artist, byte[] artwork) {
        String safeTitle = title;
        if (safeTitle == null || safeTitle.trim().isEmpty()) {
            safeTitle = currentStation != null ? currentStation.name : "OndaRadio";
        }
        String safeArtist = artist == null ? "" : artist.trim();
        lastMetaTitle = safeTitle;
        lastMetaSubtitle = safeArtist;
        if (player == null || player.getCurrentMediaItem() == null) return;
        try {
            MediaItem currentItem = player.getCurrentMediaItem();
            MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                    .setTitle(safeTitle)
                    .setDisplayTitle(safeTitle)
                    .setArtist(safeArtist.isEmpty() ? "En vivo · OndaRadio" : safeArtist);
            if (artwork != null && artwork.length > 0 && artwork.length <= 512 * 1024) {
                metadata.setArtworkData(artwork, 3);
            } else if (currentItem.mediaMetadata.artworkData != null) {
                metadata.setArtworkData(currentItem.mediaMetadata.artworkData, currentItem.mediaMetadata.artworkDataType);
            }
            MediaItem updated = currentItem.buildUpon().setMediaMetadata(metadata.build()).build();
            int index = player.getCurrentMediaItemIndex();
            if (index >= 0) player.replaceMediaItem(index, updated);
            CrashDiagnostics.record("mediaSession.metadataUpdated", "titleLength=" + safeTitle.length()
                    + " artistLength=" + safeArtist.length() + " artwork=" + (artwork != null && artwork.length > 0));
        } catch (Exception error) {
            CrashDiagnostics.recordException("mediaSession.metadata.error", error);
        }
    }

    public void notifySong(String songTitle) {
        CrashDiagnostics.record("metadata.song", "titleLength=" + (songTitle == null ? 0 : songTitle.length()));
        // Paso 49: corta el bucle metadata.song. La Activity reenviaba la
        // misma cancion en cada applySong; si ya es la notificada, no se
        // vuelve a avisar (evita el eco onSongChanged -> applySong -> aqui).
        if (songTitle != null && songTitle.equals(lastNotifiedSong)) return;
        lastNotifiedSong = songTitle;
        if (callback != null) callback.onSongChanged(songTitle);
        String stationName = currentStation != null ? currentStation.name : "OndaRadio";
        updateMediaMetadata(songTitle != null && !songTitle.isEmpty() ? songTitle : stationName,
                songTitle != null && !songTitle.isEmpty() ? stationName : "", null);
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
    public void onTaskRemoved(Intent rootIntent) {
        CrashDiagnostics.record("service.onTaskRemoved", "playerPresent=" + (player != null) + " playing=" + (player != null && player.isPlaying()));
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        CrashDiagnostics.record("service.onDestroy", "playerPresent=" + (player != null) + " playing=" + (player != null && player.isPlaying()));
        handler.removeCallbacksAndMessages(null);
        if (session != null) {
            session.release();
            session = null;
        }
        if (dynamicsProcessing != null) {
            try { dynamicsProcessing.setEnabled(false); dynamicsProcessing.release(); } catch (Exception ignored) {}
            dynamicsProcessing = null;
        }
        if (player != null) {
            player.removeListener(playerListener);
            player.release();
            player = null;
        }
        if (instance == this) instance = null;
        super.onDestroy();
    }
}
