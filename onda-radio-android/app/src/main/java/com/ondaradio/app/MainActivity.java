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
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.HorizontalScrollView;
import android.widget.PopupMenu;
import android.Manifest;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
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
    private Station current;
    private List<Station> siblingList = null;
    private String songTitle = "";
    private String songArtist = "";
    private RoundControlView songFavBtnRef; /* Paso60 */
    private String songSource = "";
    // Paso 49: ultimo par artista/titulo ya aplicado a la UI (ver applySong).
    private String lastAppliedArtist = null;
    private String lastAppliedTitle = null;
    private boolean bestQualityPref = false;
    private boolean variantsLoading = false;

    // servicio de reproduccion
    private PlaybackService service;
    private boolean serviceBound = false;
    private IcyReader icyReader;
    private Thread songPollThread;

    // vistas lista
    private EditText searchInput;
    private RecyclerView listView;
    private StationAdapter adapter;
    private TextView countText;
    private ProgressBar loadingBar;
    private int sortMode = 1;
    private LinearLayout genreChipRow;
    private final java.util.List<TextView> genreChips = new ArrayList<>();
    private TextView sortChip;
    private int searchQualityTarget = 0; /* Paso68: 0=auto; filtra la busqueda */
    private TextView qModeChip = null; /* Paso63 */
    private TextView countryChipRef = null; /* Paso63 */
    private boolean onlyHistory = false;
    private final java.util.List<Station> historyList = new ArrayList<>();
    private final java.util.List<String> diagLines = new ArrayList<>();

    // vistas reproductor
    private FrameLayout sheet;
    private ImageView artView;
    private TextView songTitleView;
    private TextView songArtistView;
    private TextView songSrcView;
    private TextView stNameView;
    private RoundControlView playControl;
    private RoundControlView miniPlayControl;
    private RoundControlView prevControl;
    private RoundControlView nextControl;
    private VolumeSliderView volSlider;
    private LinearLayout qualityRow;
    private TextView pillCur;
    private LinearLayout miniBar;
    private ImageView miniArtView;
    private TextView miniTitleView;
    private TextView miniSubView;
    private long playStartAt = 0;
    private Runnable pillTicker;
    private boolean sheetOpen = false;
    private Bitmap artBitmap;

    private static final Map<String, Bitmap> artCache = new HashMap<>();
    /* Paso57: logos que ya fallaron se recuerdan; un solo hilo por logo; el diagnostico no se inunda. */
    private static final java.util.Set<String> artFailed = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static final java.util.Set<String> artInFlight = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private volatile String wantedArt = ""; /* Paso56: caratula pedida; descargas viejas no pintan */
    private static final Map<String, String> resolvedCache = new HashMap<>();

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            serviceBound = true;
            try {
                if (binder instanceof PlaybackService.LocalBinder) {
                    service = ((PlaybackService.LocalBinder) binder).getService();
                    service.setCallback(serviceCallback);
                    diag("Servicio enlazado");
                }
            } catch (Exception ignored) {}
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
                setPlayIcons(playing);
                diag("Estado: " + (playing ? "reproduciendo" : "pausado"));
                updateMiniPlayIcon();
                if (playing) playStartAt = System.currentTimeMillis();
            });
        }

        @Override
        public void onError(String message) {
            ui.post(() -> {
                diag("Error: " + message);
                CrashDiagnostics.record("player.error.ui", CrashDiagnostics.sanitize(message));
                if (songArtistView != null) songArtistView.setText(message);
                toast(message);
            });
        }

        @Override
        public void onSongChanged(String title) {
            ui.post(() -> applySongTitle(title));
        }

        @Override public void onNavStation(int dir) { /* Paso74: desde la notificacion */
            ui.post(() -> playPrevNext(dir));
        }
    };

    /* Paso60: salto desde Historial/GUardadas (mismo contrato que web-release) */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleHistoryPlaybackIntent(intent);
    }

    private void handleHistoryPlaybackIntent(Intent intent) {
        if (intent == null || !"com.ondaradio.app.PLAY_HISTORY".equals(intent.getAction())) return;
        Station station = new Station();
        station.name = intent.getStringExtra("history_name");
        station.url = intent.getStringExtra("history_url");
        station.uuid = intent.getStringExtra("history_uuid");
        station.tags = intent.getStringExtra("history_tags");
        station.homepage = intent.getStringExtra("history_homepage");
        station.favicon = intent.getStringExtra("history_favicon");
        station.country = intent.getStringExtra("history_country");
        station.countryCode = intent.getStringExtra("history_country_code");
        station.codec = intent.getStringExtra("history_codec");
        station.bitrate = intent.getIntExtra("history_bitrate", 0);
        station.hls = intent.getIntExtra("history_hls", 0);
        if (station.url != null && !station.url.isEmpty()) {
            ui.post(() -> playStation(station));
        }
        intent.setAction(null);
    }

    // ======================= lifecycle =======================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("ondaradio", MODE_PRIVATE);
        repo = new RadioBrowserRepository(prefs);
        repo.refreshMirrors();
        bestQualityPref = prefs.getBoolean("or_bestq", false);
        searchQualityTarget = prefs.getInt("or_qtarget", 0); /* Paso68 */
        loadFavs();

        buildUi();
        CrashDiagnostics.record("activity.onCreate", "main activity created");
        loadHistory();
        loadStations();

        if (android.os.Build.VERSION.SDK_INT >= 33) {
            try { requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001); } catch (Exception ignored) {}
        }
        // Solo enlazar: el servicio pasa a primer plano al reproducir de verdad
        // (sendPlay), no al abrir la app vacio.
        bindService(new Intent(this, PlaybackService.class), serviceConnection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onDestroy() {
        stopIcy();
        if (songPollThread != null) songPollThread.interrupt();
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
        root.setBackground(gradientBg(Color.rgb(17, 13, 32), Color.rgb(11, 10, 20)));
        FrameLayout.LayoutParams rootLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.setLayoutParams(rootLp);

        // cabecera + buscador integrado (sin controles nativos)
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(16), dp(16), dp(2));
        TextView appTitle = new TextView(this);
        appTitle.setText("OndaRadio");
        appTitle.setTextColor(Color.WHITE);
        appTitle.setTextSize(26);
        appTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout titleRow = new LinearLayout(this); /* Paso70 */
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        appTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(appTitle);
        TextView gearBtn = makeChip("\u2699", false); /* Paso70 icono de ajustes */
        gearBtn.setTextSize(20);
        gearBtn.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class))); /* Paso70 */
        titleRow.addView(gearBtn);
        header.addView(titleRow);
        TextView appSub = new TextView(this);
        appSub.setText("Radio musical · por país, género y calidad");
        appSub.setTextColor(Color.rgb(170,165,200));
        appSub.setTextSize(12);
        header.addView(appSub);
        root.addView(header);

        FrameLayout searchPill = new FrameLayout(this);
        searchPill.setBackground(roundRect(Color.rgb(34,31,52), 999));
        searchPill.setPadding(dp(14), 0, dp(14), 0);
        TextView searchIcon = new TextView(this);
        searchIcon.setText("🔍");
        searchIcon.setTextSize(16);
        FrameLayout.LayoutParams siconLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        siconLp.gravity = Gravity.CENTER_VERTICAL | Gravity.LEFT;
        searchIcon.setLayoutParams(siconLp);
        searchPill.addView(searchIcon);

        searchInput = new EditText(this);
        searchInput.setHint("Buscar emisora…");
        searchInput.setTextColor(Color.WHITE);
        searchInput.setHintTextColor(Color.rgb(150, 150, 170));
        searchInput.setBackgroundColor(Color.TRANSPARENT);
        searchInput.setPadding(dp(34), dp(12), dp(8), dp(12));
        searchInput.setSingleLine(true);
        FrameLayout.LayoutParams siLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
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
        searchPill.addView(searchInput);
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.setMargins(dp(12), dp(10), dp(12), dp(6));
        searchPill.setLayoutParams(pillLp);
        root.addView(searchPill);

        // chips de genero (chips personalizados) + historial
        HorizontalScrollView genreScroll = new HorizontalScrollView(this);
        genreScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams gscLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gscLp.setMargins(0, dp(2), 0, dp(2));
        genreScroll.setLayoutParams(gscLp);
        genreChipRow = new LinearLayout(this);
        genreChipRow.setOrientation(LinearLayout.HORIZONTAL);
        genreChipRow.setPadding(dp(12), dp(4), dp(12), dp(4));
        genreChips.clear();
        for (int gi = 0; gi < GENRES.length; gi++) {
            final int pos = gi;
            TextView chip = makeChip(GENRES[gi], pos == 0 && !onlyHistory);
            chip.setOnClickListener(v -> {
                genreTag = GENRE_TAGS[pos];
                onlyFavs = "fav".equals(genreTag);
                onlyHistory = false;
                refreshGenreChips();
                loadStations();
            });
            genreChips.add(chip);
            genreChipRow.addView(chip);
        }
        TextView histChip = makeChip("🕘 Historial", false);
        histChip.setOnClickListener(v -> {
            onlyHistory = true;
            onlyFavs = false;
            refreshGenreChips();
            loadStations();
        });
        genreChips.add(histChip);
        genreChipRow.addView(histChip);
        genreScroll.addView(genreChipRow);
        root.addView(genreScroll);

        // orden: pastilla que abre selector (pastilla con selector)
        final String[] sortLabels = {"❤️ Más votadas", "🔥 Más escuchadas", "Calidad mayor", "Nombre A–Z"};
        sortChip = makeChip(sortLabels[sortMode], false);
        sortChip.setText("↕ " + sortLabels[sortMode]);
        sortChip.setOnClickListener(v -> {
            new android.app.AlertDialog.Builder(this)
                .setTitle("Ordenar emisoras")
                .setItems(new String[]{"❤️ Más votadas", "🔥 Más escuchadas", "Calidad mayor", "Nombre A–Z"}, (d, w) -> {
                    sortMode = w;
                    if (sortChip != null) sortChip.setText("↕ " + sortLabels[sortMode]);
                    sortStations();
                    if (adapter != null) adapter.notifyDataSetChanged();
                })
                .show();
        });
        LinearLayout sortRow = new LinearLayout(this);
        sortRow.setOrientation(LinearLayout.HORIZONTAL);
        sortRow.setPadding(dp(12), dp(2), dp(12), dp(2));
        sortRow.addView(sortChip);
        countryChipRef = makeChip(countryChipLabel(), false); /* Paso63 */
        countryChipRef.setOnClickListener(v -> showCountryDialog()); /* Paso63 */
        sortRow.addView(countryChipRef);
        qModeChip = makeChip("Calidad: Auto (128)", false); /* Paso70 selector en pantalla principal */
        qModeChip.setOnClickListener(v -> showQualityDialog()); /* Paso70 */
        sortRow.addView(qModeChip);
        // acceso visible a diagnostico/compartir log (siempre, tambien en Release)
        TextView diagChip = makeChip("🩺 Diagnóstico", false);
        diagChip.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        sortRow.addView(diagChip);
        root.addView(sortRow);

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
        adapter.owner = this;
        adapter.onRemoveHistory = st -> removeFromHistory(st.uuid);
        adapter.onShowLinks = st -> { current = st; showLinksDialog(); };
        listView.setAdapter(adapter);
        root.addView(listView);

        miniBar = buildMiniBar();
        root.addView(miniBar);

        /* Paso74: barra inferior Poweramp (Biblioteca/Ecualizador/Buscar/Ajustes) */
        LinearLayout bottomBar = buildBottomBar();
        root.addView(bottomBar);

        TextView footer = new TextView(this);
        footer.setVisibility(View.GONE); /* Paso74: reemplazado por barra inferior */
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

    /* Paso71: botones redondos translucidos sobre la caratula (estilo Poweramp) */
    private TextView roundIconBtn(String glyph) {
        TextView t = new TextView(this);
        t.setText(glyph);
        t.setTextColor(Color.WHITE);
        t.setTextSize(22);
        t.setGravity(Gravity.CENTER);
        t.setBackground(roundRect(Color.argb(110, 0, 0, 0), 999));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    private void payRoundBtn(View v) { /* Paso71: marca el boton (sin efecto extra) */ }

    private FrameLayout buildSheet() {
        FrameLayout s = new FrameLayout(this);
        s.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        s.setBackground(gradientBg(Color.rgb(74, 62, 48), Color.rgb(16, 14, 10))); /* Paso71 estilo Poweramp */
        s.setVisibility(View.GONE);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(10), dp(14), dp(18));
        scroll.addView(col);
        s.addView(scroll);

        // caratula cuadrada con botones dentro (como en la web)
        FrameLayout artWrap = new FrameLayout(this); /* Paso71: caratula grande como Poweramp */
        int artW = getResources().getDisplayMetrics().widthPixels - dp(28);
        int artSize = artW;
        FrameLayout.LayoutParams awLp = new FrameLayout.LayoutParams(artSize, artSize);
        awLp.gravity = Gravity.CENTER_HORIZONTAL;
        artWrap.setLayoutParams(awLp);
        artWrap.setClipToOutline(true);
        artWrap.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(18));
            }
        });

        artView = new ImageView(this);
        artView.setScaleType(ImageView.ScaleType.CENTER_CROP); /* Paso71: llena la caratula (Poweramp) */
        artView.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        artView.setBackgroundColor(Color.rgb(40, 36, 28));
        artWrap.addView(artView);

        /* Paso71: botones sobre la caratula como Poweramp (abajo izq. pulgar, abajo der. menu) */
        TextView likeBtn = roundIconBtn("\u2764"); /* Paso71 corazon = guardar cancion */
        FrameLayout.LayoutParams lbLp = new FrameLayout.LayoutParams(dp(52), dp(52));
        lbLp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        lbLp.setMargins(dp(10), 0, dp(6), dp(10));
        likeBtn.setLayoutParams(lbLp);
        likeBtn.setOnClickListener(v -> toggleSongFavorite());
        artWrap.addView(likeBtn);

        payRoundBtn(likeBtn); /* Paso71 fondo redondo translucido */

        TextView closeBtnT = roundIconBtn("\u25bc"); /* Paso71 cerrar (minimizar) */
        FrameLayout.LayoutParams cbLp = new FrameLayout.LayoutParams(dp(52), dp(52));
        cbLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        cbLp.setMargins(0, 0, dp(6), dp(10));
        closeBtnT.setLayoutParams(cbLp);
        closeBtnT.setOnClickListener(v -> closeSheet());
        artWrap.addView(closeBtnT);
        payRoundBtn(closeBtnT);

        TextView moreBtnT = roundIconBtn("\u22ee"); /* Paso71 menu (misma funcion que Mas) */
        FrameLayout.LayoutParams mbLp = new FrameLayout.LayoutParams(dp(52), dp(52));
        mbLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        mbLp.setMargins(0, 0, dp(68), dp(10));
        moreBtnT.setLayoutParams(mbLp);
        moreBtnT.setOnClickListener(v -> showSheetOverflow(v));
        artWrap.addView(moreBtnT);
        payRoundBtn(moreBtnT);

        songFavBtnRef = null; /* Paso71: el corazon paso a likeBtn; se deja la referencia limpia */

        col.addView(artWrap);

        /* Paso71: titulo y artista como bloques redondeados translucidos (Poweramp) */
        songTitleView = bigText("En vivo", 24, true);
        songTitleView.setBackground(roundRect(Color.argb(90, 0, 0, 0), 999));
        songTitleView.setPadding(dp(18), dp(8), dp(18), dp(8));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.setMargins(0, dp(18), 0, dp(6));
        songTitleView.setLayoutParams(stLp);
        col.addView(songTitleView);
        songArtistView = bigText("Buscando qué suena ahora…", 16, false);
        songArtistView.setTextColor(Color.rgb(230, 228, 220));
        songArtistView.setBackground(roundRect(Color.argb(70, 0, 0, 0), 999));
        songArtistView.setPadding(dp(18), dp(7), dp(18), dp(7));
        songArtistView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(songArtistView);
        songSrcView = bigText("", 12, false);
        songSrcView.setTextColor(Color.rgb(200, 195, 180));
        col.addView(songSrcView);

        stNameView = bigText("—", 15, false);
        stNameView.setTextColor(Color.rgb(220, 215, 200));
        col.addView(stNameView);

        // transporte
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.setMargins(0, dp(14), 0, dp(6));
        controls.setLayoutParams(cLp);

        prevControl = new RoundControlView(this, RoundControlView.ICON_PREV); /* Paso71 */
        prevControl.setLayoutParams(new LinearLayout.LayoutParams(dp(76), dp(76)));
        ((LinearLayout.LayoutParams) prevControl.getLayoutParams()).setMargins(dp(2), 0, dp(2), 0);
        playControl = new RoundControlView(this, RoundControlView.ICON_PLAY);
        playControl.setPrimary(true);
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(dp(112), dp(112)); /* Paso71 */
        pcLp.setMargins(dp(4), 0, dp(4), 0);
        playControl.setLayoutParams(pcLp);
        nextControl = new RoundControlView(this, RoundControlView.ICON_NEXT);
        nextControl.setLayoutParams(new LinearLayout.LayoutParams(dp(76), dp(76)));
        ((LinearLayout.LayoutParams) nextControl.getLayoutParams()).setMargins(dp(2), 0, dp(2), 0);
        prevControl.setOnClickListener(v -> playPrevNext(-1));
        nextControl.setOnClickListener(v -> playPrevNext(1));
        playControl.setOnClickListener(v -> togglePlay());
        controls.addView(prevControl);
        controls.addView(playControl);
        controls.addView(nextControl);
        col.addView(controls);

        // pastillas 0:00 · ∞
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setGravity(Gravity.CENTER);
        pillCur = new TextView(this);
        pillCur.setText("0:00"); /* Paso71 */
        pillCur.setTextColor(Color.rgb(220, 220, 240));
        pillCur.setBackground(roundRect(Color.argb(120, 0, 0, 0), 999));
        pillCur.setPadding(dp(12), dp(4), dp(12), dp(4));
        pills.addView(pillCur);
        col.addView(pills);

        // volumen (control personalizado)
        LinearLayout volRow = new LinearLayout(this);
        volRow.setOrientation(LinearLayout.HORIZONTAL);
        volRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams volRowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        volRowLp.setMargins(0, dp(10), 0, 0);
        volRow.setLayoutParams(volRowLp);
        TextView volIconL = new TextView(this);
        volIconL.setText("🔈");
        volIconL.setTextSize(16);
        volSlider = new VolumeSliderView(this);
        volSlider.setLayoutParams(new LinearLayout.LayoutParams(0, dp(36), 1f));
        TextView volIconR = new TextView(this);
        volIconR.setText("🔊");
        volIconR.setTextSize(16);
        volRow.addView(volIconL);
        volRow.addView(volSlider);
        volRow.addView(volIconR);
        col.addView(volRow);

        // fila de calidades: solo numeros bajo el volumen (orden web Paso24)
        TextView qLabel = new TextView(this);
        qLabel.setText("Calidad de la señal");
        qLabel.setTextColor(Color.rgb(160, 160, 180));
        qLabel.setTextSize(12);
        qLabel.setPadding(0, dp(10), 0, dp(4));
        col.addView(qLabel);
        /* Paso70: el selector de modo de calidad salio del reproductor (rojo);
           queda en la pantalla principal. Abajo van TODAS las calidades de la emisora. */
        HorizontalScrollView qScroll = new HorizontalScrollView(this); /* Paso70 */
        qScroll.setHorizontalScrollBarEnabled(false);
        qualityRow = new LinearLayout(this);
        qualityRow.setOrientation(LinearLayout.HORIZONTAL);
        qualityRow.setGravity(Gravity.CENTER);
        qScroll.addView(qualityRow);
        col.addView(qScroll);

        // acciones secundarias como pastillas (sin Button) + menu de tres puntos
        LinearLayout actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arLp.setMargins(0, dp(12), 0, dp(4));
        actionsRow.setLayoutParams(arLp);

        TextView eqPill = makeChip("🎚 Ecualizador", false); /* Paso70: los dos EQ en uno solo */
        eqPill.setOnClickListener(v -> showEqDialog()); /* Paso70 */
        actionsRow.addView(eqPill);

        TextView linksPill = makeChip("🔗 Enlaces", false);
        linksPill.setOnClickListener(v -> showLinksDialog());
        actionsRow.addView(linksPill);

        TextView favPill = makeChip("🤍 Favorito", false);
        favPill.setTag("favPill");
        favPill.setOnClickListener(v -> {
            if (current != null) {
                toggleFav(current);
                v.setBackground(roundRect(favs.containsKey(current.uuid) ? Color.rgb(124, 58, 237) : Color.rgb(52, 52, 70), 999));
                ((TextView) v).setText(favs.containsKey(current.uuid) ? "❤️ Favorito" : "🤍 Favorito");
            }
        });
        actionsRow.addView(favPill);

        TextView morePill = makeChip("⋮ Más", false);
        morePill.setOnClickListener(v -> showSheetOverflow(v));
        actionsRow.addView(morePill);
        col.addView(actionsRow);

        TextView setPill = makeChip("⚙ Ajustes", false); /* Paso74 estilo Poweramp */
        setPill.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        actionsRow.addView(setPill);

        TextView diagPill = makeChip("🩺 Diagnóstico · Compartir log", false);
        diagPill.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        LinearLayout diagRow = new LinearLayout(this);
        diagRow.setOrientation(LinearLayout.HORIZONTAL);
        diagRow.setGravity(Gravity.CENTER);
        diagRow.addView(diagPill);
        col.addView(diagRow);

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

    // ======================= controles personalizados =======================

    private void setPlayIcons(boolean playing) {
        int iconPlay = playing ? RoundControlView.ICON_PAUSE : RoundControlView.ICON_PLAY;
        if (playControl != null) { playControl.setIcon(playing); playControl.invalidate(); }
        if (miniPlayControl != null) { miniPlayControl.setIcon(playing); miniPlayControl.invalidate(); }
    }

    private void updateMiniPlayIcon() {
        boolean playing = false;
        try { playing = service != null && service.isPlaying(); } catch (Exception ignored) {}
        setPlayIcons(playing);
    }

    private void diag(String line) {
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("HH:mm:ss", Locale.ROOT);
            diagLines.add(f.format(new java.util.Date()) + "  " + line);
            while (diagLines.size() > 200) diagLines.remove(0);
        } catch (Exception ignored) {}
    }

    private GradientDrawable gradientBg(int top, int bottom) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        g.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return g;
    }

    private TextView makeChip(String txt, boolean selected) {
        TextView t = new TextView(this);
        t.setText(txt);
        t.setTextColor(selected ? Color.WHITE : Color.rgb(200, 195, 225));
        t.setTextSize(13);
        t.setSingleLine(true);
        t.setPadding(dp(12), dp(7), dp(12), dp(7));
        t.setBackground(roundRect(selected ? Color.rgb(124, 58, 237) : Color.rgb(38, 35, 58), 999));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private void refreshGenreChips() {
        for (int i = 0; i < genreChips.size(); i++) {
            TextView c = genreChips.get(i);
            boolean sel;
            if (i < GENRES.length) sel = !onlyHistory && GENRE_TAGS[i].equals(genreTag);
            else sel = onlyHistory;
            c.setBackground(roundRect(sel ? Color.rgb(124, 58, 237) : Color.rgb(38, 35, 58), 999));
            c.setTextColor(sel ? Color.WHITE : Color.rgb(200, 195, 225));
        }
    }

    /* Paso74: barra inferior estilo Poweramp */
    private LinearLayout buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(roundRect(Color.rgb(24, 24, 28), 18));
        bar.setPadding(dp(8), dp(8), dp(8), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(12), dp(2), dp(12), dp(12));
        bar.setLayoutParams(lp);
        bar.addView(bottomTab("\uD83D\uDCC1", "Radio", v -> { /* Paso75: sin Biblioteca; abre el escaner de radio (pantalla principal) */
            if (searchInput != null) {
                searchInput.requestFocus();
                ui.post(() -> showKeyboard(searchInput));
                try { listView.scrollToPosition(0); } catch (Exception ignored) {}
            }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(bottomTab("\uD83C\uDF9A", "Ecualizador", v -> showEqDialog()), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(bottomTab("\uD83D\uDD0D", "Buscar", v -> {
            if (searchInput != null) { searchInput.requestFocus(); ui.post(() -> showKeyboard(searchInput)); }
        }), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(bottomTab("\u2699", "Ajustes", v -> startActivity(new Intent(this, SettingsActivity.class))), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }

    private LinearLayout bottomTab(String icon, String label, View.OnClickListener l) { /* Paso74 */
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView ic = new TextView(this);
        ic.setText(icon); ic.setTextSize(22); ic.setGravity(Gravity.CENTER);
        col.addView(ic);
        TextView lb = new TextView(this);
        lb.setText(label); lb.setTextSize(11); lb.setTextColor(Color.rgb(200, 200, 220)); lb.setGravity(Gravity.CENTER);
        col.addView(lb);
        col.setClickable(true);
        col.setOnClickListener(l);
        return col;
    }

    private void showKeyboard(View v) { /* Paso74 */
        try {
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null && v != null) imm.showSoftInput(v, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        } catch (Exception ignored) {}
    }

    private LinearLayout buildMiniBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.setBackground(roundRect(Color.rgb(30, 27, 48), 12)); /* Paso74: corners_miniplayer_aa 12 */
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(12), dp(6), dp(12), dp(6));
        bar.setLayoutParams(lp);

        miniArtView = new ImageView(this);
        miniArtView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniArtView.setBackgroundColor(Color.rgb(45, 42, 62));
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(48), dp(48)); /* Paso74 */
        artLp.setMargins(0, 0, dp(10), 0);
        miniArtView.setLayoutParams(artLp);
        bar.addView(miniArtView);

        LinearLayout txts = new LinearLayout(this);
        txts.setOrientation(LinearLayout.VERTICAL);
        txts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        miniTitleView = new TextView(this);
        miniTitleView.setTextColor(Color.WHITE);
        miniTitleView.setTextSize(15);
        miniTitleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        miniTitleView.setSingleLine(true);
        miniTitleView.setText("Sin reproducción");
        txts.addView(miniTitleView);
        miniSubView = new TextView(this);
        miniSubView.setTextColor(Color.rgb(170, 165, 200));
        miniSubView.setTextSize(12);
        miniSubView.setSingleLine(true);
        miniSubView.setText("Toca una emisora para empezar");
        txts.addView(miniSubView);
        bar.addView(txts);

        miniPlayControl = new RoundControlView(this, RoundControlView.ICON_PLAY);
        miniPlayControl.setPrimary(true);
        miniPlayControl.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        miniPlayControl.setOnClickListener(v -> togglePlay());
        bar.addView(miniPlayControl);

        bar.setOnClickListener(v -> { if (current != null) openSheet(); });
        bar.setVisibility(View.GONE);
        return bar;
    }

    private void updateMiniBar() {
        if (miniBar == null) return;
        if (current == null) { miniBar.setVisibility(View.GONE); return; }
        miniBar.setVisibility(View.VISIBLE);
        if (miniTitleView != null) miniTitleView.setText(current.name);
        if (miniSubView != null) {
            String sub = !songTitle.isEmpty() ? songTitle : "";
            if (!songArtist.isEmpty()) sub = songArtist + (sub.isEmpty() ? "" : " — " + sub);
            miniSubView.setText(sub.isEmpty() ? "En vivo" : sub);
        }
        if (miniArtView != null) {
            miniArtView.setImageBitmap(artBitmap);
            if (artBitmap == null) miniArtView.setBackgroundColor(Color.rgb(45, 42, 62));
        }
        updateMiniPlayIcon();
    }

    private void showSheetOverflow(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("🔗 Enlaces de esta radio");
        menu.getMenu().add("⧉ Copiar señal");
        menu.getMenu().add("🩺 Diagnóstico · Compartir log");
        menu.setOnMenuItemClickListener(item -> {
            String t = item.getTitle().toString();
            if (t.contains("Enlaces")) showLinksDialog();
            else if (t.contains("Copiar")) {
                if (current != null) {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("señal", current.effectiveUrl()));
                    toast("Señal copiada");
                }
            } else if (t.contains("Diagnóstico")) startActivity(new Intent(this, SettingsActivity.class));
            return true;
        });
        menu.show();
    }

    // Historial (PR #8): ultimas 50 emisoras, sin duplicados, persistente.
    private void loadHistory() {
        try {
            String s = prefs.getString("or_history", null);
            historyList.clear();
            if (s == null) return;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Station st = new Station();
                st.uuid = o.optString("stationuuid", "");
                st.name = o.optString("name", "Radio");
                st.url = o.optString("url_resolved", o.optString("url", ""));
                st.homepage = o.optString("homepage", "");
                st.favicon = o.optString("favicon", "");
                st.tags = o.optString("tags", "");
                st.country = o.optString("country", "");
                st.countryCode = o.optString("countrycode", "");
                st.codec = o.optString("codec", "");
                st.bitrate = o.optInt("bitrate", 0);
                st.hls = o.optInt("hls", 0);
                st.votes = o.optInt("votes", 0);
                if (!st.url.isEmpty()) historyList.add(st);
            }
        } catch (Exception ignored) {}
    }

    private void saveHistory() {
        try {
            JSONArray arr = new JSONArray();
            for (Station s : historyList) {
                JSONObject v = new JSONObject();
                v.put("stationuuid", s.uuid);
                v.put("name", s.name);
                v.put("url_resolved", s.url); v.put("url", s.url);
                v.put("homepage", s.homepage); v.put("favicon", s.favicon);
                v.put("tags", s.tags); v.put("country", s.country);
                v.put("countrycode", s.countryCode); v.put("codec", s.codec);
                v.put("bitrate", s.bitrate); v.put("hls", s.hls); v.put("votes", s.votes);
                arr.put(v);
            }
            prefs.edit().putString("or_history", arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void recordHistory(Station st) {
        if (st == null || st.uuid == null || st.uuid.isEmpty()) return;
        historyList.removeIf(x -> st.uuid.equals(x.uuid));
        historyList.add(0, copyStation(st));
        while (historyList.size() > 50) historyList.remove(historyList.size() - 1);
        saveHistory();
    }

    private void removeFromHistory(String uuid) {
        historyList.removeIf(x -> uuid.equals(x.uuid));
        saveHistory();
        if (onlyHistory) loadStations();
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

    /* Paso63: selector de pais (solo los 26 guardados) + selector de calidad */
    private String countryChipLabel() {
        return countryName == null || countryName.isEmpty() ? "Pais: Todos" : countryName;
    }

    private void showCountryDialog() {
        final String[] names = {"Todos los paises", "The United States Of America", "Germany", "France", "Brazil", "The Russian Federation", "The United Kingdom Of Great Britain And Northern Ireland", "Mexico", "Spain", "Canada", "Colombia", "Argentina", "Chile", "Belgium", "Peru", "Bolivarian Republic Of Venezuela", "Uruguay", "The Dominican Republic", "Bolivia", "Paraguay", "Honduras", "El Salvador", "Guatemala", "Panama", "Nicaragua", "Costa Rica", "Puerto Rico"};
        int checked = 0;
        if (countryName != null) { for (int i = 0; i < names.length; i++) if (names[i].equals(countryName)) { checked = i; break; } }
        new android.app.AlertDialog.Builder(this)
            .setTitle("Pais (solo tus 26)")
            .setSingleChoiceItems(names, checked, (d, w) -> {
                countryName = (w == 0) ? "" : names[w];
                if (countryChipRef != null) countryChipRef.setText(countryChipLabel());
                d.dismiss();
                loadStations();
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    /* Paso70: un solo boton Ecualizador que elige el tipo */
    private void showEqDialog() {
        new android.app.AlertDialog.Builder(this)
            .setTitle("Ecualizador")
            .setItems(new String[]{"Param\u00e9trico", "Gr\u00e1fico (10 bandas)"}, (d, w) -> {
                if (w == 0) startActivity(new Intent(this, ParametricEqActivity.class));
                else startActivity(new Intent(this, EqualizerActivity.class));
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void showQualityDialog() {
        final String[] opts = {"Auto - empezar en 128k", "128 kbps", "96 kbps", "64 kbps", "48 kbps", "32 kbps", "192 kbps o mas"};
        bestQualityPref = false; prefs.edit().putBoolean("or_bestq", false).apply(); /* Paso65: sin "Siempre mejor" */
        int cur = 0;
        new android.app.AlertDialog.Builder(this)
            .setTitle("Calidad de senal")
            .setSingleChoiceItems(opts, cur, (d, w) -> {
                { /* Paso65 */
                    bestQualityPref = false;
                    prefs.edit().putBoolean("or_bestq", false).apply();
                    int target = (w == 1) ? 128 : (w == 2) ? 96 : (w == 3) ? 64 : (w == 4) ? 48 : (w == 5) ? 32 : (w == 6) ? 192 : 128;
                    if (qModeChip != null) qModeChip.setText("Calidad: " + (w == 0 ? "Auto (128)" : target + " kbps"));
                    searchQualityTarget = (w == 0 ? 0 : target); /* Paso68 */
                    prefs.edit().putInt("or_qtarget", searchQualityTarget).apply(); /* Paso68 */
                    loadStations(); /* Paso68: la pantalla principal refleja el filtro al momento */
                    if (w > 0 && siblingList != null && !siblingList.isEmpty()) {
                        Station want = null;
                        if (w == 4 || w == 5) { /* Paso64/65: "o menos" = la mas alta que no pase el tope */
                            int bestB = -1;
                            for (Station s : siblingList) { int b = effBitrate(s); if (b > 0 && b <= target && b > bestB) { bestB = b; want = s; } }
                            if (want == null) { int minB = Integer.MAX_VALUE; for (Station s : siblingList) { int b = effBitrate(s); if (b > 0 && b < minB) { minB = b; want = s; } } }
                        } else {
                            for (Station s : siblingList) { if (effBitrate(s) >= target) { want = s; break; } }
                        }
                        if (want == null) want = siblingList.get(siblingList.size() - 1);
                        if (want != null && current != null && !streamKey(want.effectiveUrl()).equals(streamKey(current.effectiveUrl()))) switchQuality(want);
                    }
                    if (w == 0) pickStartQuality();
                }
                d.dismiss();
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void loadStations() {
        if (loadingBar != null) loadingBar.setVisibility(View.VISIBLE);
        if (countText != null) countText.setText("Escaneando emisoras…");
        if (onlyHistory) {
            stations = new ArrayList<>(historyList);
            adapter.setStations(stations);
            finishLoad();
            return;
        }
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
                if (searchQualityTarget > 0) { /* Paso68: filtro de busqueda por calidad (margen 10) */
                    ArrayList<Station> kept = new ArrayList<>();
                    for (Station s : stations) { int b = effBitrate(s); if (b > 0 && b >= searchQualityTarget - 10 && b <= searchQualityTarget + 10) kept.add(s); }
                    stations = kept;
                }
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
        int mode = sortMode;
        Comparator<Station> cmp;
        switch (mode) {
            case 0: cmp = (a, b) -> Integer.compare(b.votes, a.votes); break;
            case 2: cmp = (a, b) -> Integer.compare(effBitrate(b), effBitrate(a)); break;
            case 3: cmp = (a, b) -> a.name.compareToIgnoreCase(b.name); break;
            default: cmp = (a, b) -> Integer.compare(b.bitrate, a.bitrate);
        }
        Collections.sort(stations, cmp);
    }

    /* Paso60: canciones guardadas (mismo formato or_song_favs de web-release) */
    private String songFavoriteKey(String artist, String title) {
        return ((artist == null ? "" : artist.trim()) + "|" + (title == null ? "" : title.trim()))
                .toLowerCase(java.util.Locale.ROOT);
    }

    private boolean isCurrentSongFavorite() {
        if (songTitle == null || songTitle.trim().isEmpty()) return false;
        String key = songFavoriteKey(songArtist, songTitle);
        try {
            JSONArray saved = new JSONArray(prefs.getString("or_song_favs", "[]"));
            for (int i=0;i<saved.length();i++) {
                JSONObject item = saved.optJSONObject(i);
                if (item != null && key.equals(item.optString("key",""))) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void refreshSongFavoriteButton() {
        if (songFavBtnRef == null) return;
        boolean hasSong = songTitle != null && !songTitle.trim().isEmpty();
        songFavBtnRef.setAlpha(hasSong ? 1f : 0.45f);
        /* icono fijo: corazon de contorno; el estado guardado se refleja en alpha/toast */
    }

    private void toggleSongFavorite() {
        if (songTitle == null || songTitle.trim().isEmpty()) {
            toast("Todavía no hay información de la canción.");
            return;
        }
        String key = songFavoriteKey(songArtist, songTitle);
        try {
            JSONArray old = new JSONArray(prefs.getString("or_song_favs", "[]"));
            JSONArray next = new JSONArray();
            boolean removed = false;
            for (int i=0;i<old.length();i++) {
                JSONObject item = old.optJSONObject(i);
                if (item == null) continue;
                if (key.equals(item.optString("key",""))) { removed = true; continue; }
                next.put(item);
            }
            if (!removed) {
                JSONObject item = new JSONObject();
                item.put("key",key);
                item.put("title",songTitle);
                item.put("artist",songArtist);
                item.put("station",current != null ? current.name : "");
                item.put("stationUrl",current != null ? current.effectiveUrl() : "");
                item.put("stationUuid",current != null ? current.uuid : "");
                item.put("stationTags",current != null ? current.tags : "");
                item.put("stationHomepage",current != null ? current.homepage : "");
                item.put("stationFavicon",current != null ? current.favicon : "");
                item.put("stationCountry",current != null ? current.country : "");
                item.put("stationCountryCode",current != null ? current.countryCode : "");
                item.put("stationCodec",current != null ? current.codec : "");
                item.put("stationBitrate",current != null ? current.bitrate : 0);
                item.put("stationHls",current != null ? current.hls : 0);
                item.put("source",songSource);
                item.put("savedAt",System.currentTimeMillis());
                JSONArray bounded = new JSONArray();
                bounded.put(item);
                for (int i=0;i<next.length() && bounded.length()<200;i++) bounded.put(next.get(i));
                next = bounded;
            }
            prefs.edit().putString("or_song_favs",next.toString()).apply();
            refreshSongFavoriteButton();
            toast(removed ? "Canción quitada de guardadas." : "Canción guardada.");
        } catch (Exception e) {
            toast("No se pudo guardar esta canción.");
        }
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
        st = applyPreferredStream(st);
        current = st;
        songTitle = "";
        songArtist = "";
        songSource = "";
        lastAppliedArtist = null; // Paso 49
        lastAppliedTitle = null;
        songTitleView.setText("En vivo");
        songArtistView.setText("Buscando qué suena ahora…");
        refreshSongFavoriteButton(); /* Paso60 */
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
        CrashDiagnostics.record("station.selected", "name=" + CrashDiagnostics.sanitize(st.name) + " bitrate=" + st.bitrate);
        recordHistory(st);
        if (adapter != null) { adapter.currentStation = st; adapter.notifyDataSetChanged(); }
        diag("Reproducir: " + st.name);
        updateMiniBar();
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
        setPlayIcons(true);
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
            setPlayIcons(false);
        } else {
            // si la sesion esta parada/caliente, re-disparar la estacion actual
            if (service.currentStation() == null && current != null) {
                playInternal(current, current.effectiveUrl());
            } else {
                service.play();
            }
            setPlayIcons(true);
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

    /* Paso70: todas las calidades disponibles = una entrada por bitrate+codec
       (las variantes espejo con el mismo bitrate no se repiten). */
    private List<Station> dedupQualities(List<Station> sibs) {
        java.util.LinkedHashMap<String, Station> map = new java.util.LinkedHashMap<>();
        for (Station s : sibs) {
            if (s == null) continue;
            String k = effBitrate(s) + "|" + qualityNum(s);
            if (!map.containsKey(k)) map.put(k, s);
        }
        return new ArrayList<>(map.values());
    }

    private void renderQuality() {
        if (qualityRow == null) return;
        qualityRow.removeAllViews();
        List<Station> sibs = siblingList != null ? siblingList : (current != null ? singleton(current) : new ArrayList<>());
        List<Station> uniq = dedupQualities(sibs); /* Paso70: una por calidad real */
        String curKey = current != null ? streamKey(current.effectiveUrl()) : "";
        if (uniq.size() <= 1) {
            Station s = !uniq.isEmpty() ? uniq.get(0) : current;
            TextView b = qBtn(qualityNum(s), true);
            qualityRow.addView(b);
            TextView reload = qBtn("↻", false);
            reload.setOnClickListener(v -> {
                if (current != null) { variantsLoading = true; siblingList = null; loadVariants(current); }
            });
            qualityRow.addView(reload);
            return;
        }
        for (Station s : uniq) {
            boolean on = streamKey(s.effectiveUrl()).equals(curKey);
            TextView b = qBtn(qualityNum(s), on);
            b.setOnClickListener(v -> switchQuality(s));
            qualityRow.addView(b);
        }
    }

    private List<Station> singleton(Station s) {
        List<Station> l = new ArrayList<>();
        l.add(s);
        return l;
    }

    private TextView qBtn(String txt, boolean on) {
        TextView t = new TextView(this);
        t.setText(txt);
        t.setTextColor(on ? Color.rgb(180, 255, 180) : Color.WHITE);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        t.setBackground(roundRect(on ? Color.rgb(46, 90, 46) : Color.BLACK, 999)); /* Paso71 */
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        lp.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(lp);
        t.setMinWidth(dp(52));
        t.setPadding(dp(10), 0, dp(10), 0);
        return t;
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

    private void startSongPoll(Station st) {
        if (songPollThread != null) songPollThread.interrupt();
        songPollThread = new Thread(() -> {
            // primera pasada inmediata + cada 20s (API de la emisora / status-json / currentsong)
            while (!Thread.currentThread().isInterrupted() && current != null) {
                pollSongOnce(current);
                try { Thread.sleep(20000); } catch (InterruptedException e) { break; }
            }
        }, "song-poll");
        songPollThread.setDaemon(true);
        songPollThread.start();
    }

    private void pollSongOnce(Station st) {
        if (st == null) return;
        String[] hit = pollSongViaApi(st);
        if (hit != null && hit[0] != null && !hit[0].trim().isEmpty() && !isJunkTitle(hit[0])) {
            final String song = hit[0].trim();
            final String src = hit.length > 1 ? hit[1] : "api";
            ui.post(() -> applySong(song, src));
            return;
        }
        // status-json.xsl / currentsong como respaldo
        String viaStatus = pollSongViaStatus(st);
        if (viaStatus != null && !isJunkTitle(viaStatus)) {
            final String song = viaStatus;
            ui.post(() -> applySong(song, "status"));
        }
    }

    /** Devuelve {cancion, fuente} o null. SomaFM lastPlaying / Paradise aren't CORS here: native reads direct. */
    private String[] pollSongViaApi(Station st) {
        try {
            URL u = new URL(st.effectiveUrl());
            String host = u.getHost().toLowerCase(Locale.ROOT);
            if (host.contains("somafm.com")) {
                String id = stationSlugFromUrl(u);
                String text = repo.getText("https://somafm.com/channels.json");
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
                String text = repo.getText("https://api.radioparadise.com/api/now_playing?chan=" + chan);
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
                    String text = repo.getText("https://api.laut.fm/station/" + slug + "/current_song?format=json");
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

    private String pollSongViaStatus(Station st) {
        try {
            URL u = new URL(IcyReader.icyHttpsUrl(st.effectiveUrl()));
            String base = u.getProtocol() + "://" + u.getAuthority();
            // Icecast status-json.xsl por mount exacto
            String text = repo.getText(base + "/status-json.xsl");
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
            String cs = repo.getText(base + "/currentsong?sid=1");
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
        if (current != null && current.uuid != null) { metaOkUuids.add(current.uuid); } /* Paso52 */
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
            if (service != null) service.notifySong(showArtist.isEmpty() ? showTitle : showArtist + " \u2014 " + showTitle);
            refreshSongFavoriteButton(); /* Paso60 */
            // caratula iTunes (sin CORS aqui, directo)
            String q = (showArtist + " " + showTitle).trim();
            if (!q.isEmpty()) fetchArtwork(q);
            updateMiniBar();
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
        final String want = src == null ? "" : src;
        wantedArt = want; /* Paso56 */
        if (want.isEmpty()) {
            artView.setImageBitmap(null);
            artView.setBackgroundColor(Color.rgb(30, 30, 44));
            return;
        }
        Bitmap cached;
        synchronized (artCache) { cached = artCache.get(want); }
        if (cached != null) {
            artView.setImageBitmap(cached);
            artBitmap = cached;
            return;
        }
        if (service != null) { try { service.setArtwork(cached); } catch (Exception ignored) {} } /* Paso67: caratula a la notificacion */
        new Thread(() -> {
            Bitmap b = downloadBitmap(want, 8000); /* Paso56: 8s, no 180s */
            if (b != null) {
                synchronized (artCache) { artCache.put(want, b); }
                ui.post(() -> { if (want.equals(wantedArt) && artView != null) { artView.setImageBitmap(b); artBitmap = b; } });
                ui.post(() -> { if (service != null) { try { service.setArtwork(b); } catch (Exception ignored) {} } }); /* Paso67 */
            }
        }).start();
    }

    private void fetchArtwork(String query) {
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
            } catch (Exception ignored) {
            }
            if (art != null && !art.isEmpty()) {
                final String fin = art;
                ui.post(() -> setArt(fin));
            }
        }).start();
    }

    private Bitmap downloadBitmap(String src, int timeoutMs) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(src).openConnection();
            c.setConnectTimeout(timeoutMs / 10);
            c.setReadTimeout(timeoutMs / 10);
            c.setRequestProperty("User-Agent", "OndaRadio/1.0");
            if (c.getResponseCode() < 200 || c.getResponseCode() >= 300) return null;
            try (InputStream in = c.getInputStream()) {
                return BitmapFactory.decodeStream(in);
            }
        } catch (Exception e) {
            return null;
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

    private void showStationMenu(View anchor, Station st, Object holderObj) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(favs.containsKey(st.uuid) ? "❤️ Quitar de favoritos" : "🤍 Añadir a favoritos");
        if (onlyHistory) menu.getMenu().add("🗑 Quitar del historial");
        menu.getMenu().add("🔗 Ver enlaces y copiar señal");
        menu.setOnMenuItemClickListener(item -> {
            String t = item.getTitle().toString();
            if (t.contains("favoritos")) toggleFavByUuid(st.uuid);
            else if (t.contains("historial")) removeFromHistory(st.uuid);
            else if (t.contains("Ver enlaces")) { current = st; showLinksDialog(); }
            return true;
        });
        menu.show();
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

    static final java.util.Set<String> metaOkUuids = java.util.Collections.synchronizedSet(new java.util.HashSet<>()); /* Paso52: emisoras que ya dieron titulo en vivo */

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
        MainActivity owner;
        Station currentStation;
        java.util.function.Consumer<Station> onRemoveHistory;
        java.util.function.Consumer<Station> onShowLinks;


        static boolean hasLiveMeta52(Station s) {
            try {
                if (s == null) return false;
                if (s.uuid != null && metaOkUuids.contains(s.uuid)) return true;
                String u = (s.url != null ? s.url : "") + " " + (s.effectiveUrl() != null ? s.effectiveUrl() : "");
                u = u.toLowerCase(java.util.Locale.ROOT);
                return u.contains("somafm.com") || u.contains("radioparadise.com");
            } catch (Exception ignored) { return false; }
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
            TextView name, sub, fav, more, playMark;
            ImageView art;
            LinearLayout line2;
            VH(View v) {
                super(v);
                art = null; fav = null;
            }
        }

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(parent.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dpOf(parent, 12), dpOf(parent, 10), dpOf(parent, 8), dpOf(parent, 10));
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setColor(Color.rgb(26, 24, 42));
            cardBg.setCornerRadius(dpOf(parent, 16));
            cardBg.setStroke((int) dpOf(parent, 1), Color.rgb(52, 48, 78));
            row.setBackground(cardBg);
            RecyclerView.LayoutParams rowLp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(dpOf(parent, 12), dpOf(parent, 5), dpOf(parent, 12), dpOf(parent, 5));
            row.setLayoutParams(rowLp);

            ImageView art = new ImageView(parent.getContext());
            LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dpOf(parent, 54), dpOf(parent, 54));
            artLp.setMargins(0, 0, dpOf(parent, 12), 0);
            art.setLayoutParams(artLp);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            art.setBackgroundColor(Color.rgb(38, 35, 58));
            row.addView(art);

            LinearLayout texts = new LinearLayout(parent.getContext());
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView text1 = new TextView(parent.getContext());
            text1.setTextColor(Color.WHITE);
            text1.setTextSize(16);
            text1.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            text1.setSingleLine(true);
            texts.addView(text1);

            TextView text2 = new TextView(parent.getContext());
            text2.setTextColor(Color.rgb(170, 165, 195));
            text2.setTextSize(13);
            text2.setSingleLine(true);
            texts.addView(text2);

            row.addView(texts);

            TextView playMark = new TextView(parent.getContext());
            playMark.setTextColor(Color.rgb(155, 105, 255));
            playMark.setTextSize(16);
            playMark.setPadding(dpOf(parent, 4), 0, dpOf(parent, 2), 0);
            row.addView(playMark);

            TextView fav = new TextView(parent.getContext());
            fav.setTextSize(20);
            fav.setPadding(dpOf(parent, 8), dpOf(parent, 6), dpOf(parent, 4), dpOf(parent, 6));
            row.addView(fav);

            TextView more = new TextView(parent.getContext());
            more.setText("⋮");
            more.setTextColor(Color.rgb(200, 195, 225));
            more.setTextSize(22);
            more.setPadding(dpOf(parent, 8), dpOf(parent, 4), dpOf(parent, 8), dpOf(parent, 4));
            row.addView(more);

            VH vh = new VH(row);
            vh.name = text1;
            vh.sub = text2;
            vh.art = art;
            vh.fav = fav;
            vh.more = more;
            vh.playMark = playMark;
            row.setTag(vh);
            return vh;
        }

        @Override
        public void onBindViewHolder(VH holder, int position) {
            Station s = items.get(position);
            boolean isCurrent = currentStation != null && s.uuid != null && s.uuid.equals(currentStation.uuid);
            holder.name.setText((isCurrent ? "\u25CF " : "") + s.name);
            holder.name.setTextColor(isCurrent ? Color.rgb(134, 239, 172) : Color.WHITE);
            String flag = flagEmoji(s.countryCode);
            String genre = firstGenre(s.tags);
            String sub = (flag.isEmpty() ? "" : flag + " ")
                    + qualityLabel(s) /* Paso68: sin nombre de pais, la calidad se ve completa */
                    + (genre.isEmpty() ? "" : " · " + genre)
                    + (isCurrent ? " \u00B7 \u25CF SONANDO" : "")
                    + (hasLiveMeta52(s) ? " \u00B7 \u266A titulo+caratula" : " \u00B7 sin titulo en vivo");
            holder.sub.setText(sub.trim());
            boolean isFav = favs.containsKey(s.uuid);
            holder.fav.setText(isFav ? "❤️" : "🤍");
            if (holder.playMark != null) holder.playMark.setText(isCurrent ? "▶" : "");
            holder.itemView.setBackground(null);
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
            if (holder.more != null) {
                holder.more.setOnClickListener(v -> { if (owner != null) owner.showStationMenu(v, s, holder); });
            }
            if (s.favicon != null && !s.favicon.isEmpty() && cached == null) {
                final String faviconUrl = s.favicon;
                boolean launch57;
                synchronized (artFailed) { launch57 = !artFailed.contains(faviconUrl); }
                if (launch57) { synchronized (artInFlight) { launch57 = artInFlight.add(faviconUrl); } } /* Paso57: un hilo por logo */
                if (launch57) {
                new Thread(() -> {
                    try {
                        Bitmap b = downloadBitmapStatic(faviconUrl);
                        if (b != null) {
                            synchronized (artCache) { artCache.put(faviconUrl, b); }
                            final int pos = holder.getAdapterPosition();
                            if (pos >= 0 && holder.art != null) {
                                holder.itemView.post(() -> {
                                    if (holder.getAdapterPosition() == pos && holder.art != null) holder.art.setImageBitmap(b);
                                });
                            }
                        } else {
                            synchronized (artFailed) { artFailed.add(faviconUrl); } /* Paso57 */
                        }
                    } finally {
                        synchronized (artInFlight) { artInFlight.remove(faviconUrl); }
                    }
                }).start();
                }
            }
        }

        private static String flagEmoji(String cc) {
            if (cc == null || cc.length() != 2) return "";
            String u = cc.toUpperCase(java.util.Locale.ROOT);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 2; i++) {
                int cp = 0x1F1E6 + (u.charAt(i) - 'A');
                sb.append(Character.toChars(cp));
            }
            return sb.toString();
        }

        private static String firstGenre(String tags) {
            if (tags == null || tags.isEmpty()) return "";
            String[] parts = tags.split("[,;]");
            for (String p : parts) {
                String t = p.trim();
                if (!t.isEmpty()) return t.length() > 18 ? t.substring(0, 18) : t;
            }
            return "";
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        private int dpOf(ViewGroup parent, double v) {
            return (int) (v * parent.getContext().getResources().getDisplayMetrics().density + 0.5);
        }

        static Bitmap downloadBitmapStatic(String src) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(src).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "OndaRadio/1.0");
                if (c.getResponseCode() < 200 || c.getResponseCode() >= 300) return null;
                try (InputStream in = c.getInputStream()) {
                    return BitmapFactory.decodeStream(in);
                }
            } catch (Exception e) {
                return null;
            }
        }
    }
}
