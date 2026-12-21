package com.ondaradio.app;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;

public final class SettingsActivity extends Activity {
    private TextView logView;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        CrashDiagnostics.record("settings.open", "diagnostics screen opened");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(16));
        root.setBackgroundColor(0xff0b0a14);

        TextView title = new TextView(this);
        title.setText("Diagnóstico y registros");
        title.setTextColor(0xfff2efff);
        title.setTextSize(22);
        title.setPadding(0, 0, 0, dp(10));
        root.addView(title);

        TextView description = new TextView(this);
        description.setText("Registro local persistente para investigar errores, cierres, reproducción, emisoras, metadatos y memoria. Se conservan los últimos registros y se filtran URLs y credenciales antes de guardarlos o compartirlos.");
        description.setTextColor(0xffc4c0d8);
        description.setTextSize(14);
        root.addView(description);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button refresh = new Button(this);
        refresh.setText("Actualizar");
        refresh.setOnClickListener(v -> refreshLog());
        actions.addView(refresh, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button share = new Button(this);
        share.setText("Compartir log");
        share.setOnClickListener(v -> shareLog());
        Button copy = new Button(this);
        copy.setText("Copiar log");
        copy.setOnClickListener(v -> copyLog());
        actions.addView(share, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        actions.addView(copy, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(actions);

        ScrollView scroll = new ScrollView(this);
        logView = new TextView(this);
        logView.setTextColor(0xffe5e2f0);
        logView.setTextSize(12);
        logView.setTextIsSelectable(true);
        logView.setPadding(dp(10), dp(10), dp(10), dp(10));
        logView.setBackgroundColor(0xff171522);
        scroll.addView(logView);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button back = new Button(this);
        back.setText("Volver");
        back.setOnClickListener(v -> finish());
        root.addView(back);
        setContentView(root);
        refreshLog();
    }

    private void refreshLog() {
        logView.setText(CrashDiagnostics.readRecent());
        CrashDiagnostics.record("diagnostics.view", "log viewed");
    }

    private void copyLog() {
        try {
            String text = CrashDiagnostics.readRecent();
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("OndaRadio log", text));
                Toast.makeText(this, "Log copiado al portapapeles", Toast.LENGTH_SHORT).show();
            }
            CrashDiagnostics.record("diagnostics.copy", "log copied to clipboard");
        } catch (Exception error) {
            CrashDiagnostics.recordException("diagnostics.copy.error", error);
            Toast.makeText(this, "No se pudo copiar el log", Toast.LENGTH_LONG).show();
        }
    }

    private void shareLog() {
        try {
            CrashDiagnostics.record("diagnostics.export", "share requested");
            File file = CrashDiagnostics.exportRecent(this);
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "OndaRadio - diagnóstico");
            send.putExtra(Intent.EXTRA_TEXT, "Registro de diagnóstico de OndaRadio. No contiene URLs completas ni credenciales.");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newUri(getContentResolver(), "OndaRadio diagnostics", uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, "Compartir diagnóstico"));
        } catch (Exception error) {
            CrashDiagnostics.recordException("diagnostics.export.error", error);
            Toast.makeText(this, "No se pudo preparar el registro", Toast.LENGTH_LONG).show();
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}

