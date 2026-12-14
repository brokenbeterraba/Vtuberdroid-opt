package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.util.Log;

import java.io.File;

/**
 * Access to the engine's live tuning and per-model override exports. It loads
 * the native libraries itself (loading twice is harmless), so it works before
 * OverlayService starts and never needs OverlayService to change.
 */
public final class EngineTuning {
    static final String STATE_DIR_NAME = "engine-state";
    private static final String TAG = "EngineTuning";

    private static boolean loaded;
    private static boolean loadAttempted;

    private EngineTuning() { }

    static synchronized boolean ensureLoaded() {
        if (loaded) return true;
        if (loadAttempted) return false;
        loadAttempted = true;
        try {
            System.loadLibrary("vtuberdroid_engine");
            System.loadLibrary("vtuberdroid_bridge");
            loaded = true;
        } catch (Throwable error) {
            Log.w(TAG, "Native libraries are not available", error);
        }
        return loaded;
    }

    static File stateDirectory(Context context) {
        return new File(context.getFilesDir(), STATE_DIR_NAME);
    }

    /** Called once at process start: sets the state directory and re-applies saved tuning. */
    static void initialize(Context context) {
        try {
            if (!ensureLoaded()) return;
            nativeSetStateDirectory(stateDirectory(context).getAbsolutePath());
            applyChannels(context);
        } catch (Throwable error) {
            Log.w(TAG, "Could not initialize engine tuning", error);
        }
    }

    static void applyChannels(Context context) {
        for (int channel = 0; channel < TuningSettings.CHANNEL_COUNT; channel++) {
            setChannel(channel, TuningSettings.load(context, channel));
        }
    }

    static void setChannel(int channel, ChannelTuning tuning) {
        try {
            if (!ensureLoaded()) return;
            nativeSetChannelTuning(channel, tuning.positiveGain(), tuning.negativeGain(),
                    tuning.deadZone(), tuning.invert);
        } catch (Throwable error) {
            Log.w(TAG, "setChannel failed", error);
        }
    }

    static void setPartOpacity(String id, float value, boolean enabled) {
        try {
            if (ensureLoaded()) nativeSetPartOpacity(id, value, enabled);
        } catch (Throwable error) {
            Log.w(TAG, "setPartOpacity failed", error);
        }
    }

    static void setParameterOverride(String id, float value, boolean enabled) {
        try {
            if (ensureLoaded()) nativeSetParameterOverride(id, value, enabled);
        } catch (Throwable error) {
            Log.w(TAG, "setParameterOverride failed", error);
        }
    }

    static void clearOverrides() {
        try {
            if (ensureLoaded()) nativeClearOverrides();
        } catch (Throwable error) {
            Log.w(TAG, "clearOverrides failed", error);
        }
    }

    private static native void nativeSetStateDirectory(String path);
    private static native void nativeSetChannelTuning(int channel, float positiveGain,
            float negativeGain, float deadZone, boolean invert);
    private static native void nativeSetPartOpacity(String id, float value, boolean enabled);
    private static native void nativeSetParameterOverride(String id, float value, boolean enabled);
    private static native void nativeClearOverrides();
}
