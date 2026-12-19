package com.ondaradio.app;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * OndaRadio Android (Paso 48+): misma interfaz probada en la web, motor nativo.
 * - Lista solo-musica (cascada RB -> laut.fm -> SomaFM via RadioBrowserRepository)
 * - Al tocar una emisora: GetRealLink + resolver de playlist por dentro (sin pegar URL),
 *   reproduccion inmediata, lector ICY sin CORS, salto a variante si falla.
 * - Reproductor a pantalla completa: caratula cuadrada, fila solo-numeros de calidad.
 */
public class MainActivity extends Activity {

    private static final String[] GENRES = {
            "Todos", "Pop", "Salsa", "Reguetón", "Bachata", "Merengue", "Rock", "Dance",
            "Electrónica", "House", "Jazz", "Blues", "Reggae", "Hip-Hop", "Clásica", "Cumbia",
            "Tango", "Flamenco", "Romántica", "Años 80", "Años 90", "Chillout", "Lounge",
            "Metal", "Indie", "❤️ Favoritos"
    };
    private static final String[] GENRE_TAGS = {
            "", "pop", "salsa", "reggaeton", "bachata", "merengue", "rock", "dance",
            "electronic", "house", "jazz", "blues", "reggae", "hip-hop", "classical", "cumbia",
            "tango", "flamenco", "romantica", "80s", "90s", "chillout", "lounge",
            "metal", "indie", "fav"
    };

    private RadioBrowserRepository repo;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // estado
    private List<Station> stations = new ArrayList<>();
    private Map<String, Station> favs = new LinkedHashMap<>();
    private String genreTag = "";
    private String countryName = "";
    private boolean onlyFavs = false;
    private String query = "";
    private volatile Station current;
    private List<Station> siblingList = null;
    private String songTitle = "";
    private String songArtist = "";
    private String songSource = "";
    // Paso 49: ultimo par artista/titulo ya aplicado a la UI (ver applySong).
    private String lastAppliedArtist = null;
    private String lastAppliedTitle = null;
    private boolean bestQualityPref = false;
    private boolean variantsLoading = false;
    private static final int MAX_RECENTS = 50;
    private final List<Station> recents = new ArrayList<>();

    // servicio de reproduccion
    private PlaybackService service;
    private boolean serviceBound = false;
    private IcyReader icyReader;
    private volatile Thread songPollThread;
    private final AtomicReference<okhttp3.Call> songPollCall = new AtomicReference<>();

    // vistas lista
    private EditText searchInput;
    private RecyclerView listView;
    private StationAdapter adapter;
    private TextView countText;
    private ProgressBar loadingBar;
    private Spinner genreSpinner;
    private Spinner sortSpinner;

    // vistas reproductor
    private FrameLayout sheet;
    private ImageView artView;
    private TextView songTitleView;
    private TextView songArtistView;
    private TextView songSrcView;
    private TextView stNameView;
    private Button playBtn;
    private Button prevBtn;
    private Button nextBtn;
    private SeekBar volBar;
    private LinearLayout qualityRow;
    private TextView pillCur;
    private long playStartAt = 0;
    private Runnable pillTicker;
    private boolean sheetOpen = false;
    private Bitmap artBitmap;
    private LinearLayout miniPlayer;
    private TextView miniStationText;
    private Button miniPlayButton;

    private static final int MAX_ART_BYTES = 4 * 1024 * 1024;
    private static final android.util.LruCache<String, Bitmap> artCache =
            new android.util.LruCache<String, Bitmap>(16 * 1024) {
                @Override protected int sizeOf(String key, Bitmap value) {
                    return Math.max(1, value.getAllocationByteCount() / 1024);
                }
            };
    private static final Map<String, String> resolvedCache = new HashMap<>();

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            serviceBound = true;
            service = PlaybackService.getInstance();
            if (service != null) {
                service.setCallback(serviceCallback);
                current = service.currentStation();
                if (current != null && stNameView != null) stNameView.setText("📻 " + current.name);
            }
            updateMiniPlayer();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
            service = null;
        }
    };

    private PlaybackService.Callback serviceCallback = new PlaybackService.Callback() {
        @Override
        public void onStateChanged(boolean playing, String title) {
            ui.post(() -> {
                if (playBtn != null) playBtn.setText(playing ? "⏸" : "▶");
                if (miniPlayButton != null) miniPlayButton.setText(playing ? "⏸" : "▶");
                if (playing) playStartAt = System.currentTimeMillis();
            });
        }

        @Override
        public void onError(String message) {
            ui.post(() -> {
                if (songArtistView != null) songArtistView.setText(message);
                toast(message);
            });
        }

        @Override
        public void onSongChanged(String title) {
            ui.post(() -> { applySongTitle(title); updateMiniPlayer(); });
        }
    };

    // ======================= lifecycle =======================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7001);
        }
        CrashDiagnostics.record("activity.onCreate", "main activity created");
        prefs = getSharedPreferences("ondaradio", MODE_PRIVATE);
        repo = new RadioBrowserRepository(prefs);
        repo.refreshMirrors();
        bestQualityPref = prefs.getBoolean("or_bestq", false);
        loadFavs();
        loadRecents();

        buildUi();
        loadStations();

        // Vincular el servicio sin iniciar un foreground service vacío.
        // El foreground de Media3 se activa cuando empieza una reproducción real.
        bindService(new Intent(this, PlaybackService.class), serviceConnection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        CrashDiagnostics.record("activity.onStart", "main activity visible");
    }

    @Override
    protected void onStop() {
        CrashDiagnostics.record("activity.onStop", "main activity not visible");
        super.onStop();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        CrashDiagnostics.record("activity.onTrimMemory", "level=" + level);
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            synchronized (artCache) { artCache.evictAll(); }
            CrashDiagnostics.record("artwork.cacheEvicted", "level=" + level);
        }
    }

    @Override
    protected void onDestroy() {
        CrashDiagnostics.record("activity.onDestroy", "finishing=" + isFinishing());
        stopIcy();
        stopSongPoll();
        try { unbindService(serviceConnection); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (sheetOpen) {
            closeSheet();
        } else {
            super.onBackPressed();
        }
    }

    // ======================= UI =======================

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(11, 10, 20));
        FrameLayout.LayoutParams rootLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.setLayoutParams(rootLp);

        Button settingsButton = new Button(this);
        settingsButton.setText("⚙ Ajustes");
        settingsButton.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        settingsLp.setMargins(dp(12), dp(6), dp(12), dp(2));
        root.addView(settingsButton, settingsLp);
        Button recentButton = new Button(this);
        recentButton.setText("🕘 Historial de emisoras");
        recentButton.setOnClickListener(v -> showRecentStations());
        LinearLayout.LayoutParams recentLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        recentLp.setMargins(dp(12), dp(2), dp(12), dp(4));
        root.addView(recentButton, recentLp);

        // buscador
        searchInput = new EditText(this);
        searchInput.setHint("Buscar emisora…");
        searchInput.setTextColor(Color.WHITE);
        searchInput.setHintTextColor(Color.rgb(150, 150, 170));
        searchInput.setBackground(roundRect(Color.rgb(28, 28, 38), 14));
        searchInput.setPadding(dp(14), dp(10), dp(14), dp(10));
        searchInput.setSingleLine(true);
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        siLp.setMargins(dp(12), dp(12), dp(12), dp(6));
        searchInput.setLayoutParams(siLp);
        searchInput.addTextChangedListener(new TextWatcher() {
            private Handler deb = new Handler(Looper.getMainLooper());
            private Runnable run;
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                if (run != null) deb.removeCallbacks(run);
                run = () -> loadStations();
                deb.postDelayed(run, 600);
            }
        });
        root.addView(searchInput);

        // chips de genero (spinner compacto: misma lista que la web)
        genreSpinner = new Spinner(this);
        ArrayAdapter<String> gAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, GENRES);
        genreSpinner.setAdapter(gAdapter);
        genreSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                genreTag = GENRE_TAGS[pos];
                onlyFavs = "fav".equals(genreTag);
                loadStations();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        LinearLayout.LayoutParams gsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gsLp.setMargins(dp(12), dp(4), dp(12), dp(4));
        genreSpinner.setLayoutParams(gsLp);
        root.addView(genreSpinner);

        sortSpinner = new Spinner(this);
        ArrayAdapter<String> sAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"❤️ Más votadas", "🔥 Más escuchadas", "Calidad mayor", "Nombre A–Z"});
        sortSpinner.setAdapter(sAdapter);
        sortSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                sortStations();
                if (adapter != null) adapter.notifyDataSetChanged();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ssLp.setMargins(dp(12), dp(2), dp(12), dp(4));
        sortSpinner.setLayoutParams(ssLp);
        root.addView(sortSpinner);

        countText = new TextView(this);
        countText.setTextColor(Color.rgb(180, 180, 200));
        countText.setTextSize(13);
        countText.setPadding(dp(16), dp(4), dp(16), dp(4));
        countText.setText("Escaneando emisoras…");
        root.addView(countText);

        loadingBar = new ProgressBar(this);
        loadingBar.setIndeterminate(true);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lbLp.gravity = Gravity.CENTER_HORIZONTAL;
        loadingBar.setLayoutParams(lbLp);
        root.addView(loadingBar);

        listView = new RecyclerView(this);
        listView.setLayoutManager(new LinearLayoutManager(this));
        listView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        adapter = new StationAdapter(stations, this::playStationAt, this::toggleFavByUuid, favs);
        listView.setAdapter(adapter);
        root.addView(listView);

        // Mini reproductor persistente visible mientras se explora.
        miniPlayer = new LinearLayout(this);
        miniPlayer.setOrientation(LinearLayout.HORIZONTAL);
        miniPlayer.setGravity(Gravity.CENTER_VERTICAL);
        miniPlayer.setPadding(dp(14), dp(8), dp(10), dp(8));
        miniPlayer.setBackground(roundRect(Color.rgb(31, 27, 48), 14));
        LinearLayout.LayoutParams miniLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        miniLp.setMargins(dp(10), dp(4), dp(10), dp(4));
        miniStationText = new TextView(this);
        miniStationText.setText("OndaRadio · Elige una emisora");
        miniStationText.setTextColor(Color.WHITE);
        miniStationText.setTextSize(13);
        miniStationText.setMaxLines(2);
        miniStationText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        miniPlayer.addView(miniStationText);
        miniPlayButton = new Button(this);
        miniPlayButton.setText("▶");
        miniPlayButton.setTextColor(Color.WHITE);
        miniPlayButton.setBackground(circleBtnBg());
        miniPlayButton.setOnClickListener(v -> togglePlay());
        miniPlayer.addView(miniPlayButton, new LinearLayout.LayoutParams(dp(48), dp(44)));
        miniPlayer.setOnClickListener(v -> { if (current != null) openSheet(); });
        root.addView(miniPlayer, miniLp);

        TextView footer = new TextView(this);
        footer.setText("Emisoras: Radio Browser · Carátulas: iTunes/Deezer");
        footer.setTextColor(Color.rgb(120, 120, 140));
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(dp(8), dp(6), dp(8), dp(8));
        root.addView(footer);

        FrameLayout base = new FrameLayout(this);
        base.setLayoutParams(rootLp);
        base.addView(root);

        sheet = buildSheet();
        base.addView(sheet);

        setContentView(base);
    }

    private FrameLayout buildSheet() {
        FrameLayout s = new FrameLayout(this);
        s.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        s.setBackgroundColor(Color.rgb(11, 10, 20));
        s.setVisibility(View.GONE);

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(10), dp(14), dp(18));
        scroll.addView(col);
        s.addView(scroll);

        // caratula cuadrada con botones dentro (como en la web)
        FrameLayout artWrap = new FrameLayout(this);
        int artSize = Math.min(getResources().getDisplayMetrics().widthPixels - dp(28),
                (int) (getResources().getDisplayMetrics().heightPixels * 0.38f));
        if (artSize < dp(180)) artSize = dp(180);
        FrameLayout.LayoutParams awLp = new FrameLayout.LayoutParams(artSize, artSize);
        awLp.gravity = Gravity.CENTER_HORIZONTAL;
        artWrap.setLayoutParams(awLp);

        artView = new ImageView(this);
        artView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artView.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        artView.setBackgroundColor(Color.rgb(30, 30, 44));
        artWrap.addView(artView);

        Button closeBtn = new Button(this);
        closeBtn.setText("⌄");
        closeBtn.setTextColor(Color.WHITE);
        closeBtn.setTextSize(20);
        closeBtn.setBackground(circleBtnBg());
        FrameLayout.LayoutParams cbLp = new FrameLayout.LayoutParams(dp(44), dp(44));
        cbLp.gravity = Gravity.TOP | Gravity.LEFT;
        cbLp.setMargins(dp(8), dp(8), 0, 0);
        closeBtn.setLayoutParams(cbLp);
        closeBtn.setOnClickListener(v -> closeSheet());
        artWrap.addView(closeBtn);

        Button songFavBtn = new Button(this);
        songFavBtn.setText("🤍");
        songFavBtn.setTextColor(Color.WHITE);
        songFavBtn.setTextSize(18);
        songFavBtn.setBackground(circleBtnBg());
        FrameLayout.LayoutParams sfLp = new FrameLayout.LayoutParams(dp(44), dp(44));
        sfLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        sfLp.setMargins(0, 0, dp(8), dp(8));
        songFavBtn.setLayoutParams(sfLp);
        songFavBtn.setOnClickListener(v -> toast("Me gusta esta canción: " + (songArtist.isEmpty() ? songTitle : songArtist + " — " + songTitle)));
        artWrap.addView(songFavBtn);

        col.addView(artWrap);

        songTitleView = bigText("En vivo", 24, true);
        col.addView(songTitleView);
        songArtistView = bigText("Buscando qué suena ahora…", 16, false);
        songArtistView.setTextColor(Color.rgb(200, 200, 220));
        col.addView(songArtistView);
        songSrcView = bigText("", 12, false);
        songSrcView.setTextColor(Color.rgb(150, 150, 170));
        col.addView(songSrcView);

        stNameView = bigText("—", 15, false);
        stNameView.setTextColor(Color.rgb(170, 170, 195));
        col.addView(stNameView);

        // transporte
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.setMargins(0, dp(14), 0, dp(6));
        controls.setLayoutParams(cLp);

        prevBtn = transportBtn("⏮");
        playBtn = transportBtn("▶");
        playBtn.setTextSize(30);
        nextBtn = transportBtn("⏭");
        prevBtn.setOnClickListener(v -> playPrevNext(-1));
        nextBtn.setOnClickListener(v -> playPrevNext(1));
        playBtn.setOnClickListener(v -> togglePlay());
        controls.addView(prevBtn);
        controls.addView(playBtn);
        controls.addView(nextBtn);
        col.addView(controls);

        // pastillas 0:00 · ∞
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setGravity(Gravity.CENTER);
        pillCur = new TextView(this);
        pillCur.setText("0:00 · ∞");
        pillCur.setTextColor(Color.rgb(220, 220, 240));
        pillCur.setBackground(roundRect(Color.argb(120, 0, 0, 0), 999));
        pillCur.setPadding(dp(12), dp(4), dp(12), dp(4));
        pills.addView(pillCur);
        col.addView(pills);

        // volumen
        LinearLayout volRow = new LinearLayout(this);
        volRow.setOrientation(LinearLayout.HORIZONTAL);
        volRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView volIconL = new TextView(this);
        volIconL.setText("🔈");
        SeekBar vol = new SeekBar(this);
        vol.setMax(100);
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        int maxVol = am != null ? am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 25;
        int curVol = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : 15;
        vol.setProgress(maxVol > 0 ? (curVol * 100 / maxVol) : 70);
        vol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser && am != null) am.setStreamVolume(AudioManager.STREAM_MUSIC, p * maxVol / 100, 0);
            }
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        TextView volIconR = new TextView(this);
        volIconR.setText("🔊");
        volRow.addView(volIconL);
        volRow.addView(vol);
        volRow.addView(volIconR);
        col.addView(volRow);
        volBar = vol;

        // fila de calidades: solo numeros bajo el volumen (orden web Paso24)
        TextView qLabel = new TextView(this);
        qLabel.setText("Calidad de la señal");
        qLabel.setTextColor(Color.rgb(160, 160, 180));
        qLabel.setTextSize(12);
        qLabel.setPadding(0, dp(10), 0, dp(4));
        col.addView(qLabel);
        qualityRow = new LinearLayout(this);
        qualityRow.setOrientation(LinearLayout.HORIZONTAL);
        qualityRow.setGravity(Gravity.CENTER);
        col.addView(qualityRow);

        Button equalizerBtn = new Button(this);
        equalizerBtn.setText("🎚 Ecualizador de 10 bandas");
        equalizerBtn.setTextColor(Color.WHITE);
        equalizerBtn.setBackground(roundRect(Color.rgb(75, 55, 125), 12));
        LinearLayout.LayoutParams eqBtnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eqBtnLp.setMargins(0, dp(12), 0, dp(4));
        equalizerBtn.setLayoutParams(eqBtnLp);
        equalizerBtn.setOnClickListener(v -> startActivity(new Intent(this, EqualizerActivity.class)));
        col.addView(equalizerBtn);

        // botones de acciones (enlaces / descargar cancion): como en web
        Button linksBtn = new Button(this);
        linksBtn.setText("🔗 Enlaces de esta radio");
        linksBtn.setTextColor(Color.WHITE);
        linksBtn.setBackground(roundRect(Color.rgb(124, 58, 237), 12));
        LinearLayout.LayoutParams lb2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lb2.setMargins(0, dp(14), 0, dp(6));
        linksBtn.setLayoutParams(lb2);
        linksBtn.setOnClickListener(v -> showLinksDialog());
        col.addView(linksBtn);

        Button favBtn = new Button(this);
        favBtn.setText("🤍 Favorito de emisora");
        favBtn.setTextColor(Color.WHITE);
        favBtn.setBackground(roundRect(Color.rgb(52, 52, 70), 12));
        LinearLayout.LayoutParams fbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fbLp.setMargins(0, dp(2), 0, 0);
        favBtn.setLayoutParams(fbLp);
        favBtn.setOnClickListener(v -> {
            if (current != null) {
                toggleFav(current);
                favBtn.setText((favs.containsKey(current.uuid) ? "❤️" : "🤍") + " Favorito de emisora");
            }
        });
        col.addView(favBtn);
        favBtn.setTag("favBtn");

        return s;
    }

    private TextView bigText(String txt, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(txt);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(0, dp(4), 0, dp(2));
        return t;
    }

    private Button transportBtn(String txt) {
        Button b = new Button(this);
        b.setText(txt);
        b.setTextColor(Color.WHITE);
        b.setTextSize(24);
        b.setBackground(circleBtnBg());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
        lp.setMargins(dp(8), 0, dp(8), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable roundRect(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable circleBtnBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.argb(150, 0, 0, 0));
        g.setCornerRadius(dp(999));
        return g;
    }

    private int dp(double v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5);
    }

    // ======================= lista =======================

    private void loadStations() {
        if (loadingBar != null) loadingBar.setVisibility(View.VISIBLE);
        if (countText != null) countText.setText("Escaneando emisoras…");
        if (onlyFavs) {
            stations = new ArrayList<>(favs.values());
            sortStations();
            adapter.setStations(stations);
            finishLoad();
            return;
        }
        repo.searchStations(query, genreTag, countryName, 80, new RadioBrowserRepository.Callback<List<Station>>() {
            @Override public void onResult(List<Station> result) {
                stations = result != null ? result : new ArrayList<>();
                sortStations();
                adapter.setStations(stations);
                finishLoad();
            }

            @Override public void onError(Exception e) {
                finishLoad();
                if (stations.isEmpty()) {
                    countText.setText("Sin conexión con el directorio — revisa tu internet y toca Buscar");
                }
            }
        });
    }

    private void finishLoad() {
        if (loadingBar != null) loadingBar.setVisibility(View.GONE);
        if (countText != null) {
            countText.setText(stations.size() + " emisoras de música");
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void sortStations() {
        int mode = sortSpinner != null ? sortSpinner.getSelectedItemPosition() : 1;
        Comparator<Station> cmp;
        switch (mode) {
            case 0: cmp = (a, b) -> Integer.compare(b.votes, a.votes); break;
            case 2: cmp = (a, b) -> Integer.compare(effBitrate(b), effBitrate(a)); break;
            case 3: cmp = (a, b) -> a.name.compareToIgnoreCase(b.name); break;
            default: cmp = (a, b) -> Integer.compare(b.bitrate, a.bitrate);
        }
        Collections.sort(stations, cmp);
    }

    // ======================= favoritos =======================

    private void loadFavs() {
        try {
            String s = prefs.getString("or_favs", null);
            if (s == null) return;
            JSONObject o = new JSONObject(s);
            java.util.Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                JSONObject v = o.optJSONObject(k);
                if (v == null) continue;
                Station st = new Station();
                st.uuid = v.optString("stationuuid", k);
                st.name = v.optString("name", "Radio");
                st.url = v.optString("url_resolved", v.optString("url", ""));
                st.homepage = v.optString("homepage", "");
                st.favicon = v.optString("favicon", "");
                st.tags = v.optString("tags", "");
                st.country = v.optString("country", "");
                st.countryCode = v.optString("countrycode", "");
                st.codec = v.optString("codec", "");
                st.bitrate = v.optInt("bitrate", 0);
                st.hls = v.optInt("hls", 0);
                st.votes = v.optInt("votes", 0);
                favs.put(st.uuid, st);
            }
        } catch (Exception ignored) {
        }
    }

    private void saveFavs() {
        try {
            JSONObject o = new JSONObject();
            for (Station s : favs.values()) {
                JSONObject v = new JSONObject();
                v.put("stationuuid", s.uuid);
                v.put("name", s.name);
                v.put("url_resolved", s.url);
                v.put("url", s.url);
                v.put("homepage", s.homepage);
                v.put("favicon", s.favicon);
                v.put("tags", s.tags);
                v.put("country", s.country);
                v.put("countrycode", s.countryCode);
                v.put("codec", s.codec);
                v.put("bitrate", s.bitrate);
                v.put("hls", s.hls);
                v.put("votes", s.votes);
                o.put(s.uuid, v);
            }
            prefs.edit().putString("or_favs", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private void toggleFavByUuid(String uuid) {
        Station s = favs.get(uuid);
        if (s != null) {
            favs.remove(uuid);
            toast("Quitado de favoritos");
        } else {
            Station found = null;
            for (Station x : stations) if (uuid.equals(x.uuid)) { found = x; break; }
            if (found == null && current != null && uuid.equals(current.uuid)) found = current;
            if (found != null) {
                favs.put(uuid, found);
                toast("Añadido a favoritos ❤️");
            }
        }
        saveFavs();
        if (onlyFavs) loadStations(); else if (adapter != null) adapter.notifyFavChanged(uuid);
    }

    private void toggleFav(Station s) {
        if (s == null || s.uuid == null || s.uuid.isEmpty()) return;
        if (favs.containsKey(s.uuid)) favs.remove(s.uuid);
        else favs.put(s.uuid, s);
        saveFavs();
        if (adapter != null) adapter.notifyFavChanged(s.uuid);
        if (onlyFavs) loadStations();
    }

    // ======================= reproduccion =======================

    private void playStationAt(Station st) {
        playStation(st);
    }

    private void playStation(Station st) {
        if (st == null) return;
        CrashDiagnostics.record("station.selected", "name=" + CrashDiagnostics.sanitize(st.name) + " bitrate=" + st.bitrate);
        st = applyPreferredStream(st);
        current = st;
        rememberRecent(st);
        updateMiniPlayer();
        songTitle = "";
        songArtist = "";
        songSource = "";
        lastAppliedArtist = null; // Paso 49
        lastAppliedTitle = null;
        songTitleView.setText("En vivo");
        songArtistView.setText("Buscando qué suena ahora…");
        songSrcView.setText("");
        stNameView.setText("📻 " + st.name);
        DocumentTitleHolder.title = "▶ " + st.name + " · OndaRadio";
        setArt(st.favicon);
        openSheet();
        startPillTicker();

        // motor interno (sin pegar URL): reproducir YA + fondo GetRealLink/resolver
        String orig = st.effectiveUrl();
        playInternal(st, orig);

        new Thread(asyncBackground(st, orig)).start();

        startSongPoll(st);
        startIcy(st);
        variantsLoading = true;
        renderQuality();
        loadVariants(st);
    }

    private Runnable asyncBackground(final Station st, final String orig) {
        return () -> Executors.newSingleThreadExecutor().submit(() -> {
            String want = null;
            try {
                String real = Station.fetchRealLink(repo.base(), st.uuid);
                if (real != null && !real.isEmpty()) want = real;
                else {
                    String key = (st.uuid != null && !st.uuid.isEmpty()) ? st.uuid : orig;
                    RadioBrowserRepository.Resolved res = null;
                    synchronized (resolvedCache) {
                        String cached = resolvedCache.get(key);
                        if (cached != null) {
                            res = new RadioBrowserRepository.Resolved();
                            res.url = cached;
                        }
                    }
                    if (res == null) {
                        res = repo.resolveStreamUrl(orig);
                        if (res != null) {
                            synchronized (resolvedCache) { resolvedCache.put(key, res.url); }
                        }
                    }
                    if (res != null && res.url != null) want = res.url;
                    if (res != null && res.alternates != null && !res.alternates.isEmpty()
                            && current != null && (siblingList == null || siblingList.size() <= 1)) {
                        List<Station> alts = new ArrayList<>();
                        alts.add(current);
                        for (String u : res.alternates) {
                            Station v = copyStation(current);
                            v.url = u;
                            v.bitrate = bitrateFromUrl(u, current.bitrate);
                            v.codec = codecFromUrl(u, current.codec);
                            alts.add(v);
                        }
                        final List<Station> finAlts = alts;
                        ui.post(() -> { siblingList = finAlts; renderQuality(); });
                    }
                }
            } catch (Exception ignored) {
            }
            if (want != null && !want.equals(orig) && current != null && st.effectiveUrl().equals(orig)
                    && !rbIsPlaying()) {
                final String w = want;
                ui.post(() -> {
                    if (current == null) return;
                    Station ns = copyStation(current);
                    ns.url = w;
                    ns.bitrate = bitrateFromUrl(w, current.bitrate);
                    ns.codec = codecFromUrl(w, current.codec);
                    current = ns;
                    playInternal(ns, w);
                    startIcy(ns);
                });
            }
        });
    }

    private void playInternal(Station st, String url) {
        // .pls/.m3u nunca va al reproductor: se resuelve primero (mecanica AIMP)
        if (isPlsOrM3uNotHls(url)) {
            new Thread(() -> {
                RadioBrowserRepository.Resolved r = repo.resolveStreamUrl(url);
                String u2 = (r != null && r.url != null) ? r.url : url;
                ui.post(() -> {
                    Station ns = copyStation(st);
                    ns.url = u2;
                    ns.bitrate = bitrateFromUrl(u2, st.bitrate);
                    ns.codec = codecFromUrl(u2, st.codec);
                    sendPlay(ns, r != null ? r.alternates : null);
                });
            }).start();
            return;
        }
        sendPlay(st, null);
    }

    private void sendPlay(Station st, List<String> alternates) {
        current = st;
        List<Station> vars = null;
        if (alternates != null && !alternates.isEmpty()) {
            vars = new ArrayList<>();
            vars.add(st);
            for (String u : alternates) {
                Station v = copyStation(st);
                v.url = u;
                v.bitrate = bitrateFromUrl(u, st.bitrate);
                v.codec = codecFromUrl(u, st.codec);
                vars.add(v);
            }
            siblingList = vars;
            renderQuality();
        } else if (siblingList != null && !siblingList.isEmpty()) {
            vars = siblingList;
        }

        Intent svc = new Intent(this, PlaybackService.class);
        svc.setAction(PlaybackService.ACTION_PLAY_STATION);
        svc.putExtra(PlaybackService.EXTRA_NAME, st.name);
        svc.putExtra(PlaybackService.EXTRA_URL, st.effectiveUrl());
        svc.putExtra(PlaybackService.EXTRA_UUID, st.uuid);
        svc.putExtra(PlaybackService.EXTRA_HLS, st.hls);
        if (vars != null && !vars.isEmpty()) {
            ArrayList<String> urls = new ArrayList<>();
            for (Station v : vars) urls.add(v.effectiveUrl());
            svc.putExtra(PlaybackService.EXTRA_VARIANTS, urls);
        }
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);

        // si el servicio ya esta enlazado, conectamos el callback
        if (service != null) service.setCallback(serviceCallback);
        playBtn.setText("⏸");
        playStartAt = System.currentTimeMillis();
    }

    private boolean rbIsPlaying() {
        if (service != null) {
            try { return service.isPlaying(); } catch (Exception ignored) {}
        }
        return false;
    }

    private void togglePlay() {
        if (service == null) {
            if (current != null) playInternal(current, current.effectiveUrl());
            return;
        }
        if (service.isPlaying()) {
            service.pause();
            playBtn.setText("▶");
        } else {
            // si la sesion esta parada/caliente, re-disparar la estacion actual
            if (service.currentStation() == null && current != null) {
                playInternal(current, current.effectiveUrl());
            } else {
                service.play();
            }
            playBtn.setText("⏸");
        }
    }

    private void playPrevNext(int dir) {
        if (stations.isEmpty() || current == null) return;
        int idx = stations.indexOf(current);
        if (idx < 0) {
            // buscar por uuid
            for (int i = 0; i < stations.size(); i++) if (stations.get(i).uuid.equals(current.uuid)) { idx = i; break; }
        }
        if (idx < 0) idx = 0;
        int n = (idx + dir + stations.size()) % stations.size();
        playStation(stations.get(n));
    }

    // ======================= variantes / calidad =======================

    private void loadVariants(Station st) {
        new Thread(() -> {
            List<Station> sibs = findSiblings(st);
            if (sibs == null || sibs.size() <= 1) {
                sibs = searchVariantsInDirectory(st);
            }
            if (sibs == null || sibs.size() <= 1) {
                List<Station> bv = builtinVariants(st);
                if (bv != null && bv.size() > 1) sibs = bv;
            }
            if (sibs == null) sibs = new ArrayList<>();
            if (sibs.isEmpty()) sibs.add(st);
            // mezclar builtin si faltan (Paradise/Caroline)
            List<Station> bv0 = builtinVariants(st);
            if (bv0 != null && bv0.size() > 1) {
                for (Station v : bv0) {
                    boolean have = false;
                    for (Station s : sibs) if (streamKey(s.effectiveUrl()).equals(streamKey(v.effectiveUrl()))) { have = true; break; }
                    if (!have) sibs.add(v);
                }
            }
            sibs = sortByFib(sibs);
            final List<Station> fin = dedupByKey(sibs);
            // asegurar que la actual esta
            ui.post(() -> {
                siblingList = fin;
                variantsLoading = false;
                renderQuality();
                if (bestQualityPref) maybePickBest();
                else pickStartQuality();
                renderQuality();
            });
        }).start();
    }

    private List<Station> findSiblings(Station st) {
        Map<String, List<Station>> groups = groupStations(stations);
        List<Station> g = groups.get(baseName(st.name));
        if (g != null && !g.isEmpty()) return new ArrayList<>(g);
        return null;
    }

    private List<Station> searchVariantsInDirectory(Station st) {
        try {
            String q = java.net.URLEncoder.encode(baseName(st.name) != null ? baseName(st.name) : st.name, "UTF-8");
            String b = repo.base();
            String text = repo.getText(b + "/stations/search?hidebroken=true&limit=60&order=votes&reverse=true&name=" + q);
            if (text == null) return null;
            JSONArray arr = new JSONArray(text);
            List<Station> all = Station.fromJsonArray(arr);
            Map<String, List<Station>> groups = groupStations(all);
            List<Station> g = groups.get(baseName(st.name));
            if (g != null && g.size() > 1) return g;
        } catch (Exception ignored) {
        }
        return null;
    }

    private Map<String, List<Station>> groupStations(List<Station> list) {
        Map<String, List<Station>> groups = new LinkedHashMap<>();
        if (list == null) return groups;
        for (Station s : list) {
            if (s.effectiveUrl() == null || s.effectiveUrl().isEmpty()) continue;
            String key = baseName(s.name);
            if (key == null || key.isEmpty()) key = s.name.toLowerCase(Locale.ROOT);
            List<Station> g = groups.get(key);
            if (g == null) { g = new ArrayList<>(); groups.put(key, g); }
            String k = streamKey(s.effectiveUrl());
            boolean dup = false;
            for (Station x : g) if (streamKey(x.effectiveUrl()).equals(k)) { dup = true; break; }
            if (!dup) g.add(s);
        }
        // dentro de cada grupo: quedarse con la mejor fibra por clave unica
        for (List<Station> g : groups.values()) {
            Map<String, Station> best = new HashMap<>();
            for (Station s : g) {
                String k = streamKey(s.effectiveUrl());
                Station old = best.get(k);
                if (old == null || fibScore(s) > fibScore(old)) best.put(k, s);
            }
            List<Station> arr = new ArrayList<>(best.values());
            arr.sort((a, b) -> {
                int c = Integer.compare(fibScore(b), fibScore(a));
                if (c != 0) return c;
                return Integer.compare(effBitrate(b), effBitrate(a));
            });
            g.clear();
            g.addAll(arr);
        }
        return groups;
    }

    private List<Station> sortByFib(List<Station> in) {
        List<Station> copy = new ArrayList<>(in);
        copy.sort((a, b) -> {
            int c = Integer.compare(fibScore(b), fibScore(a));
            if (c != 0) return c;
            return Integer.compare(effBitrate(b), effBitrate(a));
        });
        return copy;
    }

    private List<Station> dedupByKey(List<Station> in) {
        List<Station> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Station s : in) {
            String k = streamKey(s.effectiveUrl());
            if (seen.add(k)) out.add(s);
        }
        return out;
    }

    private void renderQuality() {
        if (qualityRow == null) return;
        qualityRow.removeAllViews();
        List<Station> sibs = siblingList != null ? siblingList : (current != null ? singleton(current) : new ArrayList<>());
        List<Station> uniq = dedupByKey(sibs);
        String curKey = current != null ? streamKey(current.effectiveUrl()) : "";
        if (uniq.size() <= 1) {
            Station s = !uniq.isEmpty() ? uniq.get(0) : current;
            Button b = qBtn(qualityNum(s), true);
            qualityRow.addView(b);
            Button reload = qBtn("↻", false);
            reload.setOnClickListener(v -> {
                if (current != null) { variantsLoading = true; siblingList = null; loadVariants(current); }
            });
            qualityRow.addView(reload);
            return;
        }
        for (Station s : uniq) {
            boolean on = streamKey(s.effectiveUrl()).equals(curKey);
            Button b = qBtn(qualityNum(s), on);
            b.setOnClickListener(v -> switchQuality(s));
            qualityRow.addView(b);
        }
    }

    private List<Station> singleton(Station s) {
        List<Station> l = new ArrayList<>();
        l.add(s);
        return l;
    }

    private Button qBtn(String txt, boolean on) {
        Button b = new Button(this);
        b.setText(txt);
        b.setTextColor(on ? Color.rgb(180, 255, 180) : Color.WHITE);
        b.setTextSize(15);
        b.setBackground(roundRect(on ? Color.rgb(46, 90, 46) : Color.rgb(52, 52, 70), 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.setMargins(dp(3), 0, dp(3), 0);
        b.setLayoutParams(lp);
        b.setMinWidth(dp(52));
        b.setPadding(dp(10), 0, dp(10), 0);
        return b;
    }

    private void switchQuality(Station s) {
        if (s == null || s.effectiveUrl() == null || s.effectiveUrl().isEmpty()) return;
        s = applyPreferredStream(s);
        current = s;
        playInternal(s, s.effectiveUrl());
        renderQuality();
        startIcy(s);
        toast("Señal: " + qualityLabel(s) + " 🔊");
    }

    private void maybePickBest() {
        if (!bestQualityPref || siblingList == null || siblingList.size() <= 1 || current == null) return;
        Station best = siblingList.get(0);
        if (best != null && !streamKey(best.effectiveUrl()).equals(streamKey(current.effectiveUrl()))) switchQuality(best);
    }

    private void pickStartQuality() {
        if (current == null || siblingList == null || siblingList.size() <= 1) return;
        Station exact = null, under = null, over = null, unknown = null;
        for (Station s : siblingList) {
            int b = effBitrate(s);
            if (b == 128 && exact == null) exact = s;
            else if (b > 0 && b < 128 && (under == null || b > effBitrate(under))) under = s;
            else if (b > 128 && (over == null || b < effBitrate(over))) over = s;
            else if (b == 0 && unknown == null) unknown = s;
        }
        Station want = exact != null ? exact : (under != null ? under : (over != null ? over : unknown));
        if (want != null && !streamKey(want.effectiveUrl()).equals(streamKey(current.effectiveUrl()))) switchQuality(want);
    }

    // ======================= titulo en vivo =======================

    private void startIcy(Station st) {
        stopIcy();
        if (st == null) return;
        icyReader = new IcyReader(st.effectiveUrl(), st.name, new IcyReader.Listener() {
            @Override public void onSong(String streamTitle, String source) {
                applySong(streamTitle, source);
            }

            @Override public void onStreamInfo(String name, String genre, int bitrate) {
                ui.post(() -> {
                    if (genre != null && !genre.isEmpty() && current != null) {
                        stNameView.setText("📻 " + current.name + " · " + genre);
                    }
                    if (bitrate > 0 && current != null) {
                        current.bitrate = bitrate;
                        renderQuality();
                    }
                });
            }
        });
        icyReader.start();
    }

    private void stopIcy() {
        if (icyReader != null) {
            icyReader.stop();
            icyReader = null;
        }
    }

    private void stopSongPoll() {
        Thread old = songPollThread;
        songPollThread = null;
        if (old != null) old.interrupt();
        okhttp3.Call active = songPollCall.getAndSet(null);
        if (active != null) active.cancel();
        CrashDiagnostics.record("metadata.poller.stop", "threadPresent=" + (old != null) + " requestCancelled=" + (active != null));
    }

    private void startSongPoll(Station st) {
        stopSongPoll();
        final Station expectedStation = st;
        songPollThread = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted() && current == expectedStation) {
                pollSongOnce(expectedStation, songPollCall);
                try { Thread.sleep(20000); } catch (InterruptedException e) { break; }
            }
        }, "song-poll");
        songPollThread.setDaemon(true);
        songPollThread.start();
    }

    private void pollSongOnce(Station st, AtomicReference<okhttp3.Call> activeCall) {
        if (st == null) return;
        String[] hit = pollSongViaApi(st, activeCall);
        if (hit != null && hit[0] != null && !hit[0].trim().isEmpty() && !isJunkTitle(hit[0])) {
            final String song = hit[0].trim();
            final String src = hit.length > 1 ? hit[1] : "api";
            ui.post(() -> { if (current == st) applySong(song, src); });
            return;
        }
        if (Thread.currentThread().isInterrupted() || current != st) return;
        String viaStatus = pollSongViaStatus(st, activeCall);
        if (viaStatus != null && !isJunkTitle(viaStatus)) {
            final String song = viaStatus;
            ui.post(() -> { if (current == st) applySong(song, "status"); });
        }
    }

    /** Devuelve {cancion, fuente} o null. SomaFM lastPlaying / Paradise aren't CORS here: native reads direct. */
    private String[] pollSongViaApi(Station st, AtomicReference<okhttp3.Call> activeCall) {
        try {
            URL u = new URL(st.effectiveUrl());
            String host = u.getHost().toLowerCase(Locale.ROOT);
            if (host.contains("somafm.com")) {
                String id = stationSlugFromUrl(u);
                String text = repo.getText("https://somafm.com/channels.json", activeCall);
                if (text != null) {
                    JSONArray chans = new JSONObject(text).optJSONArray("channels");
                    if (chans != null) {
                        for (int i = 0; i < chans.length(); i++) {
                            JSONObject c = chans.optJSONObject(i);
                            if (c != null && id.equals(c.optString("id", ""))) {
                                String lp = c.optString("lastPlaying", "");
                                if (!lp.isEmpty()) return new String[]{lp, "api"};
                            }
                        }
                    }
                }
                return null;
            }
            if (host.contains("radioparadise.com")) {
                String chan = (u.getPath().contains("mellow") || u.getPath().contains("world") || u.getPath().contains("rock")) ? "1" : "main";
                String text = repo.getText("https://api.radioparadise.com/api/now_playing?chan=" + chan, activeCall);
                if (text != null) {
                    JSONObject o = new JSONObject(text);
                    String title = o.optString("title", "");
                    String artist = o.optString("artist", "");
                    if (!title.isEmpty()) return new String[]{(artist.isEmpty() ? "" : artist + " - ") + title, "api"};
                }
                return null;
            }
            if (host.contains("laut.fm")) {
                String slug = stationSlugFromUrl(u);
                if (!slug.isEmpty()) {
                    String text = repo.getText("https://api.laut.fm/station/" + slug + "/current_song?format=json", activeCall);
                    if (text != null) {
                        JSONObject o = new JSONObject(text);
                        String title = o.optString("title", "");
                        String artist = o.optString("artist", "");
                        // laut current_song a veces trae {song:{title,artist}} segun version
                        JSONObject song = o.optJSONObject("current_song");
                        if (song != null) {
                            title = song.optString("title", title);
                            artist = song.optString("artist", artist);
                        }
                        JSONObject s2 = o.optJSONObject("song");
                        if (s2 != null) {
                            title = s2.optString("title", title);
                            artist = s2.optString("artist", artist);
                        }
                        if (!title.isEmpty()) return new String[]{(artist.isEmpty() ? "" : artist + " - ") + title, "api"};
                    }
                }
                return null;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String pollSongViaStatus(Station st, AtomicReference<okhttp3.Call> activeCall) {
        try {
            URL u = new URL(IcyReader.icyHttpsUrl(st.effectiveUrl()));
            String base = u.getProtocol() + "://" + u.getAuthority();
            // Icecast status-json.xsl por mount exacto
            String text = repo.getText(base + "/status-json.xsl", activeCall);
            if (text != null) {
                JSONObject root = new JSONObject(text);
                JSONObject stats = root.optJSONObject("icestats");
                if (stats != null) {
                    Object srcObj = stats.opt("source");
                    JSONArray arr;
                    if (srcObj instanceof JSONArray) arr = (JSONArray) srcObj;
                    else if (srcObj instanceof JSONObject) { arr = new JSONArray(); arr.put((JSONObject) srcObj); }
                    else arr = null;
                    if (arr != null) {
                        String mount = u.getPath();
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject s = arr.optJSONObject(i);
                            if (s == null) continue;
                            String listen = s.optString("listenurl", "");
                            if (listen.endsWith(mount) || mount.endsWith(pathOf(listen))) {
                                String title = s.optString("title", "");
                                if (!title.isEmpty() && !isJunkTitle(title)) return title;
                            }
                        }
                    }
                }
            }
            // SHOUTcast /currentsong?sid=
            String cs = repo.getText(base + "/currentsong?sid=1", activeCall);
            if (cs != null && !cs.trim().isEmpty() && !isJunkTitle(cs.trim())) return cs.trim();
        } catch (Exception ignored) {
        }
        return null;
    }

    private String pathOf(String url) {
        try { return new URL(url).getPath(); } catch (Exception e) { return url; }
    }

    private String stationSlugFromUrl(URL u) {
        String p = u.getPath();
        if (p == null) return "";
        String[] parts = p.split("/");
        for (String part : parts) if (!part.isEmpty()) return part;
        return "";
    }

    private void applySong(String raw, String source) {
        if (raw == null || raw.trim().isEmpty() || isJunkTitle(raw)) return;
        // Paso 49: corta el bucle metadata.song. Antes: esta cancion salia por
        // notifySong ("Artista \u2014 Titulo", raya larga) y volvia por
        // onSongChanged -> applySongTitle -> aqui; como splitArtistTitle solo
        // parte por " - " (guion), la raya no se partia, el artista quedaba
        // vacio, la UI se repintaba y notifySong/fetchArtwork se relanzaban
        // cada ~10 ms alternando titulo largo (32) y titulo solo (13).
        // Ahora: 1) splitArtistTitle tambien parte por raya larga/corta,
        // 2) si artista+titulo ya son los mostrados no se hace nada,
        // 3) un eco con solo el titulo no borra el artista ya conocido.
        String[] parts = splitArtistTitle(raw.trim());
        String candArtist = parts[0];
        String candTitle = parts[1];
        if (candArtist.equals(lastAppliedArtist) && candTitle.equals(lastAppliedTitle)) return;
        if (candArtist.isEmpty() && candTitle.equals(lastAppliedTitle)
                && lastAppliedArtist != null && !lastAppliedArtist.isEmpty()) {
            candArtist = lastAppliedArtist;
            if (candArtist.equals(lastAppliedArtist) && candTitle.equals(lastAppliedTitle)) return;
        }
        lastAppliedArtist = candArtist;
        lastAppliedTitle = candTitle;
        CrashDiagnostics.record("metadata.songAccepted", "source=" + source + " artistLength=" + candArtist.length() + " titleLength=" + candTitle.length());
        songArtist = candArtist;
        songTitle = candTitle;
        songSource = source;
        final String showArtist = songArtist;
        final String showTitle = songTitle;
        final String showSource = songSource;
        ui.post(() -> {
            if (songTitleView != null) songTitleView.setText(showTitle.isEmpty() ? "En vivo" : showTitle);
            if (songArtistView != null) songArtistView.setText(showArtist.isEmpty() ? (current != null ? current.name : "") : showArtist + (showSource.isEmpty() ? "" : ""));
            if (songSrcView != null) songSrcView.setText(showSource.isEmpty() ? "" : "\u266a " + sourceLabel(showSource));
            if (service != null) {
                String mediaTitle = showTitle.isEmpty() ? (current != null ? current.name : "OndaRadio") : showTitle;
                service.notifySong(showArtist.isEmpty() ? mediaTitle : showArtist + " — " + mediaTitle);
                service.updateMediaMetadata(mediaTitle, showArtist, artworkBytes());
            }
            updateMiniPlayer();
            // caratula iTunes (sin CORS aqui, directo)
            String q = (showArtist + " " + showTitle).trim();
            if (!q.isEmpty()) fetchArtwork(q);
        });
    }

    private void applySongTitle(String raw) {
        if (raw != null && !raw.isEmpty()) applySong(raw, songSource.isEmpty() ? "icy" : songSource);
    }

    private String sourceLabel(String src) {
        if ("api".equals(src)) return "API de la emisora";
        if ("icy".equals(src)) return "Título del flujo (ICY)";
        if ("status".equals(src)) return "Servidor de la emisora";
        return "";
    }

    private String[] splitArtistTitle(String raw) {
        // "Artista - Titulo" separa; si no, todo es titulo. Paso 49: tambien
        // aceptar la raya larga/corta con la que notifySong devuelve la
        // cancion ("Artista \u2014 Titulo"); sin esto el eco nunca coincidia.
        int bestIdx = -1, bestLen = 0;
        String[] seps = {" - ", " \u2014 ", " \u2013 "};
        for (String sep : seps) {
            int idx = raw.indexOf(sep);
            if (idx > 0 && idx < raw.length() - sep.length()
                    && (bestIdx < 0 || idx < bestIdx)) {
                bestIdx = idx;
                bestLen = sep.length();
            }
        }
        if (bestIdx >= 0) {
            return new String[]{raw.substring(0, bestIdx).trim(), raw.substring(bestIdx + bestLen).trim()};
        }
        return new String[]{"", raw};
    }

    // ======================= caratula =======================

    private void setArt(String src) {
        if (artView == null) return;
        if (src == null || src.isEmpty()) {
            artBitmap = null;
            artView.setImageBitmap(null);
            artView.setBackgroundColor(Color.rgb(30, 30, 44));
            return;
        }
        Bitmap cached;
        synchronized (artCache) { cached = artCache.get(src); }
        if (cached != null) {
            artView.setImageBitmap(cached);
            artBitmap = cached;
            if (service != null) service.updateMediaMetadata(songTitle.isEmpty() ? (current != null ? current.name : "OndaRadio") : songTitle, songArtist, artworkBytes());
            return;
        }
        new Thread(() -> {
            Bitmap b = downloadBitmap(src, 180000);
            if (b != null) {
                synchronized (artCache) { artCache.put(src, b); }
                ui.post(() -> { if (artView != null) { artView.setImageBitmap(b); artBitmap = b; if (service != null) service.updateMediaMetadata(songTitle.isEmpty() ? (current != null ? current.name : "OndaRadio") : songTitle, songArtist, artworkBytes()); } });
            }
        }).start();
    }

    private void fetchArtwork(String query) {
        CrashDiagnostics.record("artwork.search", "queryLength=" + (query == null ? 0 : query.length()));
        new Thread(() -> {
            String art = null;
            try {
                String enc = java.net.URLEncoder.encode(query, "UTF-8");
                String text = repo.getText("https://itunes.apple.com/search?term=" + enc + "&entity=song&limit=1");
                if (text != null) {
                    JSONArray results = new JSONObject(text).optJSONArray("results");
                    if (results != null && results.length() > 0) {
                        String a = results.optJSONObject(0).optString("artworkUrl100", "");
                        if (!a.isEmpty()) art = a.replace("100x100bb", "600x600bb");
                    }
                }
                if (art == null || art.isEmpty()) {
                    String dt = repo.getText("https://api.deezer.com/search?q=" + enc + "&limit=1");
                    if (dt != null) {
                        JSONArray data = new JSONObject(dt).optJSONArray("data");
                        if (data != null && data.length() > 0) {
                            JSONObject album = data.optJSONObject(0).optJSONObject("album");
                            if (album != null) art = album.optString("cover_medium", "");
                        }
                    }
                }
            } catch (Exception error) {
                CrashDiagnostics.recordException("artwork.search.error", error);
            }
            if (art != null && !art.isEmpty()) {
                final String fin = art;
                ui.post(() -> { setArt(fin); if (service != null) service.updateMediaMetadata(songTitle.isEmpty() ? (current != null ? current.name : "OndaRadio") : songTitle, songArtist, artworkBytes()); });
            }
        }).start();
    }

    private static byte[] readArtworkBytes(InputStream input) throws java.io.IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            total += count;
            if (total > MAX_ART_BYTES) return null;
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static Bitmap decodeArtwork(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        while ((bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) && sample < 128) sample *= 2;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
    }

    private Bitmap downloadBitmap(String src, int timeoutMs) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(src).openConnection();
            connection.setConnectTimeout(timeoutMs / 10);
            connection.setReadTimeout(timeoutMs / 10);
            connection.setRequestProperty("User-Agent", "OndaRadio/1.0");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream in = connection.getInputStream()) {
                return decodeArtwork(readArtworkBytes(in));
            }
        } catch (Exception error) {
            CrashDiagnostics.recordException("artwork.download.error", error);
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    // ======================= helpers de dominio =======================

    private Station copyStation(Station s) {
        Station n = new Station();
        n.uuid = s.uuid; n.name = s.name; n.url = s.url; n.homepage = s.homepage;
        n.favicon = s.favicon; n.tags = s.tags; n.country = s.country; n.countryCode = s.countryCode;
        n.codec = s.codec; n.bitrate = s.bitrate; n.hls = s.hls; n.votes = s.votes;
        return n;
    }

    // Señales preferidas verificadas (https) — misma tabla que la web
    private static final Map<String, String[]> PREFERRED = new HashMap<>();
    static {
        PREFERRED.put("radio caroline", new String[]{"https://stream.radiocaroline.net/stream", "MP3", "128"});
        PREFERRED.put("radio paradise", new String[]{"https://stream-uk1.radioparadise.com/aac-320", "AAC", "320"});
        PREFERRED.put("radio paradise main mix", new String[]{"https://stream-uk1.radioparadise.com/aac-320", "AAC", "320"});
    }

    private Station applyPreferredStream(Station st) {
        if (st == null) return null;
        String[] pref = PREFERRED.get(baseName(st.name));
        if (pref != null && pref[0] != null && !pref[0].equals(st.effectiveUrl())) {
            Station n = copyStation(st);
            n.url = pref[0];
            n.codec = pref[1];
            try { n.bitrate = Integer.parseInt(pref[2]); } catch (Exception ignored) {}
            return n;
        }
        return st;
    }

    private Map<String, List<Station>> builtinMap() {
        Map<String, List<Station>> m = new HashMap<>();
        return m;
    }

    private List<Station> builtinVariants(Station st) {
        String key = baseName(st != null ? st.name : "");
        if (key == null) return null;
        List<Station> out = new ArrayList<>();
        if (key.equals("radio paradise") || key.equals("radio paradise main mix")) {
            String[][] v = {
                    {"https://stream-uk1.radioparadise.com/aac-320", "AAC", "320"},
                    {"https://stream-uk1.radioparadise.com/mp3-320", "MP3", "320"},
                    {"https://stream-uk1.radioparadise.com/mp3-192", "MP3", "192"},
                    {"https://stream-uk1.radioparadise.com/aac-128", "AAC", "128"},
                    {"https://stream-uk1.radioparadise.com/mp3-128", "MP3", "128"},
                    {"https://stream-uk1.radioparadise.com/aac-64", "AAC", "64"}
            };
            for (String[] row : v) {
                Station s = copyStation(st);
                s.url = row[0]; s.codec = row[1];
                try { s.bitrate = Integer.parseInt(row[2]); } catch (Exception ignored) {}
                out.add(s);
            }
            return dedupByKey(out);
        }
        if (key.equals("radio caroline")) {
            Station a = copyStation(st); a.url = "https://stream.radiocaroline.net/stream"; a.codec = "MP3"; a.bitrate = 128;
            Station b = copyStation(st); b.url = "https://radiocaroline.ice.infomaniak.ch/radiocaroline-128.mp3"; b.codec = "MP3"; b.bitrate = 128;
            out.add(a); out.add(b);
            return dedupByKey(out);
        }
        return null;
    }

    private boolean isPlsOrM3uNotHls(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.ROOT);
        return (u.contains(".pls") || u.contains(".m3u")) && !u.contains(".m3u8");
    }

    static int bitrateFromUrl(String url, int fallback) {
        if (url == null) return fallback;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("-(\\d+)-(mp3|aac)").matcher(url.toLowerCase(Locale.ROOT));
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (Exception ignored) {}
        }
        return fallback;
    }

    static String codecFromUrl(String url, String fallback) {
        if (url == null) return fallback;
        String p = url.toLowerCase(Locale.ROOT);
        try { p = new URL(url).getPath().toLowerCase(Locale.ROOT); } catch (Exception ignored) {}
        if (p.contains(".flac")) return "FLAC";
        if (p.contains(".opus")) return "OPUS";
        if (p.endsWith(".ogg")) return "OGG";
        if (p.contains("aac")) return "AAC";
        if (p.contains(".mp3")) return "MP3";
        return fallback;
    }

    static int effBitrate(Station s) {
        if (s == null) return 0;
        if (s.bitrate > 0) return s.bitrate;
        String u = s.effectiveUrl();
        String wc = codecFromUrl(u, "");
        if ("FLAC".equals(wc)) return 1024;
        if (u != null && (u.contains("dance.ogg") || u.contains("retrodance.ogg"))) return 160;
        return bitrateFromUrl(u, 0);
    }

    static String qualityLabel(Station s) {
        int b = effBitrate(s);
        String c = codecFromUrl(s != null ? s.effectiveUrl() : "", "");
        if ((c == null || c.isEmpty()) && s != null && s.codec != null) c = s.codec.toUpperCase(Locale.ROOT).replace("AAC+", "AAC");
        if (b > 0) return (c != null && !c.isEmpty() ? c + " · " : "") + b + " kbps";
        return (c != null && !c.isEmpty()) ? c : "—";
    }

    static String qualityNum(Station s) {
        int b = effBitrate(s);
        if (b > 0) return String.valueOf(b);
        String wc = codecFromUrl(s != null ? s.effectiveUrl() : "", "");
        if (wc != null && !wc.isEmpty()) return wc;
        String c = (s != null && s.codec != null) ? s.codec.toUpperCase(Locale.ROOT).replace("AAC+", "AAC") : "";
        return c.isEmpty() ? "—" : c;
    }

    static String streamKey(String u) {
        if (u == null) return "";
        try {
            URL x = new URL(u);
            String path = x.getPath() == null ? "" : x.getPath().toLowerCase(Locale.ROOT);
            path = path.replaceAll("\\.(pls|m3u8?)$", "");
            return x.getHost().toLowerCase(Locale.ROOT) + "|" + path;
        } catch (Exception e) {
            return u;
        }
    }

    static String baseName(String n) {
        if (n == null) return "";
        String s = n.toLowerCase(Locale.ROOT);
        s = s.replaceAll("\\(.*?\\)", " ");
        s = s.replaceAll("(?i)\\d+\\s*k[a-z]*\\b", " ");
        s = s.replaceAll("(?i)\\b(320k?aac|aac\\+|aacp|flac\\+meta)\\b", " ");
        s = s.replaceAll("(?i)\\b(320|256|192|144|96|64|48|32|1441|1024|flac|aac|mp3|ogg|opus|hls|hd)\\b", " ");
        s = s.replaceAll("(?i)\\b(eu|us|uk|fm)\\b", " ");
        s = s.replaceAll("[^a-z0-9 ]", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    static boolean isJunkTitle(String t) {
        if (t == null) return true;
        String s = t.trim();
        if (s.length() < 3) return true;
        String l = s.toLowerCase(Locale.ROOT);
        if (l.startsWith("http://") || l.startsWith("https://")) return true;
        if (l.contains("tracklist")) return true;
        if (l.matches("^\\d+\\s*kbps?\\b.*") && s.length() < 14) return true;
        return false;
    }

    private static boolean fibHost(String u) {
        try {
            String h = new URL(u).getHost();
            if (h == null || h.isEmpty()) return true;
            return h.matches("[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+");
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean fibPath(String u) {
        try {
            String p = new URL(u).getPath();
            return p == null || p.isEmpty() || p.equals("/") || p.endsWith("/");
        } catch (Exception e) {
            return false;
        }
    }

    static int fibScore(Station s) {
        int sc = 0;
        String u = s != null ? s.effectiveUrl() : "";
        if (u.toLowerCase(Locale.ROOT).startsWith("https:")) sc += 3;
        if (fibHost(u)) sc += 10;
        if (!fibPath(u)) sc += 5;
        sc += effBitrate(s) / 1000;
        return sc;
    }


    // ======================= historial local persistente =======================

    private String stationHistoryKey(Station station) {
        if (station == null) return "";
        if (station.uuid != null && !station.uuid.isEmpty()) return station.uuid;
        return streamKey(station.effectiveUrl());
    }

    private void rememberRecent(Station station) {
        if (station == null || station.effectiveUrl() == null || station.effectiveUrl().isEmpty()) return;
        String key = stationHistoryKey(station);
        for (int i = recents.size() - 1; i >= 0; i--) {
            if (key.equals(stationHistoryKey(recents.get(i)))) recents.remove(i);
        }
        recents.add(0, copyStation(station));
        while (recents.size() > MAX_RECENTS) recents.remove(recents.size() - 1);
        saveRecents();
    }

    private void loadRecents() {
        recents.clear();
        try {
            JSONArray array = new JSONArray(prefs.getString("or_recent_stations", "[]"));
            for (int i = 0; i < array.length() && recents.size() < MAX_RECENTS; i++) {
                JSONObject v = array.optJSONObject(i);
                if (v == null) continue;
                Station st = new Station();
                st.uuid = v.optString("stationuuid", "");
                st.name = v.optString("name", "Radio");
                st.url = v.optString("url", "");
                st.homepage = v.optString("homepage", "");
                st.favicon = v.optString("favicon", "");
                st.tags = v.optString("tags", "");
                st.country = v.optString("country", "");
                st.countryCode = v.optString("countrycode", "");
                st.codec = v.optString("codec", "");
                st.bitrate = v.optInt("bitrate", 0);
                st.hls = v.optInt("hls", 0);
                st.votes = v.optInt("votes", 0);
                if (!st.effectiveUrl().isEmpty()) recents.add(st);
            }
        } catch (Exception error) {
            CrashDiagnostics.recordException("history.load.error", error);
        }
    }

    private void saveRecents() {
        try {
            JSONArray array = new JSONArray();
            for (Station st : recents) {
                JSONObject v = new JSONObject();
                v.put("stationuuid", st.uuid);
                v.put("name", st.name);
                v.put("url", st.url);
                v.put("homepage", st.homepage);
                v.put("favicon", st.favicon);
                v.put("tags", st.tags);
                v.put("country", st.country);
                v.put("countrycode", st.countryCode);
                v.put("codec", st.codec);
                v.put("bitrate", st.bitrate);
                v.put("hls", st.hls);
                v.put("votes", st.votes);
                array.put(v);
            }
            prefs.edit().putString("or_recent_stations", array.toString()).apply();
        } catch (Exception error) {
            CrashDiagnostics.recordException("history.save.error", error);
        }
    }

    private void showRecentStations() {
        if (recents.isEmpty()) {
            new android.app.AlertDialog.Builder(this).setTitle("Historial")
                    .setMessage("Todavía no has reproducido ninguna emisora.")
                    .setPositiveButton("Aceptar", null).show();
            return;
        }
        String[] labels = new String[recents.size()];
        for (int i = 0; i < recents.size(); i++) {
            Station st = recents.get(i);
            labels[i] = st.name + "  ·  " + qualityLabel(st);
        }
        new android.app.AlertDialog.Builder(this).setTitle("Emisoras recientes")
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < recents.size()) playStation(copyStation(recents.get(which)));
                })
                .setNeutralButton("Borrar historial", (dialog, which) -> {
                    recents.clear();
                    saveRecents();
                    toast("Historial borrado");
                })
                .setNegativeButton("Cerrar", null).show();
    }

    private void updateMiniPlayer() {
        if (miniStationText == null) return;
        if (current == null) miniStationText.setText("OndaRadio · Elige una emisora");
        else {
            String track = !songTitle.isEmpty() ? songTitle : current.name;
            String artist = !songArtist.isEmpty() ? songArtist + " · " : "";
            miniStationText.setText(artist + track + "  ·  " + current.name);
        }
        if (miniPlayButton != null) miniPlayButton.setText(rbIsPlaying() ? "⏸" : "▶");
    }

    private byte[] artworkBytes() {
        if (artBitmap == null) return null;
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            artBitmap.compress(Bitmap.CompressFormat.JPEG, 82, out);
            byte[] bytes = out.toByteArray();
            return bytes.length <= 512 * 1024 ? bytes : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    // ======================= sheet / varios =======================

    private void openSheet() {
        sheetOpen = true;
        sheet.setVisibility(View.VISIBLE);
        sheet.bringToFront();
    }

    private void closeSheet() {
        sheetOpen = false;
        sheet.setVisibility(View.GONE);
    }

    private void startPillTicker() {
        if (pillTicker != null) ui.removeCallbacks(pillTicker);
        playStartAt = System.currentTimeMillis();
        pillTicker = new Runnable() {
            @Override public void run() {
                if (pillCur != null) {
                    long sec = (System.currentTimeMillis() - playStartAt) / 1000;
                    pillCur.setText(fmtTime(sec) + " · ∞");
                }
                ui.postDelayed(this, 1000);
            }
        };
        ui.post(pillTicker);
    }

    private String fmtTime(long s) {
        long sec = Math.max(0, s);
        return (sec / 60) + ":" + String.format(Locale.ROOT, "%02d", sec % 60);
    }

    private void showLinksDialog() {
        if (current == null) { toast("Abre una emisora primero"); return; }
        String url = current.effectiveUrl();
        StringBuilder sb = new StringBuilder();
        sb.append("Señal: ").append(url).append("\n\n");
        if (current.homepage != null && !current.homepage.isEmpty()) sb.append("Web: ").append(current.homepage).append("\n\n");
        if (current.favicon != null && !current.favicon.isEmpty()) sb.append("Logo: ").append(current.favicon).append("\n\n");
        sb.append("El botón ↗ abre la señal a mano cuando TÚ lo tocas (nunca automático).");
        new android.app.AlertDialog.Builder(this)
                .setTitle(current.name)
                .setMessage(sb)
                .setPositiveButton("Copiar señal", (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("señal", url));
                    toast("Señal copiada");
                })
                .setNeutralButton("↗ Abrir en reproductor externo", (d, w) -> {
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(android.net.Uri.parse(url), "audio/*");
                        startActivity(Intent.createChooser(i, "Abrir señal con…"));
                    } catch (Exception e) {
                        try {
                            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
                            startActivity(i);
                        } catch (Exception e2) {
                            toast("No hay reproductor externo para esta señal");
                        }
                    }
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_SHORT).show();
    }

    // holder solo para el titulo del documento web (compatibilidad de textos)
    static class DocumentTitleHolder {
        static String title = "";
    }

    // ======================= adaptador =======================

    static class StationAdapter extends RecyclerView.Adapter<StationAdapter.VH> {
        private List<Station> items;
        private final java.util.function.Consumer<Station> onClick;
        private final java.util.function.Consumer<String> onFav;
        private final Map<String, Station> favs;

        StationAdapter(List<Station> items,
                       java.util.function.Consumer<Station> onClick,
                       java.util.function.Consumer<String> onFav,
                       Map<String, Station> favs) {
            this.items = items != null ? items : new ArrayList<>();
            this.onClick = onClick;
            this.onFav = onFav;
            this.favs = favs;
        }

        void setStations(List<Station> list) {
            items = list != null ? list : new ArrayList<>();
            notifyDataSetChanged();
        }

        void notifyFavChanged(String uuid) {
            for (int i = 0; i < items.size(); i++) {
                if (uuid.equals(items.get(i).uuid)) { notifyItemChanged(i); return; }
            }
        }

        static class VH extends RecyclerView.ViewHolder {
            TextView name, sub;
            ImageView art;
            Button fav;
            VH(View v) {
                super(v);
                name = v.findViewById(android.R.id.text1);
                sub = v.findViewById(android.R.id.text2);
                art = null;
                fav = null;
            }
        }

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(parent.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dpOf(parent, 12), dpOf(parent, 10), dpOf(parent, 12), dpOf(parent, 10));
            row.setBackgroundColor(Color.rgb(20, 20, 32));

            ImageView art = new ImageView(parent.getContext());
            LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dpOf(parent, 52), dpOf(parent, 52));
            artLp.setMargins(0, 0, dpOf(parent, 10), 0);
            art.setLayoutParams(artLp);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            row.addView(art);

            LinearLayout texts = new LinearLayout(parent.getContext());
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView text1 = new TextView(parent.getContext());
            text1.setId(android.R.id.text1);
            text1.setTextColor(Color.WHITE);
            text1.setTextSize(16);
            text1.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            text1.setSingleLine(true);
            texts.addView(text1);

            TextView text2 = new TextView(parent.getContext());
            text2.setId(android.R.id.text2);
            text2.setTextColor(Color.rgb(170, 170, 195));
            text2.setTextSize(13);
            text2.setSingleLine(true);
            texts.addView(text2);

            row.addView(texts);

            Button fav = new Button(parent.getContext());
            fav.setBackgroundColor(Color.TRANSPARENT);
            fav.setText("🤍");
            fav.setTextSize(20);
            row.addView(fav);

            VH vh = new VH(row);
            vh.art = art;
            vh.fav = fav;
            // guardar referencias directas para pintar
            row.setTag(vh);
            return vh;
        }

        @Override
        public void onBindViewHolder(VH holder, int position) {
            Station s = items.get(position);
            holder.name.setText(s.name);
            String sub = (s.countryCode != null && !s.countryCode.isEmpty() ? s.countryCode + " " : "")
                    + (s.country != null ? s.country : "")
                    + " · " + qualityLabel(s);
            holder.sub.setText(sub.trim());
            boolean isFav = favs.containsKey(s.uuid);
            holder.fav.setText(isFav ? "❤️" : "🤍");
            Bitmap cached = null;
            if (s.favicon != null && !s.favicon.isEmpty()) {
                synchronized (artCache) { cached = artCache.get(s.favicon); }
            }
            if (holder.art != null) {
                if (cached != null) holder.art.setImageBitmap(cached);
                else holder.art.setImageBitmap(null);
            }
            holder.itemView.setOnClickListener(v -> onClick.accept(s));
            holder.fav.setOnClickListener(v -> onFav.accept(s.uuid));
            if (s.favicon != null && !s.favicon.isEmpty() && cached == null) {
                final String faviconUrl = s.favicon;
                new Thread(() -> {
                    Bitmap b = downloadBitmapStatic(faviconUrl);
                    if (b != null) {
                        synchronized (artCache) { artCache.put(faviconUrl, b); }
                        final int pos = holder.getAdapterPosition();
                        if (pos >= 0 && holder.art != null) {
                            holder.itemView.post(() -> {
                                if (holder.getAdapterPosition() == pos && holder.art != null) holder.art.setImageBitmap(b);
                            });
                        }
                    }
                }).start();
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        private int dpOf(ViewGroup parent, double v) {
            return (int) (v * parent.getContext().getResources().getDisplayMetrics().density + 0.5);
        }

        static Bitmap downloadBitmapStatic(String src) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(src).openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "OndaRadio/1.0");
                int code = connection.getResponseCode();
                if (code < 200 || code >= 300) return null;
                try (InputStream in = connection.getInputStream()) {
                    return decodeArtwork(readArtworkBytes(in));
                }
            } catch (Exception error) {
                CrashDiagnostics.recordException("artwork.listDownload.error", error);
                return null;
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
    }
}
