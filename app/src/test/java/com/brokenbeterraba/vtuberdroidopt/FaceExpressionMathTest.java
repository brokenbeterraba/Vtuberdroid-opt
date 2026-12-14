package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public final class FaceExpressionMathTest {
    @Test public void neutralCalibrationIgnoresHiddenOrUnreliableBrowSignals() {
        Map<String, Float> blend = new HashMap<>();
        blend.put("jawOpen", 0.02f);
        blend.put("mouthFunnel", 0.01f);
        blend.put("mouthSmileLeft", 0.03f);
        blend.put("mouthSmileRight", 0.02f);
        blend.put("mouthFrownLeft", 0.01f);
        blend.put("mouthFrownRight", 0.01f);
        blend.put("mouthPucker", 0.02f);
        blend.put("eyeBlinkLeft", 0.02f);
        blend.put("eyeBlinkRight", 0.03f);
        blend.put("browDownLeft", 0.99f); // fringe/model ambiguity must not block calibration
        blend.put("browOuterUpRight", 0.95f);
        assertTrue(FaceExpressionMath.isNeutralCalibrationFrame(blend));
    }

    @Test public void expressiveFramesDoNotPolluteNeutralBaseline() {
        Map<String, Float> blend = new HashMap<>();
        blend.put("jawOpen", 0.7f);
        assertFalse(FaceExpressionMath.isNeutralCalibrationFrame(blend));
        blend.put("jawOpen", 0.0f);
        blend.put("mouthSmileLeft", 0.8f);
        assertFalse(FaceExpressionMath.isNeutralCalibrationFrame(blend));
        blend.put("mouthSmileLeft", 0.0f);
        blend.put("eyeBlinkRight", 0.9f);
        assertFalse(FaceExpressionMath.isNeutralCalibrationFrame(blend));
    }


    @Test public void neutralCalibrationAllowsOneNaturallyAsymmetricEye() {
        Map<String, Float> blend = new HashMap<>();
        blend.put("jawOpen", 0.02f);
        blend.put("mouthFunnel", 0.01f);
        blend.put("mouthSmileLeft", 0.03f);
        blend.put("mouthSmileRight", 0.02f);
        blend.put("mouthFrownLeft", 0.01f);
        blend.put("mouthFrownRight", 0.01f);
        blend.put("mouthPucker", 0.02f);
        blend.put("eyeBlinkLeft", 0.50f);
        blend.put("eyeBlinkRight", 0.08f);
        assertTrue(FaceExpressionMath.isNeutralCalibrationFrame(blend));
    }

    @Test public void perEyeBlinkNormalizationRemovesDifferentNeutralOffsets() {
        float leftOpen = FaceExpressionMath.normalizeBlinkScore(0.32f, 0.30f);
        float rightOpen = FaceExpressionMath.normalizeBlinkScore(0.08f, 0.08f);
        assertEquals(0.0f, leftOpen, 0.0001f);
        assertEquals(0.0f, rightOpen, 0.0001f);

        float leftClosed = FaceExpressionMath.normalizeBlinkScore(0.98f, 0.30f);
        float rightClosed = FaceExpressionMath.normalizeBlinkScore(0.98f, 0.08f);
        assertTrue(leftClosed > 0.90f);
        assertTrue(rightClosed > 0.90f);
        assertEquals(leftClosed, rightClosed, 0.08f);
    }

    @Test public void perEyeBlinkNormalizationRejectsInvalidValuesAndClamps() {
        assertEquals(0.0f, FaceExpressionMath.normalizeBlinkScore(Float.NaN, 0.1f), 0.0001f);
        assertEquals(0.0f, FaceExpressionMath.normalizeBlinkScore(0.1f, Float.NaN), 0.0001f);
        assertEquals(0.0f, FaceExpressionMath.normalizeBlinkScore(-1.0f, 0.0f), 0.0001f);
        assertEquals(0.98f, FaceExpressionMath.normalizeBlinkScore(2.0f, 0.0f), 0.0001f);
    }

    @Test public void mouthOpeningUsesLipGapAndIgnoresClosedMouthNoise() {
        float closed = FaceExpressionMath.mouthOpenFromLandmarks(
                0.50f, 190f / 360f,
                0.50f, 192f / 360f,
                205f / 480f, 196f / 360f,
                275f / 480f, 196f / 360f,
                480, 360);
        float open = FaceExpressionMath.mouthOpenFromLandmarks(
                0.50f, 190f / 360f,
                0.50f, 202f / 360f,
                205f / 480f, 196f / 360f,
                275f / 480f, 196f / 360f,
                480, 360);
        assertEquals(0.0f, closed, 0.0001f);
        assertTrue(open > 0.0f);
    }

    @Test public void mouthOpeningUsesOriginalInputDimensionsForAnyProcessingRotation() {
        // The output points are mapped back to the original input-frame
        // coordinates by MediaPipe, so a 90-degree processing rotation does
        // not change either the coordinates or the dimensions used here.
        float zeroDegrees = FaceExpressionMath.mouthOpenFromLandmarks(
                240f / 480f, 190f / 360f,
                240f / 480f, 202f / 360f,
                205f / 480f, 196f / 360f,
                275f / 480f, 196f / 360f,
                480, 360);
        float ninetyDegrees = FaceExpressionMath.mouthOpenFromLandmarks(
                240f / 480f, 190f / 360f,
                240f / 480f, 202f / 360f,
                205f / 480f, 196f / 360f,
                275f / 480f, 196f / 360f,
                480, 360);
        assertEquals(zeroDegrees, ninetyDegrees, 0.0001f);

        // Swapping dimensions only because metadata says 90 degrees would
        // distort pixel distances and therefore changes the derived mouth ratio.
        float wronglySwapped = FaceExpressionMath.mouthOpenFromLandmarks(
                240f / 480f, 190f / 360f,
                240f / 480f, 202f / 360f,
                205f / 480f, 196f / 360f,
                275f / 480f, 196f / 360f,
                360, 480);
        assertTrue(Math.abs(zeroDegrees - wronglySwapped) > 0.01f);
    }

    @Test public void mouthOpeningRejectsInvalidImageDimensionsAndValues() {
        assertEquals(0.0f, FaceExpressionMath.mouthOpenFromLandmarks(
                0.5f, 0.5f, 0.5f, 0.8f,
                0.3f, 0.6f, 0.7f, 0.6f, 0, 480), 0.0001f);
        assertEquals(0.0f, FaceExpressionMath.mouthOpenFromLandmarks(
                Float.NaN, 0.5f, 0.5f, 0.8f,
                0.3f, 0.6f, 0.7f, 0.6f, 480, 360), 0.0001f);
    }

    @Test public void bilateralStabilizationKeepsAsymmetryButDampensOneSidedSpike() {
        float[] result = FaceExpressionMath.stabilizeBilateral(1.0f, 0.0f);
        assertEquals(0.8f, result[0], 0.0001f);
        assertEquals(0.2f, result[1], 0.0001f);
    }

    @Test public void bilateralStabilizationClampsAndRejectsNonFiniteValues() {
        float[] clamped = FaceExpressionMath.stabilizeBilateral(2.0f, -2.0f);
        assertEquals(0.6f, clamped[0], 0.0001f);
        assertEquals(-0.6f, clamped[1], 0.0001f);
        float[] invalid = FaceExpressionMath.stabilizeBilateral(Float.NaN, 0.5f);
        assertEquals(0.0f, invalid[0], 0.0001f);
        assertEquals(0.0f, invalid[1], 0.0001f);
    }
}
