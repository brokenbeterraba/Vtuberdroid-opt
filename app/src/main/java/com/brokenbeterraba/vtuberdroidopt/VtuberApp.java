package com.brokenbeterraba.vtuberdroidopt;

import android.app.Application;

/** Prepares the engine's state directory and saved tuning before any screen or service runs. */
public final class VtuberApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        EngineTuning.initialize(this);
    }
}
