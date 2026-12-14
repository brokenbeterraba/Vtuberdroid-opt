package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public final class CameraSizeMathTest {
    @Test public void keepsSmallCameraStreamsUnchanged() {
        assertSize(320, 240, CameraSizeMath.fitWithinTrackingLimit(320, 240));
        assertSize(160, 120, CameraSizeMath.fitWithinTrackingLimit(160, 120));
    }

    @Test public void capsLargeFourThreeAndSixteenNineStreamsWithoutDistortingAspect() {
        assertSize(640, 480, CameraSizeMath.fitWithinTrackingLimit(1920, 1440));
        assertSize(640, 360, CameraSizeMath.fitWithinTrackingLimit(3840, 2160));
        assertSize(640, 360, CameraSizeMath.fitWithinTrackingLimit(1280, 720));
    }

    @Test public void sourceLimitAcceptsPortraitAndLandscapeWithoutLargeFrames() {
        assertTrue(CameraSizeMath.isWithinSourceLimit(640, 480));
        assertTrue(CameraSizeMath.isWithinSourceLimit(480, 640));
        assertTrue(CameraSizeMath.isWithinSourceLimit(320, 240));
        assertFalse(CameraSizeMath.isWithinSourceLimit(1280, 720));
        assertFalse(CameraSizeMath.isWithinSourceLimit(720, 1280));
    }

    @Test public void doesNotUpscaleSmallOrExtremeAspectCameraStreams() {
        assertSize(100, 100, CameraSizeMath.fitWithinTrackingLimit(100, 100));
        assertSize(150, 480, CameraSizeMath.fitWithinTrackingLimit(200, 640));
    }

    @Test public void everyValidResultFitsTheInferenceBudget() {
        int[] fitted = CameraSizeMath.fitWithinTrackingLimit(4000, 3000);
        assertTrue(fitted[0] <= 640);
        assertTrue(fitted[1] <= 480);
    }

    @Test public void invalidSizesUseSafeMaximumInput() {
        assertSize(640, 480, CameraSizeMath.fitWithinTrackingLimit(0, 1080));
    }

    private static void assertSize(int width, int height, int[] actual) {
        assertEquals(width, actual[0]);
        assertEquals(height, actual[1]);
    }
}
