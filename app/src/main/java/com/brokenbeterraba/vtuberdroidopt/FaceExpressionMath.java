package com.brokenbeterraba.vtuberdroidopt;

import java.util.Map;

/** Small, testable safeguards for expression signals affected by partial occlusion. */
final class FaceExpressionMath {
    private FaceExpressionMath() { }

    /**
     * Only learn a neutral baseline from frames that look plausibly relaxed.
     * Brows are deliberately excluded: bangs may hide them and distort their
     * predicted blendshapes during the initial calibration window.
     */
    static boolean isNeutralCalibrationFrame(Map<String, Float> blend) {
        if (blend == null) return false;
        return score(blend, "jawOpen") < 0.18f
                && score(blend, "mouthFunnel") < 0.18f
                && Math.max(score(blend, "mouthSmileLeft"), score(blend, "mouthSmileRight")) < 0.25f
                && Math.max(score(blend, "mouthFrownLeft"), score(blend, "mouthFrownRight")) < 0.25f
                && score(blend, "mouthPucker") < 0.25f
                && Math.max(score(blend, "eyeBlinkLeft"), score(blend, "eyeBlinkRight")) < 0.35f;
    }

    /**
     * Retains 80% of each side's own estimate and borrows 20% of the other
     * side. This reduces asymmetric inference spikes while preserving winks
     * and intentional asymmetric expressions.
     */
    static float[] stabilizeBilateral(float left, float right) {
        if (!finite(left) || !finite(right)) return new float[] {0.0f, 0.0f};
        left = clamp(left, -1.0f, 1.0f);
        right = clamp(right, -1.0f, 1.0f);
        return new float[] {
                clamp(left * 0.80f + right * 0.20f, -1.0f, 1.0f),
                clamp(right * 0.80f + left * 0.20f, -1.0f, 1.0f)
        };
    }

    private static float score(Map<String, Float> blend, String name) {
        Float value = blend.get(name);
        return value == null || !finite(value) ? 0.0f : clamp(value, 0.0f, 1.0f);
    }

    private static boolean finite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
