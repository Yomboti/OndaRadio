package com.ondaradio.app;

import android.app.Application;

/** Inicializa el diagnóstico antes de crear Activity o servicios. */
public final class OndaRadioApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashDiagnostics.initialize(this);
    }
}
