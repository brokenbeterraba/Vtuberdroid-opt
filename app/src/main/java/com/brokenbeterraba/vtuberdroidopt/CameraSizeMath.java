package com.brokenbeterraba.vtuberdroidopt;

/** Pure sizing helpers for the bounded Face Landmarker camera input. */
final class CameraSizeMath {
    static final int MAX_WIDTH = 640;
    static final int MAX_HEIGHT = 480;

    private CameraSizeMath() { }

    /** Camera2 may report a portrait-oriented output (for example 480x640).
     * Accept it when its long side fits 640 and its short side fits 480.
     */
    static boolean isWithinSourceLimit(int width, int height) {
        return width > 0 && height > 0
                && Math.max(width, height) <= MAX_WIDTH
                && Math.min(width, height) <= MAX_HEIGHT;
    }

    static int[] fitWithinTrackingLimit(int width, int height) {
        if (width <= 0 || height <= 0) return new int[]{MAX_WIDTH, MAX_HEIGHT};
        double scale = Math.min(1.0, Math.min(
                (double) MAX_WIDTH / width,
                (double) MAX_HEIGHT / height));
        // Never upscale a smaller camera stream: that costs memory without
        // adding facial detail, and the scale factor already preserves aspect.
        int fittedWidth = Math.max(1, (int) Math.round(width * scale));
        int fittedHeight = Math.max(1, (int) Math.round(height * scale));
        return new int[]{Math.min(MAX_WIDTH, fittedWidth), Math.min(MAX_HEIGHT, fittedHeight)};
    }
}
