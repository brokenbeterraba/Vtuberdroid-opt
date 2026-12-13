package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class CameraFrameGeometryTest {
    @Test public void selectsActiveArrayAspectBeforeRequestedAspect() {
        int[][] outputs = {
                {640, 480}, {1280, 720}, {1280, 960}, {1920, 1080}
        };
        // A 4:3 sensor should not switch to a cropped 16:9 stream merely because
        // the user picked a 720p-labelled pixel budget.
        assertArrayEquals(new int[] {1280, 960},
                CameraFrameGeometry.chooseStreamSize(outputs, 4000, 3000, 1280, 720));
    }

    @Test public void choosesClosestSupportedSizeWithinSensorAspect() {
        int[][] outputs = {{320, 240}, {640, 480}, {1280, 960}, {1920, 1080}};
        assertArrayEquals(new int[] {640, 480},
                CameraFrameGeometry.chooseStreamSize(outputs, 4000, 3000, 640, 480));
    }

    @Test public void streamMustMeetRequestedFrameDurationWhenMetadataExists() {
        assertEquals(true, CameraFrameGeometry.supportsFrameRate(33_333_333L, 30));
        assertEquals(false, CameraFrameGeometry.supportsFrameRate(33_333_333L, 60));
        assertEquals(true, CameraFrameGeometry.supportsFrameRate(0L, 60));
        assertEquals(true, CameraFrameGeometry.supportsFrameRate(33_333_333L, 0));
    }

    @Test public void downscalePreservesFullFrameForSixteenByNine() {
        assertArrayEquals(new int[] {480, 270},
                CameraFrameGeometry.fitWithin(1280, 720, 480, 360));
    }

    @Test public void downscalePreservesFullFrameForFourByThree() {
        assertArrayEquals(new int[] {480, 360},
                CameraFrameGeometry.fitWithin(1280, 960, 480, 360));
    }

    @Test public void fitWithinNeverUpscalesAndUsesEvenYuvDimensions() {
        assertArrayEquals(new int[] {320, 240},
                CameraFrameGeometry.fitWithin(320, 240, 640, 480));
        int[] result = CameraFrameGeometry.fitWithin(641, 481, 480, 360);
        assertEquals(0, result[0] & 1);
        assertEquals(0, result[1] & 1);
        assertEquals(478, result[0]);
        assertEquals(360, result[1]);
    }
}
