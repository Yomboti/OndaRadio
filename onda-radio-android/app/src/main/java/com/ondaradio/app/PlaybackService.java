package com.ondaradio.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.Context;
import android.media.AudioManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.audiofx.DynamicsProcessing;
import android.os.Build;
import android.os.Bundle;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

import androidx.core.app.NotificationCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.CommandButton;
import androidx.media3.session.MediaNotification;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import androidx.media3.session.MediaStyleNotificationHelper.MediaStyle;
import com.google.common.collect.ImmutableList;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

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
    public static final String ACTION_SET_PARAM_EQ = "com.ondaradio.app.SET_PARAM_EQ";
    public static final String ACTION_SET_SLEEP_TIMER = "com.ondaradio.app.SET_SLEEP_TIMER";
    public static final String EXTRA_SLEEP_MINUTES = "sleep_minutes";
    public static final String ACTION_UPDATE_METADATA = "com.ondaradio.app.UPDATE_METADATA";
    public static final String EXTRA_EQ_ENABLED = "eq_enabled";
    public static final String EXTRA_EQ_BANDS = "eq_bands";
    public static final String EXTRA_PARAM_EQ_JSON = "param_eq_json";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_UUID = "uuid";
    public static final String EXTRA_HLS = "hls";
    public static final String EXTRA_VARIANTS = "variants";
    public static final String EXTRA_TAGS = "tags";
    public static final String EXTRA_HOMEPAGE = "homepage";
    public static final String EXTRA_FAVICON = "favicon";
    public static final String EXTRA_META_TITLE = "meta_title";
    public static final String EXTRA_META_SUBTITLE = "meta_subtitle";
    public static final String EXTRA_META_ARTWORK = "meta_artwork";

    public interface Callback {
        void onStateChanged(boolean playing, String title);
        void onError(String message);
        void onSongChanged(String title);
    }

    private MediaSession session;
    private ExoPlayer player;
    private Callback callback;
    private DynamicsProcessing dynamicsProcessing;
    private ParametricEqAudioProcessor parametricEqProcessor;
    private boolean parametricEqEnabled = false;
    private int audioSessionId = 0;
    private boolean eqEnabled = false;
    private float[] eqGains = new float[]{0,0,0,0,0,0,0,0,0,0};
    private static final float[] EQ_FREQUENCIES = new float[]{31.25f,62.5f,125f,250f,500f,1000f,2000f,4000f,8000f,16000f};

    private Station currentStation;
    // El servicio es el propietario del lector ICY: debe sobrevivir a la Activity.
    private IcyReader serviceIcyReader;
    private long serviceIcyGeneration = 0;
    private StationMetadataPoller serviceMetadataPoller;
    private long serviceMetadataGeneration = 0;
    private volatile long lastIcyMetadataAtMs = 0L;
    private List<Station> variants = new ArrayList<>();
    private String lastMetaTitle = "";
    private String lastMetaSubtitle = "";
    private String lastMetaSource = "icy";
    private volatile Bitmap notificationArtwork;
    private String notificationArtworkUrl = "";
    private long notificationArtworkGeneration = 0;
    private int variantIndex = -1;
    private int netRetries = 0;
    private boolean lastFailurePermanentHttp = false;
    private Runnable bufferingWatchdog;
    private int bufferingRetries = 0;
    private static final int MAX_BUFFERING_RETRIES = 2;
    private static final long BUFFERING_TIMEOUT_MS = 30_000L;
    private long playbackGeneration = 0;
    private static final int MAX_NET_RETRY = 3;

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
            CrashDiagnostics.record("player.playWhenReady",
                    "value=" + playWhenReady + " reason=" + reason
                            + " generation=" + playbackGeneration);
            if (playWhenReady && player != null
                    && player.getPlaybackState() == Player.STATE_BUFFERING) {
                scheduleBufferingWatchdog();
            } else if (!playWhenReady) {
                cancelBufferingWatchdog();
            }
            if (callback != null) {
                boolean playing = player != null && player.isPlaying();
                callback.onStateChanged(playing, currentStation != null ? currentStation.name : "");
            }
        }

        @Override
        public void onPlaybackStateChanged(int state) {
            boolean playing = player != null && player.isPlaying();
            CrashDiagnostics.record("player.state",
                    "state=" + state + " playing=" + playing
                            + " playWhenReady=" + (player != null && player.getPlayWhenReady())
                            + " generation=" + playbackGeneration);
            String title = currentStation != null ? currentStation.name : "";
            if (callback != null) callback.onStateChanged(playing, title);
            if (state == Player.STATE_BUFFERING && player != null && player.getPlayWhenReady()) {
                scheduleBufferingWatchdog();
            } else if (state == Player.STATE_READY) {
                cancelBufferingWatchdog();
                bufferingRetries = 0;
                if (player != null && player.getPlayWhenReady()) {
                    netRetries = 0;
                    // No reemplazar aquí la metadata: el lector ICY puede haber
                    // publicado ya título/artista de la canción antes de STATE_READY.
                    // La metadata inicial de emisora se establece en playUrl(); la
                    // metadata musical solo debe cambiar desde notifySong().
                }
            } else if (state == Player.STATE_IDLE) {
                cancelBufferingWatchdog();
            }
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            int httpStatus = findHttpStatusCode(error);
            CrashDiagnostics.record("player.error",
                    "code=" + error.errorCode
                            + " name=" + error.getErrorCodeName()
                            + " http=" + httpStatus
                            + " generation=" + playbackGeneration
                            + " variant=" + variantIndex);
            String detail = httpStatus > 0 ? "HTTP " + httpStatus : errorTypeName(error);
            if (callback != null) callback.onError("Error de señal (" + detail + ")");

            // Un error solo puede recuperar la señal que lo produjo. Una selección
            // nueva invalida todos los callbacks de recuperación pendientes.
            handler.removeCallbacksAndMessages(null);
            bufferingWatchdog = null;
            final long generation = playbackGeneration;
            final Station failedStation = currentStation;
            final String failedUrl = failedStation != null ? failedStation.effectiveUrl() : "";

            // 401/403/404 y otros rechazos permanentes no mejoran repitiendo la
            // misma URL: se salta directamente a la siguiente variante.
            boolean permanentHttpFailure = httpStatus == 401 || httpStatus == 403
                    || httpStatus == 404 || httpStatus == 410 || httpStatus == 415
                    || httpStatus == 416 || httpStatus == 451;
            lastFailurePermanentHttp = permanentHttpFailure;
            boolean retryableHttpFailure = httpStatus == 408 || httpStatus == 425
                    || httpStatus == 429 || (httpStatus >= 500 && httpStatus <= 599);
            int code = error.errorCode;
            boolean retryableNetworkFailure = httpStatus < 0
                    && (code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                    || code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED);
            boolean shouldRetry = !permanentHttpFailure
                    && (retryableHttpFailure || retryableNetworkFailure);
            CrashDiagnostics.record("player.recoveryDecision",
                    "http=" + httpStatus + " retryable=" + shouldRetry
                            + " permanent=" + permanentHttpFailure
                            + " retryCount=" + netRetries
                            + " variant=" + variantIndex);

            if (shouldRetry && netRetries < MAX_NET_RETRY) {
                netRetries++;
                long wait = (long) (Math.pow(2, netRetries) * 1000);
                CrashDiagnostics.record("player.retryScheduled",
                        "retry=" + netRetries + " delayMs=" + wait
                                + " generation=" + generation + " variant=" + variantIndex);
                android.util.Log.w("OndaRadio", "Reintento " + netRetries + "/" + MAX_NET_RETRY
                        + " en " + wait + " ms; HTTP=" + httpStatus + ", error=" + code);
                handler.postDelayed(() -> {
                    if (generation == playbackGeneration
                            && player != null
                            && currentStation == failedStation
                            && failedStation != null
                            && failedUrl.equals(failedStation.effectiveUrl())) {
                        playUrl(failedUrl, failedStation);
                    }
                }, wait);
                return;
            }

            if (generation == playbackGeneration) {
                if (permanentHttpFailure) {
                    android.util.Log.w("OndaRadio", "Señal rechazada permanentemente (HTTP "
                            + httpStatus + "); se prueba otra variante.");
                }
                playNextVariant();
            }
        }

    };

    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.os.Handler sleepHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.os.Handler diagnosticsHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable diagnosticsHeartbeat = new Runnable() {
        @Override public void run() {
            if (player != null) {
                CrashDiagnostics.record("service.heartbeat",
                        "playing=" + player.isPlaying()
                                + " state=" + player.getPlaybackState()
                                + " playWhenReady=" + player.getPlayWhenReady()
                                + " stationSelected=" + (currentStation != null)
                                + " generation=" + playbackGeneration);
                diagnosticsHandler.postDelayed(this, 60_000L);
            }
        }
    };
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private Runnable sleepTimerRunnable;
    private long sleepTimerDeadlineMs = 0L;

    private void registerNetworkRecovery() {
        connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (connectivityManager == null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                CrashDiagnostics.record("network.available", "callback=onAvailable");
                handler.post(() -> {
                    // Solo recuperar una reproducción que el usuario quería mantener
                    // y que terminó en error. No arrancar radios pausadas manualmente.
                    if (player == null || currentStation == null
                            || !player.getPlayWhenReady() || player.getPlayerError() == null
                            || lastFailurePermanentHttp) return;
                    android.util.Log.i("OndaRadio", "Red disponible: reintentando la señal activa");
                    playbackGeneration++;
                    handler.removeCallbacksAndMessages(null);
                    netRetries = 0;
                    if (variants != null && !variants.isEmpty()) {
                        variantIndex = 0;
                        currentStation = variants.get(0);
                    }
                    playUrl(currentStation.effectiveUrl(), currentStation);
                });
            }

            @Override public void onLost(Network network) {
                CrashDiagnostics.record("network.lost", "callback=onLost");
                android.util.Log.w("OndaRadio", "Se perdió una conexión de red");
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                connectivityManager.registerDefaultNetworkCallback(networkCallback);
            } else {
                NetworkRequest request = new NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build();
                connectivityManager.registerNetworkCallback(request, networkCallback);
            }
        } catch (Exception e) {
            android.util.Log.w("OndaRadio", "No se pudo registrar recuperación de red", e);
            networkCallback = null;
        }
    }

    private void unregisterNetworkRecovery() {
        if (connectivityManager != null && networkCallback != null) {
            try { connectivityManager.unregisterNetworkCallback(networkCallback); }
            catch (Exception ignored) {}
        }
        networkCallback = null;
        connectivityManager = null;
    }

    /**
     * Extrae el código HTTP real de la cadena de causas de Media3.
     * Devuelve -1 cuando el fallo no procede de una respuesta HTTP.
     */
    private int findHttpStatusCode(Throwable error) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth++ < 12) {
            if (current instanceof HttpDataSource.InvalidResponseCodeException) {
                return ((HttpDataSource.InvalidResponseCodeException) current).responseCode;
            }
            current = current.getCause();
        }
        return -1;
    }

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
        CrashDiagnostics.record("service.onCreate", "pid=" + android.os.Process.myPid());
        diagnosticsHandler.postDelayed(diagnosticsHeartbeat, 60_000L);
        createChannel();
        setMediaNotificationProvider(new OndaNotificationProvider());

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("OndaRadio/1.0 (Android)")
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000)
                .setAllowCrossProtocolRedirects(true);

        DefaultMediaSourceFactory mediaFactory = new DefaultMediaSourceFactory(this)
                .setDataSourceFactory(httpFactory);

        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build();

        parametricEqProcessor = new ParametricEqAudioProcessor();
        loadParametricEqSettings();
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this) {
            @Override
            protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput,
                                               boolean enableAudioTrackPlaybackParams) {
                // El DSP paramétrico se aplica a PCM; no se modifica la ruta de streams codificados.
                return new DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(new AudioProcessor[]{parametricEqProcessor})
                        .build();
            }
        };

        player = new ExoPlayer.Builder(this, renderersFactory)
                .setMediaSourceFactory(mediaFactory)
                .setAudioAttributes(audioAttributes, true)
                .setHandleAudioBecomingNoisy(true)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .build();
        player.addListener(playerListener);
        initializeAudioEffects();
        registerNetworkRecovery();
        restoreSleepTimer();

        Intent launchIntent = new Intent(this, MainActivity.class);
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent sessionActivity = PendingIntent.getActivity(this, 0, launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        session = new MediaSession.Builder(this, player)
                .setSessionActivity(sessionActivity)
                .build();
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
            dynamicsProcessing.setEnabled(eqEnabled && !parametricEqEnabled);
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

        if (eqEnabled) deactivateParametricEq();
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
            dynamicsProcessing.setEnabled(eqEnabled && !parametricEqEnabled);
        } catch (Throwable e) {
            android.util.Log.w("OndaRadio", "No se pudo aplicar el ecualizador", e);
        }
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

    private void scheduleBufferingWatchdog() {
        if (bufferingWatchdog != null) handler.removeCallbacks(bufferingWatchdog);
        bufferingWatchdog = () -> {
            bufferingWatchdog = null;
            if (player == null || currentStation == null || !player.getPlayWhenReady()
                    || player.getPlaybackState() != Player.STATE_BUFFERING) return;
            if (bufferingRetries >= MAX_BUFFERING_RETRIES) {
                android.util.Log.e("OndaRadio", "La señal sigue en BUFFERING tras "
                        + bufferingRetries + " intentos; se detiene la reproducción.");
                player.stop();
                if (callback != null) callback.onError("La señal no entrega audio después de varios intentos.");
                return;
            }
            bufferingRetries++;
            android.util.Log.w("OndaRadio", "Buffering prolongado: recuperación "
                    + bufferingRetries + "/" + MAX_BUFFERING_RETRIES);
            if (variants != null && variantIndex + 1 < variants.size()) {
                playNextVariant();
            } else {
                playUrl(currentStation.effectiveUrl(), currentStation);
            }
        };
        handler.postDelayed(bufferingWatchdog, BUFFERING_TIMEOUT_MS);
    }

    private void cancelBufferingWatchdog() {
        if (bufferingWatchdog != null) handler.removeCallbacks(bufferingWatchdog);
        bufferingWatchdog = null;
    }

    private void setSleepTimer(int minutes) {
        if (sleepTimerRunnable != null) sleepHandler.removeCallbacks(sleepTimerRunnable);
        sleepTimerRunnable = null;
        if (minutes <= 0) {
            sleepTimerDeadlineMs = 0L;
            getSharedPreferences("ondaradio", MODE_PRIVATE).edit()
                    .remove("sleep_timer_deadline").apply();
            android.util.Log.i("OndaRadio", "Temporizador de sueño desactivado");
            return;
        }
        sleepTimerDeadlineMs = System.currentTimeMillis() + minutes * 60_000L;
        getSharedPreferences("ondaradio", MODE_PRIVATE).edit()
                .putLong("sleep_timer_deadline", sleepTimerDeadlineMs).apply();
        scheduleSleepTimerCallback();
        android.util.Log.i("OndaRadio", "Temporizador de sueño: " + minutes + " minutos");
    }

    private void restoreSleepTimer() {
        sleepTimerDeadlineMs = getSharedPreferences("ondaradio", MODE_PRIVATE)
                .getLong("sleep_timer_deadline", 0L);
        if (sleepTimerDeadlineMs <= 0L) return;
        if (sleepTimerDeadlineMs <= System.currentTimeMillis()) {
            sleepTimerDeadlineMs = 0L;
            getSharedPreferences("ondaradio", MODE_PRIVATE).edit()
                    .remove("sleep_timer_deadline").apply();
            return;
        }
        scheduleSleepTimerCallback();
    }

    private void scheduleSleepTimerCallback() {
        long delay = Math.max(0L, sleepTimerDeadlineMs - System.currentTimeMillis());
        sleepTimerRunnable = () -> {
            if (player != null) {
                player.pause();
                android.util.Log.i("OndaRadio", "Temporizador finalizado: reproducción pausada");
            }
            sleepTimerDeadlineMs = 0L;
            sleepTimerRunnable = null;
            getSharedPreferences("ondaradio", MODE_PRIVATE).edit()
                    .remove("sleep_timer_deadline").apply();
        };
        sleepHandler.postDelayed(sleepTimerRunnable, delay);
    }

    private void createChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT < 26 || nm == null) return;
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
                    s.tags = intent.getStringExtra(EXTRA_TAGS);
                    s.homepage = intent.getStringExtra(EXTRA_HOMEPAGE);
                    s.hls = intent.getIntExtra(EXTRA_HLS, 0);
                    playStation(s, null);
                }
            } else if (ACTION_UPDATE_METADATA.equals(action)) {
                notifySong(
                        intent.getStringExtra(EXTRA_META_TITLE),
                        intent.getStringExtra(EXTRA_META_SUBTITLE),
                        intent.getStringExtra(EXTRA_META_ARTWORK));
            } else if (ACTION_SET_EQ.equals(action)) {
                boolean enabled = intent.getBooleanExtra(EXTRA_EQ_ENABLED, false);
                float[] gains = intent.getFloatArrayExtra(EXTRA_EQ_BANDS);
                applyEqualizerSettings(enabled, gains);
            } else if (ACTION_SET_PARAM_EQ.equals(action)) {
                applyParametricEqJson(intent.getStringExtra(EXTRA_PARAM_EQ_JSON), true);
            } else if (ACTION_SET_SLEEP_TIMER.equals(action)) {
                setSleepTimer(intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0));
            }
        }
        return super.onStartCommand(intent, flags, startId);
    }

    private void playStationFromIntent(Intent intent) {
        Station s = new Station();
        s.name = intent.getStringExtra(EXTRA_NAME);
        s.url = intent.getStringExtra(EXTRA_URL);
        s.uuid = intent.getStringExtra(EXTRA_UUID);
        s.tags = intent.getStringExtra(EXTRA_TAGS);
        s.homepage = intent.getStringExtra(EXTRA_HOMEPAGE);
        s.favicon = intent.getStringExtra(EXTRA_FAVICON);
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
                v.tags = s.tags;
                v.homepage = s.homepage;
                v.favicon = s.favicon;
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
        if (station == null || !station.isMusic() || station.effectiveUrl().isEmpty()) return;
        CrashDiagnostics.record("service.stationSelected",
                "nameLength=" + (station.name == null ? 0 : station.name.length())
                        + " variants=" + (variantList == null ? 0 : variantList.size()));

        // Invalida reintentos/saltos demorados de la emisora anterior.
        playbackGeneration++;
        handler.removeCallbacksAndMessages(null);

        stopServiceIcyReader();
        stopServiceMetadataPoller();
        lastIcyMetadataAtMs = 0L;
        lastMetaSource = "icy";
        currentStation = station;
        bufferingRetries = 0;
        bufferingWatchdog = null;
        variants = new ArrayList<>();
        if (variantList != null) {
            for (Station candidate : variantList) {
                if (candidate == null || !candidate.isMusic()
                        || candidate.effectiveUrl().isEmpty()) continue;
                boolean duplicate = false;
                for (Station existing : variants) {
                    if (candidate.effectiveUrl().equals(existing.effectiveUrl())) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) variants.add(candidate);
            }
        }

        boolean found = false;
        for (Station candidate : variants) {
            if (station.effectiveUrl().equals(candidate.effectiveUrl())) {
                found = true;
                break;
            }
        }
        if (!found) variants.add(0, station);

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
        CrashDiagnostics.record("service.streamAttempt",
                "generation=" + playbackGeneration + " variant=" + variantIndex
                        + " stationPresent=" + (station != null));
        startServiceIcyReader(url, station);
        startServiceMetadataPoller(url, station);
        cancelBufferingWatchdog();
        lastFailurePermanentHttp = false;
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
        updateMediaMetadata(station != null ? station.name : "", "En vivo",
                station != null && station.favicon != null ? station.favicon : "");
        updateNotificationArtwork(station != null ? station.favicon : "");
    }

    private void playNextVariant() {
        if (variants == null || variants.isEmpty()) return;
        CrashDiagnostics.record("service.variantFallback",
                "currentIndex=" + variantIndex + " variantCount=" + variants.size()
                        + " generation=" + playbackGeneration);
        stopServiceIcyReader();
        stopServiceMetadataPoller();
        lastIcyMetadataAtMs = 0L;
        lastMetaSource = "icy";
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
            final long generation = playbackGeneration;
            handler.postDelayed(() -> {
                if (generation == playbackGeneration && currentStation == nxt
                        && player != null) {
                    playUrl(nxt.effectiveUrl(), nxt);
                }
            }, 350);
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
        updateMediaMetadata(title, subtitle, null);
    }

    private void updateMediaMetadata(String title, String subtitle, String artworkUrl) {
        lastMetaTitle = title == null ? "" : title;
        lastMetaSubtitle = subtitle == null ? "" : subtitle;

        // Media3 publica la metadata de la sesion desde el MediaItem actual.
        // Reemplazar el mismo item/URL solo por metadata permite que ExoPlayer
        // conserve el MediaSource y continue la reproduccion sin reiniciar el stream.
        if (player == null || !player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS)) return;
        MediaItem currentItem = player.getCurrentMediaItem();
        int index = player.getCurrentMediaItemIndex();
        if (currentItem == null || index < 0) return;

        try {
            MediaMetadata.Builder metadata = currentItem.mediaMetadata.buildUpon()
                    .setTitle(lastMetaTitle.isEmpty() ? null : lastMetaTitle)
                    .setDisplayTitle(lastMetaTitle.isEmpty() ? null : lastMetaTitle);
            metadata.setArtist(lastMetaSubtitle.isEmpty() ? null : lastMetaSubtitle);
            Bundle metadataExtras = new Bundle();
            metadataExtras.putString("ondaradio_meta_source", lastMetaSource);
            metadata.setExtras(metadataExtras);
            // null = conservar carátula existente (p. ej. mientras se busca la canción);
            // cadena vacía = limpiar la carátula anterior al cambiar de emisora.
            if (artworkUrl != null) {
                String art = artworkUrl.trim();
                metadata.setArtworkUri(art.isEmpty() ? null : Uri.parse(art));
            }
            MediaItem updated = currentItem.buildUpon()
                    .setMediaMetadata(metadata.build())
                    .build();
            player.replaceMediaItem(index, updated);
        } catch (RuntimeException e) {
            android.util.Log.w("OndaRadio", "No se pudo publicar metadata en MediaSession", e);
        }
    }

    private void triggerNotificationUpdate() {
        if (session != null) onUpdateNotification(session, false);
    }

    private void startServiceIcyReader(String streamUrl, Station station) {
        stopServiceIcyReader();
        if (streamUrl == null || streamUrl.trim().isEmpty() || station == null) return;
        String lower = streamUrl.toLowerCase(java.util.Locale.ROOT);
        // No intentar leer metadatos ICY de manifiestos HLS ni playlists.
        if (lower.contains(".m3u8") || lower.endsWith(".m3u") || lower.endsWith(".pls")) return;
        final long generation = serviceIcyGeneration;
        CrashDiagnostics.record("metadata.icy.start",
                "generation=" + generation + " stationPresent=true");
        final String expectedUrl = streamUrl;
        final Station expectedStation = station;
        serviceIcyReader = new IcyReader(expectedUrl, station.name, new IcyReader.Listener() {
            @Override public void onSong(String title, String source) {
                // IcyReader trabaja en su propio hilo; toda mutación de Media3 se hace
                // en el looper del servicio y se vuelve a validar al ejecutar el callback.
                handler.post(() -> {
                    if (!MetadataRequestGuard.isCurrent(generation, serviceIcyGeneration,
                            currentStation == expectedStation, expectedUrl,
                            currentStation != null ? currentStation.effectiveUrl() : null)) return;
                    lastIcyMetadataAtMs = android.os.SystemClock.elapsedRealtime();
                    notifySong(title, expectedStation.name, expectedStation.favicon, source);
                });
            }

            @Override public void onStreamInfo(String name, String genre, int bitrate) {
                handler.post(() -> {
                    if (generation != serviceIcyGeneration || currentStation != expectedStation
                            || !expectedUrl.equals(currentStation != null ? currentStation.effectiveUrl() : "")) return;
                    if (bitrate > 0) expectedStation.bitrate = bitrate;
                });
            }
        });
        serviceIcyReader.start();
    }

    private void stopServiceIcyReader() {
        serviceIcyGeneration++;
        if (serviceIcyReader != null) {
            CrashDiagnostics.record("metadata.icy.stop", "generation=" + serviceIcyGeneration);
            serviceIcyReader.stop();
            serviceIcyReader = null;
        }
    }

    private void startServiceMetadataPoller(String streamUrl, Station station) {
        stopServiceMetadataPoller();
        if (streamUrl == null || streamUrl.trim().isEmpty() || station == null) return;
        String lower = streamUrl.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains(".m3u8") || lower.endsWith(".m3u") || lower.endsWith(".pls")) return;
        final long generation = serviceMetadataGeneration;
        CrashDiagnostics.record("metadata.poller.start",
                "generation=" + generation + " stationPresent=true");
        final Station expectedStation = station;
        final String expectedUrl = streamUrl;
        serviceMetadataPoller = new StationMetadataPoller(station, (title, source) -> handler.post(() -> {
            if (!MetadataRequestGuard.isCurrent(generation, serviceMetadataGeneration,
                    currentStation == expectedStation, expectedUrl,
                    currentStation != null ? currentStation.effectiveUrl() : null)) return;
            // El sondeo HTTP es respaldo: no debe sobrescribir ICY reciente del mismo flujo.
            if (!MetadataRequestGuard.shouldAcceptHttpFallback(lastIcyMetadataAtMs,
                    android.os.SystemClock.elapsedRealtime(), 45_000L)) return;
            notifySong(title, expectedStation.name, expectedStation.favicon, source);
        }));
        serviceMetadataPoller.start();
    }

    private void stopServiceMetadataPoller() {
        serviceMetadataGeneration++;
        if (serviceMetadataPoller != null) {
            CrashDiagnostics.record("metadata.poller.stop", "generation=" + serviceMetadataGeneration);
            serviceMetadataPoller.stop();
            serviceMetadataPoller = null;
        }
    }

    public void notifySong(String songTitle) {
        String stationName = currentStation != null ? currentStation.name : "OndaRadio";
        notifySong(songTitle, stationName, null);
    }

    public void notifySong(String title, String subtitle, String artworkUrl) {
        notifySong(title, subtitle, artworkUrl, lastMetaSource);
    }

    public void notifySong(String title, String subtitle, String artworkUrl, String source) {
        CrashDiagnostics.record("metadata.song",
                "source=" + (source == null ? "unknown" : source)
                        + " titleLength=" + (title == null ? 0 : title.length())
                        + " subtitleLength=" + (subtitle == null ? 0 : subtitle.length()));
        if (callback != null) callback.onSongChanged(title);
        String stationName = currentStation != null ? currentStation.name : "OndaRadio";
        String safeTitle = title != null && !title.trim().isEmpty() ? title.trim() : stationName;
        String safeSubtitle = subtitle != null && !subtitle.trim().isEmpty()
                ? subtitle.trim() : "En vivo · " + stationName;
        lastMetaSource = source == null || source.trim().isEmpty() ? "icy" : source.trim();
        updateMediaMetadata(safeTitle, safeSubtitle, artworkUrl);
        updateNotificationArtwork(artworkUrl);
        if (session != null) triggerNotificationUpdate();
    }

    private void updateNotificationArtwork(String url) {
        final String requested = url == null ? "" : url.trim();
        if (requested.equals(notificationArtworkUrl) && notificationArtwork != null) return;
        notificationArtworkUrl = requested;
        final long generation = ++notificationArtworkGeneration;
        notificationArtwork = null;
        if (requested.isEmpty()) {
            if (session != null) triggerNotificationUpdate();
            return;
        }
        Thread worker = new Thread(() -> {
            Bitmap bitmap = downloadNotificationArtwork(requested);
            handler.post(() -> {
                if (generation != notificationArtworkGeneration
                        || !requested.equals(notificationArtworkUrl)) return;
                notificationArtwork = bitmap;
                if (session != null) triggerNotificationUpdate();
            });
        }, "notification-artwork");
        worker.setDaemon(true);
        worker.start();
    }

    private Bitmap downloadNotificationArtwork(String source) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(source).openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setRequestProperty("User-Agent", "OndaRadio/1.0");
            if (connection.getResponseCode() < 200 || connection.getResponseCode() >= 300) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 4;
            try (InputStream input = connection.getInputStream()) {
                return BitmapFactory.decodeStream(input, null, options);
            }
        } catch (Exception e) {
            android.util.Log.w("OndaRadio", "No se pudo cargar la carátula de notificación", e);
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private final class OndaNotificationProvider implements MediaNotification.Provider {
        @Override
        public MediaNotification createNotification(
                MediaSession mediaSession,
                ImmutableList<CommandButton> mediaButtonPreferences,
                MediaNotification.ActionFactory actionFactory,
                MediaNotification.Provider.Callback onNotificationChangedCallback) {
            Player activePlayer = mediaSession.getPlayer();
            boolean showPause = activePlayer.getPlayWhenReady();
            IconCompat icon = IconCompat.createWithResource(PlaybackService.this,
                    showPause ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
            NotificationCompat.Action toggle = actionFactory.createMediaAction(
                    mediaSession, icon, showPause ? "Pausar" : "Reproducir", Player.COMMAND_PLAY_PAUSE);

            String stationName = currentStation != null && currentStation.name != null
                    ? currentStation.name : "OndaRadio";
            String title = lastMetaTitle == null || lastMetaTitle.isEmpty() ? stationName : lastMetaTitle;
            String subtitle = lastMetaSubtitle == null || lastMetaSubtitle.isEmpty()
                    ? "En vivo · " + stationName : lastMetaSubtitle;

            NotificationCompat.Builder builder = new NotificationCompat.Builder(PlaybackService.this, "playback")
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle(title)
                    .setContentText(subtitle)
                    .setContentIntent(mediaSession.getSessionActivity())
                    .setDeleteIntent(actionFactory.createMediaActionPendingIntent(mediaSession, Player.COMMAND_STOP))
                    .setOnlyAlertOnce(true)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                    .setOngoing(false)
                    .addAction(toggle);
            Bitmap artwork = notificationArtwork;
            if (artwork != null && !artwork.isRecycled()) builder.setLargeIcon(artwork);
            builder.setStyle(new MediaStyle(mediaSession).setShowActionsInCompactView(0));
            return new MediaNotification(1001, builder.build());
        }

        @Override
        public boolean handleCustomCommand(MediaSession mediaSession, String action, android.os.Bundle extras) {
            return false;
        }
    }

    @Override
    public void onDestroy() {
        CrashDiagnostics.record("service.onDestroy",
                "playerPresent=" + (player != null)
                        + " playing=" + (player != null && player.isPlaying()));
        diagnosticsHandler.removeCallbacksAndMessages(null);
        stopServiceIcyReader();
        stopServiceMetadataPoller();
        handler.removeCallbacksAndMessages(null);
        sleepHandler.removeCallbacksAndMessages(null);
        sleepTimerRunnable = null;
        unregisterNetworkRecovery();
        notificationArtworkGeneration++;
        notificationArtwork = null;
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

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // seguir sonando con la app cerrada (como un reproductor)
        super.onTaskRemoved(rootIntent);
    }
}
