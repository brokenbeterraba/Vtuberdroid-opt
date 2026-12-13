package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class CameraOrientationMathTest {
    @Test public void physicalOrientationQuantizesAllCardinalPositions() {
        assertEquals(0, CameraOrientationMath.quantizePhysicalOrientation(0));
        assertEquals(90, CameraOrientationMath.quantizePhysicalOrientation(90));
        assertEquals(180, CameraOrientationMath.quantizePhysicalOrientation(180));
        assertEquals(270, CameraOrientationMath.quantizePhysicalOrientation(270));
        assertEquals(0, CameraOrientationMath.quantizePhysicalOrientation(359));
        assertEquals(-1, CameraOrientationMath.quantizePhysicalOrientation(-1));
    }

    @Test public void physicalSensorRotationCorrectsLandscapeFramesOnly() {
        int frontSensor = 270;
        assertEquals(270, CameraOrientationMath.inputRotationFromPhysicalSensor(frontSensor, 0, true));
        assertEquals(180, CameraOrientationMath.inputRotationFromPhysicalSensor(frontSensor, 90, true));
        assertEquals(90, CameraOrientationMath.inputRotationFromPhysicalSensor(frontSensor, 180, true));
        assertEquals(0, CameraOrientationMath.inputRotationFromPhysicalSensor(frontSensor, 270, true));

        int rearSensor = 90;
        assertEquals(90, CameraOrientationMath.inputRotationFromPhysicalSensor(rearSensor, 0, false));
        assertEquals(180, CameraOrientationMath.inputRotationFromPhysicalSensor(rearSensor, 90, false));
        assertEquals(270, CameraOrientationMath.inputRotationFromPhysicalSensor(rearSensor, 180, false));
        assertEquals(0, CameraOrientationMath.inputRotationFromPhysicalSensor(rearSensor, 270, false));
    }

    @Test public void displayFallbackCorrectsLandscapeFramesOnly() {
        int frontSensor = 270;
        assertEquals(270, CameraOrientationMath.inputRotationFromDisplay(frontSensor, 0, true));
        assertEquals(0, CameraOrientationMath.inputRotationFromDisplay(frontSensor, 90, true));
        assertEquals(90, CameraOrientationMath.inputRotationFromDisplay(frontSensor, 180, true));
        assertEquals(180, CameraOrientationMath.inputRotationFromDisplay(frontSensor, 270, true));

        int rearSensor = 90;
        assertEquals(90, CameraOrientationMath.inputRotationFromDisplay(rearSensor, 0, false));
        assertEquals(0, CameraOrientationMath.inputRotationFromDisplay(rearSensor, 90, false));
        assertEquals(270, CameraOrientationMath.inputRotationFromDisplay(rearSensor, 180, false));
        assertEquals(180, CameraOrientationMath.inputRotationFromDisplay(rearSensor, 270, false));
    }

    @Test public void landscapeCorrectionAddsHalfTurnAndPortraitIsUnchanged() {
        assertEquals(180, CameraOrientationMath.correctLandscapeUpsideDown(0, 90));
        assertEquals(0, CameraOrientationMath.correctLandscapeUpsideDown(180, 270));
        assertEquals(90, CameraOrientationMath.correctLandscapeUpsideDown(90, 0));
        assertEquals(270, CameraOrientationMath.correctLandscapeUpsideDown(270, 180));
    }

    @Test public void circularDistanceHandlesTheZeroBoundary() {
        assertEquals(2, CameraOrientationMath.circularDistance(359, 1));
        assertEquals(180, CameraOrientationMath.circularDistance(0, 180));
    }
}
