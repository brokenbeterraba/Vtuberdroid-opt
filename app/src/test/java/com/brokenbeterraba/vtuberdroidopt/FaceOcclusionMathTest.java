package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class FaceOcclusionMathTest {
    @Test public void borrowsOpennessFromVisibleEyeWhenOtherEyeIsOccluded() {
        float corrected = FaceOcclusionMath.borrowFromVisibleEye(0.05f, 0.95f, 0.30f, 0.95f);
        assertEquals(0.225f, corrected, 0.0001f);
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
        assertEquals(0.275f, corrected[0], 0.0001f);
        assertEquals(0.95f, corrected[1], 0.0001f);
    }

    @Test public void bilateralCorrectionPreservesIndependentWinksWhenBothVisible() {
        float[] corrected = FaceOcclusionMath.correctBilateralEyeOpenness(
                0.05f, 0.95f, 0.95f, 0.95f);
        assertEquals(0.05f, corrected[0], 0.0001f);
        assertEquals(0.95f, corrected[1], 0.0001f);
    }

    @Test public void turnedHeadLinkingMovesTowardAverageWithoutForcingBothEyesOpen() {
        float[] linked = FaceOcclusionMath.linkTowardAverage(0.275f, 0.95f, 1.0f);
        assertEquals(0.351875f, linked[0], 0.0001f);
        assertEquals(0.823125f, linked[1], 0.0001f);
        assertTrue(linked[0] > 0.275f);
        assertTrue(linked[1] < 0.95f);
        assertTrue(linked[0] < 0.95f);
        assertTrue(linked[1] > 0.275f);
    }

    @Test public void turnedHeadLinkingDoesNotChangeEyesAtZeroAmount() {
        float[] linked = FaceOcclusionMath.linkTowardAverage(0.1f, 0.9f, 0.0f);
        assertEquals(0.1f, linked[0], 0.0001f);
        assertEquals(0.9f, linked[1], 0.0001f);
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
