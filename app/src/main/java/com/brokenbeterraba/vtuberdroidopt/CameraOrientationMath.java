package com.brokenbeterraba.vtuberdroidopt;

/**
 * Pure coordinate helpers shared by Camera2 capture and unit tests.
 *
 * OrientationEventListener reports clockwise physical rotation. Display#getRotation
 * reports counter-clockwise display rotation, so the two formulas intentionally
 * use opposite signs.
 */
final class CameraOrientationMath {
    private CameraOrientationMath() { }

    static int normalizeDegrees(int degrees) {
        return ((degrees % 360) + 360) % 360;
    }

    static int quantizePhysicalOrientation(int degrees) {
        if (degrees < 0 || degrees >= 360) return -1;
        return (((normalizeDegrees(degrees) + 45) / 90) * 90) % 360;
    }

    static int circularDistance(int first, int second) {
        int distance = Math.abs(normalizeDegrees(first) - normalizeDegrees(second));
        return Math.min(distance, 360 - distance);
    }

    static int inputRotationFromPhysicalSensor(
            int sensorOrientation, int clockwiseDeviceOrientation, boolean frontFacing) {
        int deviceDelta = frontFacing
                ? clockwiseDeviceOrientation : -clockwiseDeviceOrientation;
        return normalizeDegrees(sensorOrientation + deviceDelta);
    }

    static int inputRotationFromDisplay(
            int sensorOrientation, int counterClockwiseDisplayRotation, boolean frontFacing) {
        int displayDelta = frontFacing
                ? -counterClockwiseDisplayRotation : counterClockwiseDisplayRotation;
        return normalizeDegrees(sensorOrientation + displayDelta);
    }
}
