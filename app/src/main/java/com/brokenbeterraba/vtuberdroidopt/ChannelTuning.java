package com.brokenbeterraba.vtuberdroidopt;

/**
 * Android-free description of how one face channel is tuned: separate gains
 * for positive and negative values, a dead zone and an inversion flag.
 * Percentages are stored as ints so they map directly onto SeekBars.
 */
public final class ChannelTuning {
    public static final int GAIN_MAX_PERCENT = 400;
    public static final int DEAD_ZONE_MAX_PERCENT = 50;

    public final int positivePercent;
    public final int negativePercent;
    public final int deadZonePercent;
    public final boolean invert;

    public ChannelTuning(int positivePercent, int negativePercent, int deadZonePercent, boolean invert) {
        this.positivePercent = clamp(positivePercent, 0, GAIN_MAX_PERCENT);
        this.negativePercent = clamp(negativePercent, 0, GAIN_MAX_PERCENT);
        this.deadZonePercent = clamp(deadZonePercent, 0, DEAD_ZONE_MAX_PERCENT);
        this.invert = invert;
    }

    public static ChannelTuning defaults() {
        return new ChannelTuning(100, 100, 0, false);
    }

    public float positiveGain() { return positivePercent / 100f; }
    public float negativeGain() { return negativePercent / 100f; }
    public float deadZone() { return deadZonePercent / 100f; }

    public boolean isDefault() {
        return positivePercent == 100 && negativePercent == 100 && deadZonePercent == 0 && !invert;
    }

    public ChannelTuning withPositive(int percent) {
        return new ChannelTuning(percent, negativePercent, deadZonePercent, invert);
    }

    public ChannelTuning withNegative(int percent) {
        return new ChannelTuning(positivePercent, percent, deadZonePercent, invert);
    }

    public ChannelTuning withDeadZone(int percent) {
        return new ChannelTuning(positivePercent, negativePercent, percent, invert);
    }

    public ChannelTuning withInvert(boolean value) {
        return new ChannelTuning(positivePercent, negativePercent, deadZonePercent, value);
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
