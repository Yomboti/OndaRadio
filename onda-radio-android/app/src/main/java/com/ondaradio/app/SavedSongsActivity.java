package com.ondaradio.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Lista local de canciones marcadas; abrir una entrada vuelve a la emisora en directo. */
public class SavedSongsActivity extends Activity {
    private JSONArray saved;
    private LinearLayout rows;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14),dp(12),dp(14),dp(14));
        root.setBackgroundColor(Color.rgb(11,10,20));

        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=button("‹ Volver");
        back.setOnClickListener(v -> finish());
        header.addView(back,new LinearLayout.LayoutParams(dp(100),dp(46)));
        TextView title=text("Canciones guardadas",21,true);
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(0,-2,1f);
        titleLp.leftMargin=dp(8);
        header.addView(title,titleLp);
        Button clear=button("Borrar");
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Borrar canciones guardadas")
                .setMessage("¿Quieres borrar toda la biblioteca de canciones?")
                .setPositiveButton("Borrar", (dialog, which) -> {
                    getSharedPreferences("ondaradio",MODE_PRIVATE).edit().remove("or_song_favs").apply();
                    render();
                })
                .setNegativeButton("Cancelar", null)
                .show());
        header.addView(clear,new LinearLayout.LayoutParams(dp(82),dp(46)));
        root.addView(header);

        ScrollView scroll=new ScrollView(this);
        rows=new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        setContentView(root);
        render();
    }

    private void render() {
        rows.removeAllViews();
        try {
            saved=new JSONArray(getSharedPreferences("ondaradio",MODE_PRIVATE)
                    .getString("or_song_favs","[]"));
        } catch (Exception e) { saved=new JSONArray(); }
        if (saved.length()==0) {
            TextView empty=text("No hay canciones guardadas todavía. Usa el corazón del reproductor cuando aparezca el título.",14,false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16),dp(30),dp(16),dp(30));
            rows.addView(empty);
            return;
        }
        for (int i=0;i<saved.length();i++) {
            JSONObject item=saved.optJSONObject(i);
            if(item==null) continue;
            LinearLayout card=new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(10),dp(8),dp(10),dp(8));
            card.setBackgroundColor(Color.rgb(29,27,42));
            LinearLayout.LayoutParams cardLp=new LinearLayout.LayoutParams(-1,-2);
            cardLp.topMargin=dp(7);
            rows.addView(card,cardLp);

            TextView song=text(item.optString("title","Canción"),16,true);
            card.addView(song);
            TextView artist=text(item.optString("artist",""),14,false);
            artist.setTextColor(Color.rgb(190,185,210));
            card.addView(artist);
            TextView station=text("📻 "+item.optString("station","Emisora desconocida"),12,false);
            station.setTextColor(Color.rgb(150,150,175));
            card.addView(station);

            LinearLayout actions=new LinearLayout(this);
            Button tune=button("Emisora en directo");
            String url=item.optString("stationUrl","");
            tune.setEnabled(!url.isEmpty());
            tune.setAlpha(url.isEmpty()?0.4f:1f);
            JSONObject selected=item;
            tune.setOnClickListener(v -> openStation(selected));
            actions.addView(tune,new LinearLayout.LayoutParams(0,dp(42),1f));
            Button remove=button("Quitar");
            LinearLayout.LayoutParams removeLp=new LinearLayout.LayoutParams(dp(92),dp(42));
            removeLp.leftMargin=dp(8);
            remove.setOnClickListener(v -> removeSong(selected.optString("key","")));
            actions.addView(remove,removeLp);
            card.addView(actions);
        }
    }

    private void removeSong(String key) {
        JSONArray next=new JSONArray();
        for(int i=0;i<saved.length();i++) {
            JSONObject item=saved.optJSONObject(i);
            if(item!=null && !key.equals(item.optString("key",""))) next.put(item);
        }
        getSharedPreferences("ondaradio",MODE_PRIVATE).edit()
                .putString("or_song_favs",next.toString()).apply();
        render();
    }

    private void openStation(JSONObject item) {
        Intent intent=new Intent(this,MainActivity.class);
        intent.setAction("com.ondaradio.app.PLAY_HISTORY");
        intent.putExtra("history_name",item.optString("station","Radio"));
        intent.putExtra("history_url",item.optString("stationUrl",""));
        intent.putExtra("history_uuid",item.optString("stationUuid",""));
        intent.putExtra("history_tags",item.optString("stationTags",""));
        intent.putExtra("history_homepage",item.optString("stationHomepage",""));
        intent.putExtra("history_favicon",item.optString("stationFavicon",""));
        intent.putExtra("history_country",item.optString("stationCountry",""));
        intent.putExtra("history_country_code",item.optString("stationCountryCode",""));
        intent.putExtra("history_codec",item.optString("stationCodec",""));
        intent.putExtra("history_bitrate",item.optInt("stationBitrate",0));
        intent.putExtra("history_hls",item.optInt("stationHls",0));
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    private Button button(String value) {
        Button b=new Button(this);
        b.setText(value);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.rgb(45,42,62));
        return b;
    }

    private TextView text(String value,int size,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        if(bold) t.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        return t;
    }

    private int dp(float value) {
        return (int)(value*getResources().getDisplayMetrics().density+0.5f);
    }
}
