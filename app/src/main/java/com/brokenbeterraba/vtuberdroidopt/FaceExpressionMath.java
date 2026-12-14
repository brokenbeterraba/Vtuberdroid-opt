package com.brokenbeterraba.vtuberdroidopt;

import java.util.Map;

/** Small, testable safeguards for expression signals affected by partial occlusion. */
final class FaceExpressionMath {
    private FaceExpressionMath() { }

    /**
     * Removes each eye's own relaxed-state blink score before converting it
     * to an eyelid-closure amount. This keeps naturally asymmetric eyelids
     * from being interpreted as a permanent wink.
     */
    static float normalizeBlinkScore(float rawScore, float neutralScore) {
        if (!finite(rawScore) || !finite(neutralScore)) return 0.0f;
        float raw = clamp(rawScore, 0.0f, 1.0f);
        float neutral = clamp(neutralScore, 0.0f, 1.0f);
        float deadZone = 0.02f;
        float headroom = Math.max(0.25f, 1.0f - neutral);
        return clamp((raw - neutral - deadZone) / headroom, 0.0f, 1.0f);
    }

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
                // One eye may naturally score higher than the other. Accept
                // that asymmetry as neutral, but reject frames where both eyes
                // are substantially closed (a blink or deliberate squint).
                && Math.max(score(blend, "eyeBlinkLeft"), score(blend, "eyeBlinkRight")) < 0.70f
                && (score(blend, "eyeBlinkLeft") + score(blend, "eyeBlinkRight")) * 0.5f < 0.30f;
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


    /**
     * Estimates jaw opening from the vertical gap between the upper/lower lip
     * center landmarks, normalized by mouth width. Coordinates are normalized
     * normalized to the original, unrotated input frame. MediaPipe maps the
     * result landmarks back to that coordinate system after applying
     * ImageProcessingOptions, so width/height must be the original Bitmap size
     * and must not be swapped for 90/270-degree processing rotation.
     *
     * This is a fallback signal, not a replacement for the model's jawOpen
     * blendshape. It allows mouth animation to continue when the optional
     * blendshape output is missing or temporarily unreliable.
     */
    static float mouthOpenFromLandmarks(
            float upperX, float upperY,
            float lowerX, float lowerY,
            float leftCornerX, float leftCornerY,
            float rightCornerX, float rightCornerY,
            int imageWidth, int imageHeight) {
        if (imageWidth <= 0 || imageHeight <= 0
                || !finite(upperX) || !finite(upperY)
                || !finite(lowerX) || !finite(lowerY)
                || !finite(leftCornerX) || !finite(leftCornerY)
                || !finite(rightCornerX) || !finite(rightCornerY)) {
            return 0.0f;
        }

        float gapX = (lowerX - upperX) * imageWidth;
        float gapY = (lowerY - upperY) * imageHeight;
        float widthX = (rightCornerX - leftCornerX) * imageWidth;
        float widthY = (rightCornerY - leftCornerY) * imageHeight;
        float lipGap = (float) Math.hypot(gapX, gapY);
        float mouthWidth = (float) Math.hypot(widthX, widthY);
        if (!finite(lipGap) || !finite(mouthWidth)
                || mouthWidth < Math.max(8.0f, imageWidth * 0.015f)) {
            return 0.0f;
        }

        float openingRatio = lipGap / mouthWidth;
        // Suppress the tiny residual gap of closed lips; reach full scale at
        // a clearly open jaw while preserving useful movement for speech.
        return clamp((openingRatio - 0.035f) / 0.22f, 0.0f, 1.0f);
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
