package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class FaceOcclusionMathTest {
    @Test public void borrowsOpennessFromVisibleEyeWhenOtherEyeIsOccluded() {
        float corrected = FaceOcclusionMath.borrowFromVisibleEye(0.05f, 0.95f, 0.30f, 0.95f);
        assertEquals(0.75f, corrected, 0.0001f);
    }

    @Test public void preservesIndependentWinkWhenBothEyesAreVisible() {
        float corrected = FaceOcclusionMath.borrowFromVisibleEye(0.05f, 0.95f, 0.95f, 0.95f);
        assertEquals(0.05f, corrected, 0.0001f);
    }

    @Test public void leavesBehaviorUnchangedWhenVisibilityIsNotProvided() {
        float corrected = FaceOcclusionMath.borrowFromVisibleEye(0.15f, 0.85f, -1.0f, -1.0f);
        assertEquals(0.15f, corrected, 0.0001f);
    }

    @Test public void bilateralCorrectionUsesOriginalPairForBothEyes() {
        float[] corrected = FaceOcclusionMath.correctBilateralEyeOpenness(
                0.05f, 0.95f, 0.30f, 0.95f);
        assertEquals(0.75f, corrected[0], 0.0001f);
        assertEquals(0.95f, corrected[1], 0.0001f);
    }

    @Test public void bilateralCorrectionPreservesIndependentWinksWhenBothVisible() {
        float[] corrected = FaceOcclusionMath.correctBilateralEyeOpenness(
                0.05f, 0.95f, 0.95f, 0.95f);
        assertEquals(0.05f, corrected[0], 0.0001f);
        assertEquals(0.95f, corrected[1], 0.0001f);
    }

    @Test public void gazeFollowsTheMoreVisibleEye() {
        float gaze = FaceOcclusionMath.visibilityWeightedAverage(-0.8f, 0.6f, 0.1f, 0.9f);
        assertEquals(0.46f, gaze, 0.0001f);
    }

    @Test public void equalVisibilityKeepsSymmetricAverage() {
        float gaze = FaceOcclusionMath.visibilityWeightedAverage(-0.6f, 0.8f, 0.75f, 0.75f);
        assertEquals(0.1f, gaze, 0.0001f);
    }
}
