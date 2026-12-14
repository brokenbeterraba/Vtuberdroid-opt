package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.content.SharedPreferences;

/** Persistence of the per-channel face tuning (kept apart from AppSettings). */
final class TuningSettings {
    static final int CHANNEL_COUNT = 14;

    /** Same order as FACE_CHANNEL_NAMES in engine/src/lib.rs. */
    static final String[] CHANNEL_LABELS = {
            "Cabeça — esquerda/direita (yaw)",
            "Cabeça — cima/baixo (pitch)",
            "Cabeça — inclinação lateral (roll)",
            "Olhar — esquerda/direita",
            "Olhar — cima/baixo",
            "Olho esquerdo — abertura",
            "Olho direito — abertura",
            "Boca — abertura",
            "Boca — formato (sorriso)",
            "Sobrancelha esquerda",
            "Sobrancelha direita",
            "Sorriso dos olhos (esquerdo)",
            "Sorriso dos olhos (direito)",
            "Bochechas",
    };

    private static final String PREFS = "vtuberdroid_tuning";

    private TuningSettings() { }

    /** Channels whose values are never negative, so a negative gain is meaningless. */
    static boolean hasNegativeSide(int channel) {
        return !(channel == 5 || channel == 6 || channel == 7 || channel == 13);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static ChannelTuning load(Context context, int channel) {
        SharedPreferences preferences = prefs(context);
        String key = "ch" + channel + "_";
        return new ChannelTuning(
                preferences.getInt(key + "pos", 100),
                preferences.getInt(key + "neg", 100),
                preferences.getInt(key + "dead", 0),
                preferences.getBoolean(key + "inv", false));
    }

    static void save(Context context, int channel, ChannelTuning tuning) {
        String key = "ch" + channel + "_";
        prefs(context).edit()
                .putInt(key + "pos", tuning.positivePercent)
                .putInt(key + "neg", tuning.negativePercent)
                .putInt(key + "dead", tuning.deadZonePercent)
                .putBoolean(key + "inv", tuning.invert)
                .apply();
    }

    static void resetAll(Context context) {
        prefs(context).edit().clear().apply();
    }
}
