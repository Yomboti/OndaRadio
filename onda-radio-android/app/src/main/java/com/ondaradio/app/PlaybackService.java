package com.ondaradio.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.audiofx.DynamicsProcessing;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.Bundle;

import androidx.core.app.NotificationCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import org.json.JSONObject;
import org.json.JSONArray;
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
    public static final String ACTION_SET_PARAM_EQ = "com.ondaradio.app.SET_PARAM_EQ"; /* Paso60 */
    public static final String EXTRA_PARAM_EQ_JSON = "param_eq_json"; /* Paso60 */
    public static final String EXTRA_EQ_ENABLED = "eq_enabled";
    public static final String EXTRA_EQ_BANDS = "eq_bands";
    public static final String EXTRA_EQ_PREAMP = "eq_preamp"; /* Paso72 */
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_UUID = "uuid";
    public static final String EXTRA_HLS = "hls";
    public static final String EXTRA_VARIANTS = "variants";
    /* Paso67: reproductor persistente tipo Poweramp (notificacion con controles) */
    public static final String ACTION_TOGGLE_PLAY = "com.ondaradio.app.TOGGLE_PLAY";
    public static final String ACTION_STOP_PLAYBACK = "com.ondaradio.app.STOP_PLAYBACK";
    public static final String ACTION_PREV_STATION = "com.ondaradio.app.PREV_STATION"; /* Paso74 */
    public static final String ACTION_NEXT_STATION = "com.ondaradio.app.NEXT_STATION"; /* Paso74 */
    private static final int NOTIF_ID = 1001; /* Paso67 */

    /** Binder local: permite enlazar la Activity y recibir callbacks reales. */
    public class LocalBinder extends Binder {
        public PlaybackService getService() { return PlaybackService.this; }
    }

    private final LocalBinder binder = new LocalBinder();

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    public interface Callback {
        void onStateChanged(boolean playing, String title);
        void onError(String message);
        void onSongChanged(String title);
        default void onNavStation(int dir) {} /* Paso74 */
    }

    private MediaSession session;
    private ExoPlayer player;
    private Callback callback;
    private DynamicsProcessing dynamicsProcessing;
    private float eqPreampDb = 0f; /* Paso72 */
    private int audioSessionId = 0;
    private boolean eqEnabled = false;
    private ParametricEqAudioProcessor parametricEqProcessor; /* Paso60 */
    private boolean parametricEqEnabled = false; /* Paso60 */
    private float[] eqGains = new float[]{0,0,0,0,0,0,0,0,0,0};
    private static final float[] EQ_FREQUENCIES = new float[]{31.25f,62.5f,125f,250f,500f,1000f,2000f,4000f,8000f,16000f};

    private Station currentStation;
    private List<Station> variants = new ArrayList<>();
    private String lastMetaTitle = "";
    private String lastMetaSubtitle = "";
    private volatile android.graphics.Bitmap lastArtwork = null; /* Paso67 caratula en la notificacion */
    private final Object artworkLock = new Object(); /* Paso67 */
    // Paso 49: ultima cancion notificada; no reenviar duplicados a la Activity.
    private String lastNotifiedSong = null;
    private int variantIndex = -1;
    private int netRetries = 0;
    private static final int MAX_NET_RETRY = 3;

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int state) {
            CrashDiagnostics.record("player.state", "state=" + state + " playing=" + (player != null && player.isPlaying()) + " playWhenReady=" + (player != null && player.getPlayWhenReady()));
            if (callback == null) return;
            boolean playing = player != null && player.isPlaying();
            String title = currentStation != null ? currentStation.name : "";
            callback.onStateChanged(playing, title);
            refreshNotification(); /* Paso67: icono play/pausa al dia */
            if (state == Player.STATE_READY && player != null && player.getPlayWhenReady()) {
                netRetries = 0;
                updateMediaMetadata(title, "");
            }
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
        CrashDiagnostics.record("service.onCreate", "playback service created");
        createChannel();

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("OndaRadio/1.0 (Android)")
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(true);

        DefaultMediaSourceFactory mediaFactory = new DefaultMediaSourceFactory(this)
                .setDataSourceFactory(httpFactory);

        parametricEqProcessor = new ParametricEqAudioProcessor(); /* Paso60 */
        loadParametricEqSettings(); /* Paso60 */
        applyPreampVolume(); /* Paso72 */
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this) {
            @Override
            protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput,
                                               boolean enableAudioTrackPlaybackParams) {
                return new DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(new AudioProcessor[]{parametricEqProcessor})
                        .build();
            }
        };
        player = new ExoPlayer.Builder(this, renderersFactory)
                .setMediaSourceFactory(mediaFactory)
                .build();
        player.addListener(playerListener);
        initializeAudioEffects();

        session = new MediaSession.Builder(this, player).build();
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
            eqPreampDb = p.getFloat("eq_preamp", 0f); /* Paso72 */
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
            dynamicsProcessing.setEnabled(eqEnabled && !parametricEqEnabled); /* Paso60 */
        } catch (Throwable e) {
            android.util.Log.w("OndaRadio", "DynamicsProcessing no disponible", e);
            dynamicsProcessing = null;
        }
    }

    private void applyPreampVolume() { /* Paso72: Preamp = volumen del reproductor */
        try { if (player != null) player.setVolume((float) Math.pow(10.0, eqPreampDb / 20.0)); } catch (Exception ignored) {}
    }

    private void applyEqualizerSettings(boolean enabled, float[] gains) {
        eqEnabled = enabled;
        if (eqEnabled) deactivateParametricEq(); /* Paso60 */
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
                .putFloat("eq_preamp", eqPreampDb) /* Paso72 */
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
            dynamicsProcessing.setEnabled(eqEnabled && !parametricEqEnabled); /* Paso60 */
        } catch (Throwable e) {
            android.util.Log.w("OndaRadio", "No se pudo aplicar el ecualizador", e);
        }
        applyPreampVolume(); /* Paso72 */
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
            } else if (ACTION_TOGGLE_PLAY.equals(action)) { /* Paso67 */
                if (player != null) { if (player.isPlaying()) player.setPlayWhenReady(false); else player.setPlayWhenReady(true); }
                refreshNotification(); /* Paso67 */
            } else if (ACTION_PREV_STATION.equals(action)) { /* Paso74 */
                if (callback != null) callback.onNavStation(-1);
            } else if (ACTION_NEXT_STATION.equals(action)) { /* Paso74 */
                if (callback != null) callback.onNavStation(1);
            } else if (ACTION_STOP_PLAYBACK.equals(action)) { /* Paso67 */
                if (player != null) { player.setPlayWhenReady(false); player.stop(); }
                stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE); /* Paso67 */
            } else if (ACTION_SET_PARAM_EQ.equals(action)) { /* Paso60 */
                applyParametricEqJson(intent.getStringExtra(EXTRA_PARAM_EQ_JSON), true);
            } else if (ACTION_SET_EQ.equals(action)) {
                boolean enabled = intent.getBooleanExtra(EXTRA_EQ_ENABLED, false);
                float[] gains = intent.getFloatArrayExtra(EXTRA_EQ_BANDS);
                eqPreampDb = intent.getFloatExtra(EXTRA_EQ_PREAMP, eqPreampDb); /* Paso72 */
                applyEqualizerSettings(enabled, gains);
            }
        }
        return android.app.Service.START_STICKY; /* Paso62 */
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
        MediaMetadata.Builder mmb = new MediaMetadata.Builder()
                .setTitle(station != null && station.name != null ? station.name : "Radio")
                .setDisplayTitle(station != null && station.name != null ? station.name : "Radio");
        synchronized (artworkLock) { /* Paso67: caratula real (rescate PR#8, tope 512KB) */
            if (lastArtwork != null) {
                try {
                    java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                    Bitmap scaled = lastArtwork;
                    if (scaled.getWidth() > 512 || scaled.getHeight() > 512) scaled = Bitmap.createScaledBitmap(lastArtwork, 512, 512, true);
                    scaled.compress(Bitmap.CompressFormat.JPEG, 80, baos);
                    byte[] ab = baos.toByteArray();
                    if (ab.length <= 512 * 1024) mmb.setArtworkData(ab, MediaMetadata.PICTURE_TYPE_FRONT_COVER);
                } catch (Exception ignored) {}
            }
        }
        MediaItem item = new MediaItem.Builder()
                .setUri(url)
                .setMediaMetadata(mmb.build())
                .build();
        player.setMediaItem(item);
        player.prepare();
        player.setPlayWhenReady(true);
        updateMediaMetadata(station != null ? station.name : "", "");
        // Paso61: notificacion foreground propia (titulo/cancion) — en MIUI la
        // notificacion automatica de Media3 no aparecia en la bandeja.
        startForegroundNotification(station);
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

    private void updateMediaMetadata(String title, String subtitle) {
        lastMetaTitle = title;
        lastMetaSubtitle = subtitle;
        /* Paso67 (rescate PR#8): escribir titulo/artista/caratula en el MediaItem
           para que el sistema (y Poweramp) los vean; sin bloquear la UI. */
        try {
            if (player != null && currentStation != null) {
                MediaMetadata.Builder b = new MediaMetadata.Builder()
                        .setTitle(title != null && !title.isEmpty() ? title : currentStation.name)
                        .setArtist(subtitle);
                synchronized (artworkLock) {
                    if (lastArtwork != null) {
                        try {
                            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                            Bitmap scaled = lastArtwork;
                            if (scaled.getWidth() > 512 || scaled.getHeight() > 512) scaled = Bitmap.createScaledBitmap(lastArtwork, 512, 512, true);
                            scaled.compress(Bitmap.CompressFormat.JPEG, 80, baos);
                            byte[] ab = baos.toByteArray();
                            if (ab.length <= 512 * 1024) b.setArtworkData(ab, MediaMetadata.PICTURE_TYPE_FRONT_COVER);
                        } catch (Exception ignored) {}
                    }
                }
                player.replaceMediaItem(player.getCurrentMediaItemIndex(),
                        player.getCurrentMediaItem().buildUpon().setMediaMetadata(b.build()).build());
                CrashDiagnostics.record("mediaSession.metadataUpdated", "titleLength=" + (title == null ? 0 : title.length()));
            }
        } catch (Exception ignored) {}
    }

    /** Paso67: la Activity entrega la caratula ya descargada (sin red aqui). */
    public void setArtwork(Bitmap bmp) {
        synchronized (artworkLock) { lastArtwork = bmp; }
        updateMediaMetadata(lastMetaTitle, lastMetaSubtitle);
        refreshNotification();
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
                songTitle != null && !songTitle.isEmpty() ? stationName : "");
        startForegroundNotification(currentStation); /* Paso61 */
    }

    private Bitmap scaleArtwork(Bitmap src) { /* Paso74: max 320dp como Poweramp (compat_notification_large_icon) */
        if (src == null) return null;
        try {
            float d = getResources().getDisplayMetrics().density;
            int maxPx = (int) (320 * d);
            if (src.getWidth() <= maxPx && src.getHeight() <= maxPx) return src;
            float s = Math.min((float) maxPx / Math.max(1, src.getWidth()), (float) maxPx / Math.max(1, src.getHeight()));
            return Bitmap.createScaledBitmap(src, Math.max(1, (int) (src.getWidth() * s)), Math.max(1, (int) (src.getHeight() * s)), true);
        } catch (Exception ignored) { return src; }
    }

    private void startForegroundNotification(Station station) {
        /* Paso67: reproductor persistente estilo Poweramp (caratula + titulo +
           artista + botones Play/Pause y Stop); la MediaSession alimenta los
           controles del sistema y esta notificacion se queda fija. */
        refreshNotification();
    }

    private Notification buildPlayerNotification() {
        Intent launch = new Intent(this, MainActivity.class);
        launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, launch,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent toggle = new Intent(this, PlaybackService.class).setAction(ACTION_TOGGLE_PLAY);
        PendingIntent piToggle = PendingIntent.getService(this, 1, toggle,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, PlaybackService.class).setAction(ACTION_STOP_PLAYBACK);
        PendingIntent piStop = PendingIntent.getService(this, 2, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        boolean playing = player != null && player.isPlaying();
        String title = (lastMetaTitle != null && !lastMetaTitle.isEmpty()) ? lastMetaTitle
                : (currentStation != null && currentStation.name != null ? currentStation.name : "OndaRadio");
        String sub = (lastMetaSubtitle != null && !lastMetaSubtitle.isEmpty()) ? lastMetaSubtitle : "En vivo · OndaRadio";
        Bitmap art;
        synchronized (artworkLock) { art = lastArtwork; }
        /* Paso74: notificacion estilo reproductor Poweramp (caratula grande 320dp max real, 4 acciones) */
        Intent prev = new Intent(this, PlaybackService.class).setAction(ACTION_PREV_STATION);
        PendingIntent piPrev = PendingIntent.getService(this, 3, prev, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent next = new Intent(this, PlaybackService.class).setAction(ACTION_NEXT_STATION);
        PendingIntent piNext = PendingIntent.getService(this, 4, next, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder nb = new NotificationCompat.Builder(this, "playback")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setLargeIcon(scaleArtwork(art)) /* Paso74 */
                .setContentTitle(title)
                .setContentText(sub)
                .setSubText("OndaRadio")
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .addAction(android.R.drawable.ic_media_previous, "Anterior", piPrev)
                .addAction(playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        playing ? "Pausar" : "Reproducir", piToggle)
                .addAction(android.R.drawable.ic_media_next, "Siguiente", piNext)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Detener", piStop);
        /* Paso68b: el MediaStyle de Poweramp NO compila en Media3 1.4.1
           (getSessionCompat no es publico y el Token legacy no convierte,
           errores reales del CI 50668545460). Se queda la notificacion con
           caratula grande + botones Play/Pause y Detener de Paso67, que si
           compila; el estilo reproductor del sistema lo expone la propia
           MediaSessionService en pantalla de bloqueo. */
        return nb.build();
    }

    private void refreshNotification() {
        try {
            Notification n = buildPlayerNotification();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            CrashDiagnostics.recordException("notification.playerError", "refresh failed", e);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        CrashDiagnostics.record("service.onTaskRemoved", "playerPresent=" + (player != null) + " playing=" + (player != null && player.isPlaying()));
        // Paso62: no detener al quitar de Recientes; la radio sigue sonando.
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
        super.onDestroy();
    }
    private void loadParametricEqSettings() {
        String saved = getSharedPreferences("ondaradio", MODE_PRIVATE)
                .getString("eq_parametric", "{\"enabled\":false,\"preampDb\":0,\"bands\":[]}");
        applyParametricEqJson(saved, false);
    }

    private void applyParametricEqJson(String json, boolean persist) {
        try {
            JSONObject root = new JSONObject(json == null ? "{}" : json);
            parametricEqEnabled = root.optBoolean("enabled", false);
            float preampDb = (float) root.optDouble("preampDb", 0.0);
            JSONArray rows = root.optJSONArray("bands");
            ArrayList<ParametricEqAudioProcessor.Band> bands = new ArrayList<>();
            if (rows != null) {
                for (int i = 0; i < rows.length() && i < 16; i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row == null) continue;
                    String type = row.optString("type", ParametricEqAudioProcessor.PEAK)
                            .toLowerCase(java.util.Locale.ROOT);
                    float frequency = (float) row.optDouble("frequencyHz", 1000);
                    float gain = (float) row.optDouble("gainDb", 0);
                    float q = (float) row.optDouble("q", 1);
                    float slope = (float) row.optDouble("slope", 1);
                    if (frequency < 10 || frequency > 24000) continue;
                    bands.add(new ParametricEqAudioProcessor.Band(type, frequency, gain, q, slope));
                }
            }
            if (parametricEqProcessor != null) {
                parametricEqProcessor.setConfiguration(parametricEqEnabled, preampDb,
                        bands.toArray(new ParametricEqAudioProcessor.Band[0]));
            }
            if (parametricEqEnabled) {
                eqEnabled = false;
                getSharedPreferences("ondaradio", MODE_PRIVATE).edit()
                        .putBoolean("eq_enabled", false).apply();
            }
            if (dynamicsProcessing != null) dynamicsProcessing.setEnabled(eqEnabled && !parametricEqEnabled);
            if (persist) {
                getSharedPreferences("ondaradio", MODE_PRIVATE).edit()
                        .putString("eq_parametric", root.toString()).apply();
            }
        } catch (Exception e) {
            android.util.Log.w("OndaRadio", "Perfil paramétrico inválido; se mantiene el audio sin ese perfil", e);
            parametricEqEnabled = false;
            if (parametricEqProcessor != null) {
                parametricEqProcessor.setConfiguration(false, 0f, new ParametricEqAudioProcessor.Band[0]);
            }
        }
    }

    private void deactivateParametricEq() {
        if (!parametricEqEnabled) return;
        try {
            String saved = getSharedPreferences("ondaradio", MODE_PRIVATE)
                .getString("eq_parametric", "{\"enabled\":false,\"preampDb\":0,\"bands\":[]}");
            JSONObject root = new JSONObject(saved);
            root.put("enabled", false);
            applyParametricEqJson(root.toString(), true);
        } catch (Exception ignored) {
            parametricEqEnabled = false;
            if (parametricEqProcessor != null) {
                parametricEqProcessor.setConfiguration(false, 0f, new ParametricEqAudioProcessor.Band[0]);
            }
        }
    }


}

