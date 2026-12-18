package com.ondaradio.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Historial local de las últimas 50 emisoras reproducidas. */
public class HistoryActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout rows;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("ondaradio", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(12), dp(14), dp(16));
        root.setBackgroundColor(Color.rgb(11, 10, 20));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("‹ Volver");
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(100), dp(46)));
        TextView title = text("Recientes", 22, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
        titleLp.leftMargin = dp(10);
        header.addView(title, titleLp);
        Button clear = button("Borrar");
        clear.setOnClickListener(v -> {
            prefs.edit().remove("or_history").apply();
            render();
        });
        header.addView(clear, new LinearLayout.LayoutParams(dp(86), dp(46)));
        root.addView(header);

        Button savedSongs = button("❤️ Canciones guardadas");
        savedSongs.setOnClickListener(v -> startActivity(new Intent(this, SavedSongsActivity.class)));
        LinearLayout.LayoutParams songsLp = new LinearLayout.LayoutParams(-1, dp(44));
        songsLp.topMargin = dp(8);
        root.addView(savedSongs, songsLp);

        ScrollView scroll = new ScrollView(this);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        render();
    }

    private void render() {
        rows.removeAllViews();
        JSONArray history;
        try { history = new JSONArray(prefs.getString("or_history", "[]")); }
        catch (Exception e) { history = new JSONArray(); }

        if (history.length() == 0) {
            TextView empty = text("Todavía no has reproducido ninguna emisora.", 15, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(12), dp(28), dp(12), dp(28));
            rows.addView(empty);
            return;
        }

        for (int i = 0; i < history.length(); i++) {
            JSONObject item = history.optJSONObject(i);
            if (item == null) continue;
            String name = item.optString("name", "Emisora");
            String country = item.optString("country", "");
            String codec = item.optString("codec", "");
            int bitrate = item.optInt("bitrate", 0);
            String detail = country;
            if (!codec.isEmpty()) detail += (detail.isEmpty() ? "" : " · ") + codec;
            if (bitrate > 0) detail += (detail.isEmpty() ? "" : " · ") + bitrate + " kbps";

            Button station = button(name + (detail.isEmpty() ? "" : "\n" + detail));
            station.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            station.setMinHeight(dp(64));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(6);
            station.setLayoutParams(lp);
            final JSONObject selected = item;
            station.setOnClickListener(v -> play(selected));
            rows.addView(station);
        }
    }

    private void play(JSONObject item) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setAction("com.ondaradio.app.PLAY_HISTORY");
        intent.putExtra("history_name", item.optString("name", "Radio"));
        intent.putExtra("history_url", item.optString("url", ""));
        intent.putExtra("history_uuid", item.optString("uuid", ""));
        intent.putExtra("history_tags", item.optString("tags", ""));
        intent.putExtra("history_homepage", item.optString("homepage", ""));
        intent.putExtra("history_favicon", item.optString("favicon", ""));
        intent.putExtra("history_country", item.optString("country", ""));
        intent.putExtra("history_country_code", item.optString("countryCode", ""));
        intent.putExtra("history_codec", item.optString("codec", ""));
        intent.putExtra("history_bitrate", item.optInt("bitrate", 0));
        intent.putExtra("history_hls", item.optInt("hls", 0));
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private Button button(String value) {
        Button b = new Button(this);
        b.setText(value);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setBackgroundColor(Color.rgb(45, 42, 62));
        return b;
    }

    private TextView text(String value, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextColor(Color.WHITE);
        t.setTextSize(size);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return t;
    }

    private int dp(float value) {
        return (int)(value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
