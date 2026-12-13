package com.brokenbeterraba.vtuberdroidopt;

/**
 * Pure helpers for selecting a real-time camera stream and scaling a frame
 * without changing its aspect ratio or field of view.
 *
 * The camera's active-array aspect ratio is the reference. A requested
 * processing preset is a pixel budget, not permission to crop the sensor.
 */
final class CameraFrameGeometry {
    private CameraFrameGeometry() { }

    static int[] chooseStreamSize(int[][] supportedSizes,
                                  int activeArrayWidth, int activeArrayHeight,
                                  int requestedWidth, int requestedHeight) {
        if (requestedWidth <= 0 || requestedHeight <= 0) {
            requestedWidth = 640;
            requestedHeight = 480;
        }
        if (supportedSizes == null || supportedSizes.length == 0) {
            return new int[] { requestedWidth, requestedHeight };
        }

        double targetAspect = activeArrayWidth > 0 && activeArrayHeight > 0
                ? (double) activeArrayWidth / activeArrayHeight
                : (double) requestedWidth / requestedHeight;
        double targetArea = (double) requestedWidth * requestedHeight;
        int[] best = null;
        double bestScore = Double.POSITIVE_INFINITY;

        for (int[] size : supportedSizes) {
            if (size == null || size.length < 2 || size[0] <= 0 || size[1] <= 0) continue;
            double aspect = (double) size[0] / size[1];
            double area = (double) size[0] * size[1];
            // Strongly prioritize matching the active sensor aspect. This avoids
            // selecting a 16:9 stream on a 4:3 sensor just because its pixel area
            // happens to match the user's requested preset.
            double aspectPenalty = Math.abs(Math.log(aspect / targetAspect));
            double areaPenalty = Math.abs(Math.log(area / targetArea));
            double score = aspectPenalty * 12.0 + areaPenalty;
            if (score < bestScore) {
                bestScore = score;
                best = new int[] { size[0], size[1] };
            }
        }
        return best == null ? new int[] { requestedWidth, requestedHeight } : best;
    }

    /** True when the advertised minimum frame duration can sustain the target FPS. */
    static boolean supportsFrameRate(long minimumFrameDurationNs, int requestedFps) {
        if (requestedFps <= 0 || minimumFrameDurationNs <= 0L) return true;
        long targetDurationNs = 1_000_000_000L / requestedFps;
        return minimumFrameDurationNs <= targetDurationNs;
    }

    /**
     * Fits an entire source frame inside the requested bounds. It never crops,
     * stretches, or upscales. Even output dimensions are used for YUV 4:2:0.
     */
    static int[] fitWithin(int sourceWidth, int sourceHeight,
                           int maxWidth, int maxHeight) {
        if (sourceWidth < 2 || sourceHeight < 2 || maxWidth < 2 || maxHeight < 2) {
            return new int[] { 0, 0 };
        }
        double scale = Math.min(1.0, Math.min(
                (double) maxWidth / sourceWidth,
                (double) maxHeight / sourceHeight));
        // Round to the nearest even YUV dimension, then clamp to both bounds
        // and source size. This avoids unnecessary loss of two pixels when the
        // ideal scaled size lies just below an even number.
        int width = (int) Math.round(sourceWidth * scale / 2.0) * 2;
        int height = (int) Math.round(sourceHeight * scale / 2.0) * 2;
        width = Math.min(width, Math.min(maxWidth & ~1, sourceWidth & ~1));
        height = Math.min(height, Math.min(maxHeight & ~1, sourceHeight & ~1));
        return new int[] { width, height };
    }
}
