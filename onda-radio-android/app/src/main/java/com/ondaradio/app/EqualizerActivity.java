package com.ondaradio.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Ecualizador gráfico táctil de diez bandas para la sesión de OndaRadio. */
public class EqualizerActivity extends Activity {
    private static final String[] LABELS = {"31","62","125","250","500","1K","2K","4K","8K","16K"};
    private static final String[] PRESETS = {"Personalizado","Plano","Pop","Rock","Jazz","Clásica","Dance","Vocal","Graves"};
    private static final float[][] PRESET_GAINS = {
            {0,0,0,0,0,0,0,0,0,0},
            {0,0,0,0,0,0,0,0,0,0},
            {2,1,0,-1,0,1,2,2,1,1},
            {3,2,1,-1,0,1,2,3,3,2},
            {2,1,0,1,-1,0,1,2,2,2},
            {2,1,1,0,0,0,1,2,2,2},
            {3,2,1,0,-1,1,2,3,2,1},
            {-2,-1,0,2,3,3,2,1,0,-1},
            {4,3,2,1,0,-1,-1,-1,0,0}
    };

    private final float[] gains = new float[10];
    private final TextView[] gainLabels = new TextView[10];
    private Switch enabledSwitch;
    private boolean updatingPreset = false;
    private final VerticalBand[] lastSliders72 = new VerticalBand[10]; /* Paso72 */

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences prefs = getSharedPreferences("ondaradio", MODE_PRIVATE);
        boolean enabled = prefs.getBoolean("eq_enabled", false);
        String[] saved = prefs.getString("eq_bands", "0,0,0,0,0,0,0,0,0,0").split(",");
        for (int i = 0; i < gains.length; i++) {
            try { gains[i] = Math.max(-12f, Math.min(12f, Float.parseFloat(saved[i]))); }
            catch (Exception e) { gains[i] = 0f; }
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(18));
        root.setBackgroundColor(Color.BLACK); /* Paso72 */

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackground(roundRectBg(Color.rgb(26, 25, 23)));
        header.setPadding(dp(10), dp(8), dp(10), dp(8));
        Button back = button("‹");
        back.setTextSize(28);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("Ecualizador", 22, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
        titleLp.leftMargin = dp(8);
        header.addView(title, titleLp);
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        enabledSwitch = new Switch(this);
        enabledSwitch.setText("Ecualizador activo");
        enabledSwitch.setTextColor(Color.WHITE);
        enabledSwitch.setChecked(enabled);
        enabledSwitch.setEnabled(Build.VERSION.SDK_INT >= 28);
        enabledSwitch.setOnCheckedChangeListener((v, checked) -> sendSettings(checked));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(-1, -2);
        swLp.topMargin = dp(12);
        root.addView(enabledSwitch, swLp);

        TextView info = text(Build.VERSION.SDK_INT >= 28
                ? "10 bandas · procesamiento de audio Android"
                : "El ecualizador de 10 bandas requiere Android 9 o superior.", 12, false);
        info.setTextColor(Color.rgb(165,165,185));
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(-1, -2);
        infoLp.topMargin = dp(4);
        root.addView(info, infoLp);

        /* Paso72: boton Preajuste (foto 1 y 4) abre la hoja de preajustes. */
        final android.widget.Spinner[] presetRef = new android.widget.Spinner[1];
        final VerticalBand[] sliderRef = lastSliders72;
        LinearLayout presetRow = new LinearLayout(this);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(-1, dp(52));
        prLp.topMargin = dp(12);
        TextView ecuPill = pill("Ecu");
        ecuPill.setBackground(roundRectBg(Color.rgb(40, 38, 36)));
        TextView presetBtn = pill("Preajuste");
        presetBtn.setBackground(roundRectBg(Color.rgb(40, 38, 36)));
        TextView moreBtn72 = pill("⋮");
        moreBtn72.setBackground(roundRectBg(Color.rgb(40, 38, 36)));
        moreBtn72.setOnClickListener(v -> Toast.makeText(this, "Preajustes: toca Preajuste.", Toast.LENGTH_SHORT).show());
        presetBtn.setOnClickListener(v -> showPresetSheet());
        presetRow.addView(ecuPill, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(0, -2, 1f);
        pbLp.leftMargin = dp(8); pbLp.rightMargin = dp(8);
        presetRow.addView(presetBtn, pbLp);
        presetRow.addView(moreBtn72, new LinearLayout.LayoutParams(dp(48), -2));
        root.addView(presetRow, prLp);

        Spinner preset = new Spinner(this);
        preset.setVisibility(View.GONE);
        presetRef[0] = preset;
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, PRESETS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        preset.setAdapter(adapter);
        preset.setSelection(1);
        preset.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (updatingPreset) return;
                System.arraycopy(PRESET_GAINS[pos], 0, gains, 0, gains.length);
                syncSlidersFromGains(sliderRef);
                refreshGainLabels();
                sendSettings(enabledSwitch.isChecked());
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        root.addView(preset);

        /* Paso72: Preamp a la izquierda (foto 1), banda propia con fondo redondeado. */
        LinearLayout bandsRow = new LinearLayout(this);
        bandsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bandsRowLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        bandsRowLp.topMargin = dp(18);
        bandsRowLp.bottomMargin = dp(12);
        root.addView(bandsRow, bandsRowLp);

        LinearLayout preCol = new LinearLayout(this);
        preCol.setOrientation(LinearLayout.VERTICAL);
        preCol.setGravity(Gravity.CENTER_HORIZONTAL);
        preCol.setBackground(roundRectBg(Color.rgb(28, 26, 24)));
        preCol.setPadding(dp(2), dp(8), dp(2), dp(8));
        VerticalBand preSlider = new VerticalBand(this);
        float savedPre = prefs.getFloat("eq_preamp", 0f);
        preSlider.setProgress(Math.round((savedPre + 12f) * 10f));
        final android.widget.TextView[] preLabel = new android.widget.TextView[1];
        preSlider.setOnProgressChanged(value -> {
            float pv = value / 10f - 12f;
            if (preLabel[0] != null) preLabel[0].setText(String.format(java.util.Locale.US, "%.1f", pv));
            getSharedPreferences("ondaradio", MODE_PRIVATE).edit().putFloat("eq_preamp", pv).apply();
            if (enabledSwitch != null) sendSettings(enabledSwitch.isChecked()); /* Paso72: aplica el volumen al momento */
        });
        preCol.addView(preSlider, new LinearLayout.LayoutParams(dp(40), 0, 1f));
        TextView preName = text("Preamp", 12, true);
        preName.setGravity(Gravity.CENTER);
        android.widget.TextView preVal = text(String.format(java.util.Locale.US, "%.1f", savedPre), 11, false);
        preVal.setGravity(Gravity.CENTER);
        preLabel[0] = preVal;
        preCol.addView(preName, new LinearLayout.LayoutParams(-1, dp(22)));
        preCol.addView(preVal, new LinearLayout.LayoutParams(-1, dp(22)));
        bandsRow.addView(preCol, new LinearLayout.LayoutParams(dp(56), -1));

        LinearLayout bands = new LinearLayout(this);
        bands.setOrientation(LinearLayout.HORIZONTAL);
        bands.setGravity(Gravity.CENTER);
        bandsRow.addView(bands, new LinearLayout.LayoutParams(0, -1, 1f));

        for (int i = 0; i < gains.length; i++) {
            final int index = i;
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            VerticalBand slider = new VerticalBand(this);
            sliderRef[i] = slider;
            slider.setProgress(Math.round((gains[i] + 12f) * 10f));
            slider.setOnProgressChanged(value -> {
                gains[index] = value / 10f - 12f;
                gainLabels[index].setText(String.format(java.util.Locale.US, "%.1f", gains[index]));
                updatingPreset = true;
                preset.setSelection(0);
                updatingPreset = false;
                sendSettings(enabledSwitch.isChecked());
            });
            LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(dp(34), 0, 1f);
            col.addView(slider, sliderLp);

            TextView freq = text(LABELS[i], 13, true); /* Paso72: etiqueta debajo (foto 1) */
            freq.setGravity(Gravity.CENTER);
            col.addView(freq, new LinearLayout.LayoutParams(-1, dp(24)));

            gainLabels[i] = text(String.format(java.util.Locale.US, "%.1f", gains[i]), 11, false);
            gainLabels[i].setGravity(Gravity.CENTER);
            col.addView(gainLabels[i], new LinearLayout.LayoutParams(-1, dp(24)));

            bands.addView(col, new LinearLayout.LayoutParams(0, -1, 1f));
        }

        TextView scale = text("+12 dB                         0 dB                         -12 dB", 11, false);
        scale.setTextColor(Color.rgb(145,145,165));
        scale.setGravity(Gravity.CENTER);
        root.addView(scale);

        Button reset = button("Restablecer ecualizador");
        reset.setVisibility(View.GONE); /* Paso72: reset vive en la hoja de preajustes */
        reset.setOnClickListener(v -> {
            System.arraycopy(PRESET_GAINS[1], 0, gains, 0, gains.length);
            syncSlidersFromGains(sliderRef);
            refreshGainLabels();
            updatingPreset = true;
            preset.setSelection(1);
            updatingPreset = false;
            sendSettings(enabledSwitch.isChecked());
        });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(-1, dp(48));
        resetLp.topMargin = dp(16);
        root.addView(reset, resetLp);

        setContentView(root);
        if (Build.VERSION.SDK_INT < 28) {
            Toast.makeText(this, "Este Android no permite el EQ de 10 bandas de OndaRadio.", Toast.LENGTH_LONG).show();
        }
    }

    private void refreshGainLabels() {
        for (int i = 0; i < gains.length; i++) {
            if (gainLabels[i] != null) gainLabels[i].setText(String.format(java.util.Locale.US, "%.1f", gains[i]));
        }
    }

    private TextView pill(String value) { /* Paso72 */
        TextView t = text(value, 15, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        t.setClickable(true);
        return t;
    }

    private void syncSlidersFromGains(VerticalBand[] sliders) { /* Paso72 */
        for (int i = 0; i < gains.length && i < sliders.length; i++) {
            if (sliders[i] != null) sliders[i].setProgress(Math.round((gains[i] + 12f) * 10f));
        }
    }

    /* Paso72: hoja de preajustes como la foto 4 (ultima): Usuario / Integrado. */
    private void showPresetSheet() {
        final android.app.AlertDialog[] holder = new android.app.AlertDialog[1];
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundRectBg(Color.rgb(32, 31, 29)));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));

        TextView search = pill("🔍  Buscar");
        search.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        box.addView(search, new LinearLayout.LayoutParams(-1, dp(48)));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        for (String tabName : new String[]{"Usuario", "Integrado", "AutoEq", "Gráfico", "Asignado", "Dispositivo"}) {
            TextView tab = pill(tabName);
            tab.setTextSize(13);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(-2, -2);
            tLp.rightMargin = dp(6);
            tabs.addView(tab, tLp);
        }
        box.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        TextView resetTab = pill("✕ Resetear filtros");
        resetTab.setTextSize(13);
        resetTab.setOnClickListener(v -> {
            System.arraycopy(PRESET_GAINS[1], 0, gains, 0, gains.length);
            syncSlidersFromGains(lastSliders72);
            refreshGainLabels();
            getSharedPreferences("ondaradio", MODE_PRIVATE).edit().putFloat("eq_preamp", 0f).apply();
            sendSettings(enabledSwitch.isChecked());
            if (holder[0] != null) holder[0].dismiss();
        });
        box.addView(resetTab, new LinearLayout.LayoutParams(-1, -2));

        box.addView(sectionLabel("Usuario"));
        int[] userIdx = {1, 2, 4, 5, 6, 7, 8};
        for (int idx : userIdx) {
            final int presetIdx = idx;
            LinearLayout row = presetRow(PRESETS[idx], idx == 1 ? "Preajuste por defecto" : "", PRESET_GAINS[idx]);
            row.setOnClickListener(v -> {
                applyPreset(presetIdx);
                if (holder[0] != null) holder[0].dismiss();
            });
            box.addView(row);
        }
        box.addView(sectionLabel("Integrado"));
        int[] builtIdx = {3, 0};
        String[] builtNames = {"Agudos", "Agudos suaves"};
        float[][] builtGains = {{-2, -1, 0, 1, 2, 4, 6, 8, 9, 10}, {-4, -3, -1, 0, 0, 1, 2, 3, 4, 4}};
        for (int b = 0; b < builtIdx.length; b++) {
            final int presetIdx = builtIdx[b];
            LinearLayout row = presetRow(builtNames[b], "", builtGains[b]);
            row.setOnClickListener(v -> {
                System.arraycopy(builtGains[presetIdx == 3 ? 0 : 1], 0, gains, 0, gains.length);
                syncSlidersFromGains(lastSliders72);
                refreshGainLabels();
                sendSettings(enabledSwitch.isChecked());
                if (holder[0] != null) holder[0].dismiss();
            });
            box.addView(row);
        }

        android.widget.ScrollView scroll72 = new android.widget.ScrollView(this);
        scroll72.addView(box);
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setView(scroll72)
                .create();
        holder[0] = dlg;
        dlg.show();
    }

    private TextView sectionLabel(String value) { /* Paso72 */
        TextView t = text(value, 14, true);
        t.setPadding(0, dp(12), 0, dp(6));
        return t;
    }

    private LinearLayout presetRow(String name, String sub, float[] curve) { /* Paso72: mini curva verde como foto 4 */
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(10), dp(6), dp(10));
        row.setClickable(true);
        View mini = new MiniCurve(this, curve);
        row.addView(mini, new LinearLayout.LayoutParams(dp(90), dp(28)));
        LinearLayout col72 = new LinearLayout(this);
        col72.setOrientation(LinearLayout.VERTICAL);
        TextView n = text(name, 17, true);
        col72.addView(n);
        if (sub != null && sub.length() > 0) {
            TextView s = text(sub, 13, false);
            s.setTextColor(Color.rgb(170, 165, 150));
            col72.addView(s);
        }
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, -2, 1f);
        cLp.leftMargin = dp(14);
        row.addView(col72, cLp);
        if ("Plano".equals(name)) {
            TextView check = text("✓", 20, true);
            row.addView(check);
        }
        return row;
    }

    private void applyPreset(int idx) { /* Paso72 */
        System.arraycopy(PRESET_GAINS[idx], 0, gains, 0, gains.length);
        syncSlidersFromGains(lastSliders72);
        refreshGainLabels();
        sendSettings(enabledSwitch.isChecked());
    }

    private static class MiniCurve extends View { /* Paso72 */
        private final float[] curve;
        MiniCurve(Activity a, float[] curve) { super(a); this.curve = curve; }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3f);
            p.setColor(Color.rgb(0, 230, 0));
            android.graphics.Path path = new android.graphics.Path();
            float w = getWidth(), h = getHeight();
            for (int i = 0; i < curve.length; i++) {
                float x = curve.length == 1 ? 0 : w * i / (float) (curve.length - 1);
                float y = h / 2f - curve[i] / 12f * (h / 2f);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            c.drawPath(path, p);
            p.setColor(Color.rgb(120, 118, 112));
            p.setStrokeWidth(1.5f);
            c.drawLine(0, h / 2f, w, h / 2f, p);
        }
    }

    private void sendSettings(boolean enabled) {
        Intent i = new Intent(this, PlaybackService.class);
        i.setAction(PlaybackService.ACTION_SET_EQ);
        i.putExtra(PlaybackService.EXTRA_EQ_ENABLED, enabled);
        i.putExtra(PlaybackService.EXTRA_EQ_BANDS, gains.clone());
        i.putExtra(PlaybackService.EXTRA_EQ_PREAMP, getSharedPreferences("ondaradio", MODE_PRIVATE).getFloat("eq_preamp", 0f)); /* Paso72 */
        startService(i);
    }

    private android.graphics.drawable.GradientDrawable roundRectBg(int color) { /* Paso72 */
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(16));
        return g;
    }

    private TextView text(String value, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextColor(Color.WHITE);
        t.setTextSize(size);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return t;
    }

    private Button button(String value) {
        Button b = new Button(this);
        b.setText(value);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setBackgroundColor(Color.rgb(45, 42, 62));
        return b;
    }

    private int dp(float value) {
        return (int)(value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static class VerticalBand extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int progress = 120;
        private final int max = 240;
        private OnProgressChanged listener;

        interface OnProgressChanged { void onChanged(float value); }

        VerticalBand(Activity activity) {
            super(activity);
            setFocusable(true);
        }

        void setProgress(int value) { progress = Math.max(0, Math.min(max, value)); invalidate(); }
        void setOnProgressChanged(OnProgressChanged l) { listener = l; }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            /* Paso72: slider estilo Poweramp (foto 1): riel fino, relleno verde hasta el centro, pastilla oscura con guion. */
            float cx = getWidth() / 2f;
            float top = dp(10), bottom = getHeight() - dp(10);
            float mid = (top + bottom) / 2f;
            float y = bottom - (progress / (float) max) * (bottom - top);

            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(2));
            paint.setColor(Color.rgb(120, 118, 112));
            c.drawLine(cx, top, cx, bottom, paint);
            paint.setStrokeWidth(dp(4));
            paint.setColor(Color.rgb(0, 230, 0));
            if (y < mid) c.drawLine(cx, y, cx, mid, paint); /* Paso72 fix */
            else if (y > mid) c.drawLine(cx, mid, cx, y, paint); /* Paso72 fix */
            float hw = getWidth() * 0.34f, hh = dp(26);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(46, 46, 46));
            android.graphics.RectF thumb = new android.graphics.RectF(cx - hw, y - hh, cx + hw, y + hh);
            c.drawRoundRect(thumb, hardwareRadius(), hardwareRadius(), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(Color.rgb(120, 118, 112));
            c.drawRoundRect(thumb, hardwareRadius(), hardwareRadius(), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(225, 220, 205));
            c.drawRect(cx - dp(7), y - dp(1.5f), cx + dp(7), y + dp(1.5f), paint);
        }
        private float hardwareRadius() { return (getWidth() * 0.34f); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE
                    || e.getAction() == MotionEvent.ACTION_UP) {
                float top = dp(10), bottom = getHeight() - dp(10);
                float fraction = 1f - Math.max(0f, Math.min(1f, (e.getY() - top) / Math.max(1f, bottom - top)));
                progress = Math.round(fraction * max);
                invalidate();
                if (listener != null) listener.onChanged(progress);
                return true;
            }
            return true;
        }

        private int dp(float value) {
            return (int)(value * getResources().getDisplayMetrics().density + 0.5f);
        }
    }
}
