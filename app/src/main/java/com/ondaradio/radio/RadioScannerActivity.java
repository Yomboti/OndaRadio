package com.ondaradio.radio;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.BaseAdapter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Paso77: escaner de radio dentro de la base Poweramp. Solo emisoras de musica y solo los 26 paises
 *  guardados (el filtro vive en RadioBrowserRepository.keepCountry + ContentPolicy.isAllowedMusicStation,
 *  sin modificar). Reproduce con MediaPlayer para no depender de Media3 dentro de Poweramp. */
public class RadioScannerActivity extends Activity {
    private RadioBrowserRepository repo;
    private final ArrayList<Station> stations = new ArrayList<>();
    private MediaPlayer player;
    private Handler ui;
    private TextView countText;
    private ListView listView;
    private StationAdapter adapter;
    private String query = "";
    private String genreTag = "";
    private String countryName = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ui = new Handler(Looper.getMainLooper());
        SharedPreferences prefs = getSharedPreferences("ondaradio_radio", MODE_PRIVATE);
        repo = new RadioBrowserRepository(prefs);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(16, 14, 10));
        root.setPadding(dp(14), dp(12), dp(14), dp(8));

        TextView title = new TextView(this);
        title.setText("Radio");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title);
        TextView sub = new TextView(this);
        sub.setText("Solo música · 26 países");
        sub.setTextColor(Color.rgb(170, 165, 200));
        sub.setTextSize(12);
        root.addView(sub);

        EditText search = new EditText(this);
        search.setHint("Buscar emisora\u2026");
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(Color.rgb(150, 150, 170));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int bb, int c) {}
            public void onTextChanged(CharSequence s, int a, int bb, int c) {}
            public void afterTextChanged(Editable s) {
                query = s.toString().trim();
                debounceLoad();
            }
        });
        root.addView(search);

        countText = new TextView(this);
        countText.setText("Escaneando emisoras\u2026");
        countText.setTextColor(Color.rgb(170, 165, 200));
        countText.setTextSize(12);
        root.addView(countText);

        listView = new ListView(this);
        listView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        adapter = new StationAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((p, v, pos, id) -> playStation(stations.get(pos)));
        root.addView(listView);

        setContentView(root);
        loadStations();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private final Runnable pendingLoad = this::loadStations;
    private void debounceLoad() {
        ui.removeCallbacks(pendingLoad);
        ui.postDelayed(pendingLoad, 450);
    }

    private void loadStations() {
        if (countText != null) countText.setText("Escaneando emisoras\u2026");
        repo.searchStations(query, genreTag, countryName, 80, new RadioBrowserRepository.Callback<List<Station>>() {
            @Override public void onResult(List<Station> result) {
                stations.clear();
                if (result != null) stations.addAll(result);
                adapter.notifyDataSetChanged();
                if (countText != null) countText.setText(stations.size() + " emisoras de música");
            }
            @Override public void onError(Exception e) {
                if (countText != null) countText.setText("Sin conexión con el directorio \u2014 revisa tu internet");
            }
        });
    }

    private void playStation(Station st) {
        if (st == null) return;
        try {
            if (player != null) { player.stop(); player.release(); }
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            player.setDataSource(st.effectiveUrl());
            if (countText != null) countText.setText("\u25B6 " + st.name);
            player.setOnPreparedListener(mp -> { mp.start(); });
            player.setOnErrorListener((mp, w, x) -> { Toast.makeText(this, "No se pudo reproducir " + st.name, Toast.LENGTH_SHORT).show(); return true; });
            player.prepareAsync();
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo reproducir " + st.name, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onDestroy() {
        try { if (player != null) { player.stop(); player.release(); player = null; } } catch (Exception ignored) {}
        super.onDestroy();
    }

    private String flagOf(Station s) {
        String cc = (s.countryCode != null ? s.countryCode.trim().toUpperCase(Locale.ROOT) : "");
        if (cc.length() == 2) {
            StringBuilder sb = new StringBuilder();
            for (char c : cc.toCharArray()) sb.appendCodePoint(0x1F1E6 + (c - 'A'));
            return sb.toString();
        }
        return "\uD83D\uDCE1";
    }

    private class StationAdapter extends BaseAdapter {
        @Override public int getCount() { return stations.size(); }
        @Override public Object getItem(int i) { return stations.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View convertView, ViewGroup parent) {
            Station s = stations.get(i);
            LinearLayout row = new LinearLayout(RadioScannerActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            TextView name = new TextView(RadioScannerActivity.this);
            name.setText(s.name);
            name.setTextColor(Color.WHITE);
            name.setTextSize(15);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView meta = new TextView(RadioScannerActivity.this);
            String q = s.bitrate > 0 ? (s.bitrate + " kbps") : "";
            String genre = (s.tags != null && !s.tags.isEmpty()) ? s.tags.split(",")[0].trim() : "";
            meta.setText(flagOf(s) + " " + q + (genre.isEmpty() ? "" : " · " + genre));
            meta.setTextColor(Color.rgb(180, 180, 200));
            meta.setTextSize(12);
            row.addView(meta);
            return row;
        }
    }
}
