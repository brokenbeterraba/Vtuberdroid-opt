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
