package com.brokenbeterraba.vtuberdroidopt;

/**
 * Visibility-aware fallback for eye signals when hair, hands, or another object
 * partially occludes one eye. A negative visibility means the model did not
 * provide this optional signal; in that case the caller keeps the normal path.
 */
final class FaceOcclusionMath {
    private FaceOcclusionMath() { }

    static float borrowFromVisibleEye(float ownValue, float otherValue,
                                      float ownVisibility, float otherVisibility) {
        if (!validVisibility(ownVisibility) || !validVisibility(otherVisibility)) {
            return ownValue;
        }
        float ownOcclusion = clamp((0.65f - ownVisibility) / 0.45f, 0.0f, 1.0f);
        float otherReliability = clamp((otherVisibility - 0.45f) / 0.40f, 0.0f, 1.0f);
        // Do not copy the fully visible eye into the occluded eye. Perspective
        // and partial eyelid visibility can make the visible score unrepresentative;
        // a small bounded correction removes only the strongest one-sided spikes.
        float blend = ownOcclusion * otherReliability * 0.25f;
        return ownValue + (otherValue - ownValue) * blend;
    }


    /**
     * Corrects both eyes from the same immutable pair. This avoids order-dependent
     * borrowing where correcting the first eye changes the reference used by the second.
     */
    static float[] correctBilateralEyeOpenness(float leftOpen, float rightOpen,
                                               float leftVisibility, float rightVisibility) {
        float originalLeft = clamp(leftOpen, 0.0f, 1.0f);
        float originalRight = clamp(rightOpen, 0.0f, 1.0f);
        return new float[] {
                clamp(borrowFromVisibleEye(originalLeft, originalRight,
                        leftVisibility, rightVisibility), 0.0f, 1.0f),
                clamp(borrowFromVisibleEye(originalRight, originalLeft,
                        rightVisibility, leftVisibility), 0.0f, 1.0f)
        };
    }

    /**
     * Optional turned-head linking moves both eyes only partway toward their
     * average. It never forces the more-closed eye all the way to the more-open
     * eye, which previously produced a wide-eyed look on a single noisy frame.
     */
    static float[] linkTowardAverage(float leftOpen, float rightOpen, float amount) {
        float left = clamp(leftOpen, 0.0f, 1.0f);
        float right = clamp(rightOpen, 0.0f, 1.0f);
        float blend = clamp(amount, 0.0f, 1.0f) * 0.35f;
        float average = (left + right) * 0.5f;
        return new float[] {
                left + (average - left) * blend,
                right + (average - right) * blend
        };
    }

    static float visibilityWeightedAverage(float leftValue, float rightValue,
                                           float leftVisibility, float rightVisibility) {
        if (!validVisibility(leftVisibility) || !validVisibility(rightVisibility)) {
            return (leftValue + rightValue) * 0.5f;
        }
        float totalWeight = leftVisibility + rightVisibility;
        if (totalWeight < 0.10f) return (leftValue + rightValue) * 0.5f;
        return (leftValue * leftVisibility + rightValue * rightVisibility) / totalWeight;
    }

    private static boolean validVisibility(float value) {
        return Float.isFinite(value) && value >= 0.0f && value <= 1.0f;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
