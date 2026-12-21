package com.ondaradio.app;

import android.app.Application;
import android.content.ComponentCallbacks2;

public final class OndaRadioApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        CrashDiagnostics.initialize(this);
        CrashDiagnostics.record("application.onCreate", "process initialized");
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        CrashDiagnostics.record("application.onTrimMemory", "level=" + level);
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        CrashDiagnostics.record("application.onLowMemory", "callback received");
    }
}

