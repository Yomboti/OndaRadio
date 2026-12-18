package com.ondaradio.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.util.UnstableApi;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

/** Editor local de filtros paramétricos biquad; los perfiles se guardan en JSON. */
@UnstableApi
public class ParametricEqActivity extends Activity {
    private static final String[] TYPES = {
            "Pico / campana", "Estantería grave", "Estantería aguda",
            "Pasa bajos", "Pasa altos", "Pasa banda", "Rechaza banda"
    };
    private static final String[] VALUES = {
            ParametricEqAudioProcessor.PEAK, ParametricEqAudioProcessor.LOW_SHELF,
            ParametricEqAudioProcessor.HIGH_SHELF, ParametricEqAudioProcessor.LOW_PASS,
            ParametricEqAudioProcessor.HIGH_PASS, ParametricEqAudioProcessor.BAND_PASS,
            ParametricEqAudioProcessor.BAND_STOP
    };

    private final ArrayList<BandRow> bandRows = new ArrayList<>();
    private LinearLayout rows;
    private Switch enabled;
    private EditText preamp;
    private TextView profileInfo;
    private EqCurveView curveView;
    private boolean uiReady = false;

    private static final class BandRow {
        final LinearLayout card;
        final Spinner type;
        final EditText frequency, gain, q, slope;
        BandRow(LinearLayout card, Spinner type, EditText frequency, EditText gain,
                EditText q, EditText slope) {
            this.card=card; this.type=type; this.frequency=frequency;
            this.gain=gain; this.q=q; this.slope=slope;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences prefs = getSharedPreferences("ondaradio", MODE_PRIVATE);
        String saved = prefs.getString("eq_parametric", "{\"enabled\":false,\"preampDb\":0,\"bands\":[]}");
        JSONObject config;
        try { config = new JSONObject(saved); } catch (Exception e) { config = new JSONObject(); }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(10), dp(14), dp(14));
        root.setBackgroundColor(Color.rgb(11,10,20));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("‹");
        back.setTextSize(28);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("EQ paramétrico", 22, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
        titleLp.leftMargin = dp(8);
        header.addView(title, titleLp);
        root.addView(header);

        enabled = new Switch(this);
        enabled.setText("Activar EQ paramétrico");
        enabled.setTextColor(Color.WHITE);
        enabled.setChecked(config.optBoolean("enabled", false));
        root.addView(enabled);

        TextView info = text("Filtros biquad sobre PCM decodificado · hasta 16 bandas. "
                + "Reduce el preamp al realzar frecuencias para evitar clipping. "
                + "El EQ gráfico se desactiva al activar este modo.", 12, false);
        info.setTextColor(Color.rgb(165,165,185));
        root.addView(info);

        LinearLayout preampRow = new LinearLayout(this);
        preampRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView preampLabel = text("Preamp (dB)", 14, true);
        preampRow.addView(preampLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        preamp = field("0", "Preamp dB");
        preamp.setText(String.valueOf(config.optDouble("preampDb", 0)));
        preampRow.addView(preamp, new LinearLayout.LayoutParams(dp(100), dp(46)));
        root.addView(preampRow);
        profileInfo = text("", 12, false);
        profileInfo.setTextColor(Color.rgb(165,165,185));
        root.addView(profileInfo);
        curveView = new EqCurveView(this);
        LinearLayout.LayoutParams curveLp = new LinearLayout.LayoutParams(-1, dp(180));
        curveLp.topMargin = dp(6);
        root.addView(curveView, curveLp);
        watchField(preamp);
        enabled.setOnCheckedChangeListener((button, checked) -> refreshCurve());

        ScrollView scroll = new ScrollView(this);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        JSONArray bands = config.optJSONArray("bands");
        if (bands != null) {
            for (int i=0; i<bands.length() && i<16; i++) {
                JSONObject b = bands.optJSONObject(i);
                if (b != null) addBand(
                        b.optString("type", ParametricEqAudioProcessor.PEAK),
                        b.optDouble("frequencyHz", 1000),
                        b.optDouble("gainDb", 0),
                        b.optDouble("q", 1),
                        b.optDouble("slope", 12));
            }
        }
        if (bandRows.isEmpty()) {
            addBand(ParametricEqAudioProcessor.PEAK, 80, 0, 1, 12);
            addBand(ParametricEqAudioProcessor.PEAK, 250, 0, 1, 12);
            addBand(ParametricEqAudioProcessor.PEAK, 1000, 0, 1, 12);
            addBand(ParametricEqAudioProcessor.PEAK, 6000, 0, 1, 12);
        }

        Button opra = button("Buscar perfiles de auriculares · OPRA");
        opra.setOnClickListener(v -> startActivity(new Intent(this, OpraProfilesActivity.class)));
        root.addView(opra, new LinearLayout.LayoutParams(-1, dp(46)));

        Button add = button("+ Añadir banda");
        add.setOnClickListener(v -> {
            if (bandRows.size() >= 16) {
                Toast.makeText(this, "Máximo 16 bandas.", Toast.LENGTH_SHORT).show();
                return;
            }
            addBand(ParametricEqAudioProcessor.PEAK, 1000, 0, 1, 12);
        });
        root.addView(add, new LinearLayout.LayoutParams(-1, dp(46)));

        Button remove = button("Quitar última banda");
        remove.setOnClickListener(v -> {
            if (!bandRows.isEmpty()) {
                BandRow row = bandRows.remove(bandRows.size()-1);
                rows.removeView(row.card);
                refreshCurve();
            }
        });
        root.addView(remove, new LinearLayout.LayoutParams(-1, dp(42)));

        Button save = button("Guardar y aplicar");
        save.setBackgroundColor(Color.rgb(91, 57, 160));
        save.setOnClickListener(v -> saveAndApply());
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(-1, dp(50));
        saveLp.topMargin = dp(8);
        root.addView(save, saveLp);

        setContentView(root);
        uiReady = true;
        updateProfileInfo(config);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!uiReady) return;
        reloadSavedProfile();
    }

    private void reloadSavedProfile() {
        try {
            JSONObject config = new JSONObject(getSharedPreferences("ondaradio", MODE_PRIVATE)
                    .getString("eq_parametric", "{}"));
            enabled.setChecked(config.optBoolean("enabled", false));
            preamp.setText(String.valueOf(config.optDouble("preampDb", 0)));
            rows.removeAllViews();
            bandRows.clear();
            JSONArray bands = config.optJSONArray("bands");
            if (bands != null) {
                for (int i=0; i<bands.length() && i<16; i++) {
                    JSONObject b = bands.optJSONObject(i);
                    if (b != null) addBand(b.optString("type", ParametricEqAudioProcessor.PEAK),
                            b.optDouble("frequencyHz",1000), b.optDouble("gainDb",0),
                            b.optDouble("q",1), b.optDouble("slope",12));
                }
            }
            if (bandRows.isEmpty()) {
                addBand(ParametricEqAudioProcessor.PEAK,80,0,1,12);
                addBand(ParametricEqAudioProcessor.PEAK,250,0,1,12);
                addBand(ParametricEqAudioProcessor.PEAK,1000,0,1,12);
                addBand(ParametricEqAudioProcessor.PEAK,6000,0,1,12);
            }
            updateProfileInfo(config);
            refreshCurve();
        } catch (Exception ignored) {}
    }

    private void updateProfileInfo(JSONObject config) {
        String author = config.optString("author", "");
        String details = config.optString("details", "");
        String product = config.optString("vendorName", "") + " " + config.optString("productName", "");
        String value = (product.trim().isEmpty() ? "" : product.trim() + " · ")
                + (author.isEmpty() ? "Perfil personalizado" : author)
                + (details.isEmpty() ? "" : " · " + details);
        profileInfo.setText(value);
    }

    private void addBand(String typeValue, double hz, double db, double qValue, double slopeValue) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(10), dp(8), dp(10), dp(8));
        card.setBackgroundColor(Color.rgb(29,27,42));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.topMargin = dp(7);
        rows.addView(card, cardLp);

        Spinner type = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, TYPES);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        type.setAdapter(adapter);
        int selected = 0;
        for (int i=0;i<VALUES.length;i++) if (VALUES[i].equals(typeValue)) selected=i;
        type.setSelection(selected);
        card.addView(type, new LinearLayout.LayoutParams(-1, dp(42)));

        LinearLayout values = new LinearLayout(this);
        values.setOrientation(LinearLayout.HORIZONTAL);
        values.setGravity(Gravity.CENTER_VERTICAL);
        EditText frequency = field("1000", "Hz");
        frequency.setText(format(hz));
        EditText gain = field("0", "dB");
        gain.setText(format(db));
        EditText q = field("1", "Q");
        q.setText(format(qValue));
        EditText slope = field("12", "Slope");
        slope.setText(format(slopeValue));
        values.addView(frequency, new LinearLayout.LayoutParams(0, dp(46), 1f));
        values.addView(gain, new LinearLayout.LayoutParams(0, dp(46), 1f));
        values.addView(q, new LinearLayout.LayoutParams(0, dp(46), 1f));
        values.addView(slope, new LinearLayout.LayoutParams(0, dp(46), 1f));
        card.addView(values);
        bandRows.add(new BandRow(card,type,frequency,gain,q,slope));
        watchField(frequency);
        watchField(gain);
        watchField(q);
        watchField(slope);
        type.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                refreshCurve();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        refreshCurve();
    }

    private void watchField(EditText field) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                refreshCurve();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private double safeValue(EditText field, double fallback, double min, double max) {
        try {
            double value = Double.parseDouble(field.getText().toString().trim());
            if (Double.isNaN(value) || Double.isInfinite(value)) return fallback;
            return Math.max(min, Math.min(max, value));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private void refreshCurve() {
        if (curveView == null) return;
        ArrayList<ParametricEqAudioProcessor.Band> bands = new ArrayList<>();
        for (BandRow row : bandRows) {
            int position = row.type.getSelectedItemPosition();
            if (position < 0 || position >= VALUES.length) position = 0;
            bands.add(new ParametricEqAudioProcessor.Band(VALUES[position],
                    (float)safeValue(row.frequency,1000,10,24000),
                    (float)safeValue(row.gain,0,-24,24),
                    (float)safeValue(row.q,1,0.1,18),
                    (float)safeValue(row.slope,12,6,36)));
        }
        float preampDb = (float)safeValue(preamp,0,-24,12);
        curveView.setConfiguration(bands.toArray(new ParametricEqAudioProcessor.Band[0]),
                preampDb,enabled != null && enabled.isChecked());
    }

    private void saveAndApply() {
        try {
            JSONObject config = new JSONObject();
            config.put("enabled", enabled.isChecked());
            config.put("preampDb", parse(preamp, -24, 12));
            // Mantener la atribución OPRA al editar un perfil importado.
            try {
                JSONObject previous = new JSONObject(getSharedPreferences("ondaradio", MODE_PRIVATE)
                        .getString("eq_parametric", "{}"));
                String[] attributionKeys = {"author","details","sourceLink","productId",
                        "productName","vendorName","opraProfileId"};
                for (String key : attributionKeys) {
                    if (previous.has(key)) config.put(key, previous.get(key));
                }
            } catch (Exception ignored) {}
            JSONArray bands = new JSONArray();
            for (BandRow row : bandRows) {
                JSONObject b = new JSONObject();
                b.put("type", VALUES[row.type.getSelectedItemPosition()]);
                b.put("frequencyHz", parse(row.frequency, 10, 24000));
                b.put("gainDb", parse(row.gain, -24, 24));
                b.put("q", parse(row.q, 0.1, 18));
                b.put("slope", parse(row.slope, 6, 36));
                bands.put(b);
            }
            String json = config.toString();
            getSharedPreferences("ondaradio", MODE_PRIVATE).edit()
                    .putString("eq_parametric", json).apply();
            Intent service = new Intent(this, PlaybackService.class);
            service.setAction(PlaybackService.ACTION_SET_PARAM_EQ);
            service.putExtra(PlaybackService.EXTRA_PARAM_EQ_JSON, json);
            startService(service);
            refreshCurve();
            Toast.makeText(this, "EQ paramétrico guardado y aplicado.", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Revisa los valores: frecuencia, ganancia, Q y slope.", Toast.LENGTH_LONG).show();
        }
    }

    private double parse(EditText field, double min, double max) {
        double value = Double.parseDouble(field.getText().toString().trim());
        if (Double.isNaN(value) || Double.isInfinite(value) || value < min || value > max)
            throw new IllegalArgumentException("Fuera de rango");
        return value;
    }

    private EditText field(String value, String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(value);
        e.setHint(hint);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.rgb(130,125,150));
        e.setTextSize(12);
        e.setGravity(Gravity.CENTER);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
        return e;
    }

    private String format(double v) {
        return String.format(Locale.US, "%.2f", v).replaceAll("\\.?0+$", "");
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.rgb(45,42,62));
        return b;
    }

    private TextView text(String value, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return t;
    }

    private int dp(float value) {
        return (int)(value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
