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
    private static final String[] LABELS = {"31","62","125","250","500","1k","2k","4k","8k","16k"};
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
    // El primer evento del Spinner solo refleja el estado inicial; no debe
    // reemplazar las bandas personalizadas que acabamos de cargar de preferencias.
    private boolean skipInitialPresetCallback = true;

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
        root.setBackgroundColor(Color.rgb(11, 10, 20));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("‹");
        back.setTextSize(28);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text("Ecualizador", 22, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
        titleLp.leftMargin = dp(8);
        header.addView(title, titleLp);
        root.addView(header);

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

        Spinner preset = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, PRESETS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        preset.setAdapter(adapter);
        // "Personalizado" representa los valores cargados; no aplicar Plano al abrir.
        preset.setSelection(0, false);
        preset.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (skipInitialPresetCallback) {
                    skipInitialPresetCallback = false;
                    return;
                }
                if (updatingPreset) return;
                System.arraycopy(PRESET_GAINS[pos], 0, gains, 0, gains.length);
                refreshGainLabels();
                sendSettings(enabledSwitch.isChecked());
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        LinearLayout.LayoutParams presetLp = new LinearLayout.LayoutParams(-1, dp(48));
        presetLp.topMargin = dp(12);
        root.addView(preset, presetLp);

        LinearLayout bands = new LinearLayout(this);
        bands.setOrientation(LinearLayout.HORIZONTAL);
        bands.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bandsLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        bandsLp.topMargin = dp(18);
        bandsLp.bottomMargin = dp(12);
        root.addView(bands, bandsLp);

        for (int i = 0; i < gains.length; i++) {
            final int index = i;
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView freq = text(LABELS[i], 11, true);
            freq.setGravity(Gravity.CENTER);
            col.addView(freq, new LinearLayout.LayoutParams(-1, dp(24)));

            VerticalBand slider = new VerticalBand(this);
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

            gainLabels[i] = text(String.format(java.util.Locale.US, "%.1f", gains[i]), 10, false);
            gainLabels[i].setGravity(Gravity.CENTER);
            col.addView(gainLabels[i], new LinearLayout.LayoutParams(-1, dp(24)));

            bands.addView(col, new LinearLayout.LayoutParams(0, -1, 1f));
        }

        TextView scale = text("+12 dB                         0 dB                         -12 dB", 11, false);
        scale.setTextColor(Color.rgb(145,145,165));
        scale.setGravity(Gravity.CENTER);
        root.addView(scale);

        Button parametric = button("EQ paramétrico avanzado · Freq / Gain / Q");
        parametric.setOnClickListener(v ->
                startActivity(new Intent(this, ParametricEqActivity.class)));
        LinearLayout.LayoutParams paramLp = new LinearLayout.LayoutParams(-1, dp(48));
        paramLp.topMargin = dp(8);
        root.addView(parametric, paramLp);

        Button reset = button("Restablecer ecualizador");
        reset.setOnClickListener(v -> {
            System.arraycopy(PRESET_GAINS[1], 0, gains, 0, gains.length);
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

    private void sendSettings(boolean enabled) {
        Intent i = new Intent(this, PlaybackService.class);
        i.setAction(PlaybackService.ACTION_SET_EQ);
        i.putExtra(PlaybackService.EXTRA_EQ_ENABLED, enabled);
        i.putExtra(PlaybackService.EXTRA_EQ_BANDS, gains.clone());
        startService(i);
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
            float cx = getWidth() / 2f;
            float top = dp(10), bottom = getHeight() - dp(10);
            float mid = (top + bottom) / 2f;
            float y = bottom - (progress / (float) max) * (bottom - top);

            paint.setStrokeWidth(dp(3));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Color.rgb(65, 62, 82));
            c.drawLine(cx, top, cx, bottom, paint);
            paint.setColor(Color.rgb(155, 105, 255));
            c.drawLine(cx, mid, cx, y, paint);
            paint.setColor(Color.rgb(225, 215, 255));
            c.drawCircle(cx, y, dp(8), paint);
            paint.setColor(Color.rgb(105, 100, 125));
            c.drawCircle(cx, mid, dp(3), paint);
        }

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
