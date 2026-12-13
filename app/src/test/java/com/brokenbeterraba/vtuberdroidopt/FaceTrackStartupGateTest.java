package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class FaceTrackStartupGateTest {
    @Test public void waitsDuringInitialModelAndFirstInferenceWarmup() {
        assertTrue(FaceTrackStartupGate.shouldWaitForFirstInference(1000L, 1001L, 30000L));
        assertTrue(FaceTrackStartupGate.shouldWaitForFirstInference(1000L, 59000L, 60000L));
    }

    @Test public void allowsRecoveryAfterStartupGraceExpires() {
        assertFalse(FaceTrackStartupGate.shouldWaitForFirstInference(1000L, 61000L, 60000L));
    }

    @Test public void rejectsMissingOrInvalidStartupTimes() {
        assertFalse(FaceTrackStartupGate.shouldWaitForFirstInference(0L, 5000L, 30000L));
        assertFalse(FaceTrackStartupGate.shouldWaitForFirstInference(1000L, 500L, 30000L));
        assertFalse(FaceTrackStartupGate.shouldWaitForFirstInference(1000L, 5000L, 0L));
    }
}
