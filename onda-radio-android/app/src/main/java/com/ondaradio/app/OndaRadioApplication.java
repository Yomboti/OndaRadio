package com.ondaradio.app;

import android.app.Application;

/** Inicializa el diagnóstico antes de crear Activity o servicios. */
public final class OndaRadioApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashDiagnostics.initialize(this);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        CrashDiagnostics.record("application.onTrimMemory", "level=" + level);
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        CrashDiagnostics.record("application.onLowMemory", "low memory callback");
    }
}
