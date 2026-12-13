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
        float blend = ownOcclusion * otherReliability;
        return ownValue + (otherValue - ownValue) * blend;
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
