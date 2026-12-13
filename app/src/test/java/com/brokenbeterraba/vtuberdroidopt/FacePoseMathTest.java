package com.brokenbeterraba.vtuberdroidopt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public final class FacePoseMathTest {
    @Test public void decomposesIndependentYawPitchAndRoll() {
        FacePoseMath.Angles angles = FacePoseMath.fromColumnMajor(rotation(27.0, -19.0, 13.0));
        assertNotNull(angles);
        assertEquals(27.0, angles.yawDegrees, 0.01);
        assertEquals(-19.0, angles.pitchDegrees, 0.01);
        assertEquals(13.0, angles.rollDegrees, 0.01);
    }

    @Test public void purePitchDoesNotLeakIntoYawOrRoll() {
        FacePoseMath.Angles angles = FacePoseMath.fromColumnMajor(rotation(0.0, 34.0, 0.0));
        assertNotNull(angles);
        assertEquals(0.0, angles.yawDegrees, 0.01);
        assertEquals(34.0, angles.pitchDegrees, 0.01);
        assertEquals(0.0, angles.rollDegrees, 0.01);
    }

    @Test public void pureYawDoesNotLeakIntoPitchOrRoll() {
        FacePoseMath.Angles angles = FacePoseMath.fromColumnMajor(rotation(-42.0, 0.0, 0.0));
        assertNotNull(angles);
        assertEquals(-42.0, angles.yawDegrees, 0.01);
        assertEquals(0.0, angles.pitchDegrees, 0.01);
        assertEquals(0.0, angles.rollDegrees, 0.01);
    }

    @Test public void cameraRotationDoesNotLeakIntoHeadPoseAxes() {
        for (int cameraRotation : new int[] {90, 180, 270}) {
            float[] head = rotation(24.0, -17.0, 11.0);
            float[] sensorFrame = rotateObservedFrame(head, cameraRotation);
            FacePoseMath.Angles angles = FacePoseMath.fromColumnMajor(sensorFrame, cameraRotation);
            assertNotNull(angles);
            assertEquals(24.0, angles.yawDegrees, 0.02);
            assertEquals(-17.0, angles.pitchDegrees, 0.02);
            assertEquals(11.0, angles.rollDegrees, 0.02);
        }
    }

    @Test public void cameraRotationCompensationKeepsPurePitchOnPitchAxis() {
        float[] sensorFrame = rotateObservedFrame(rotation(0.0, 35.0, 0.0), 270);
        FacePoseMath.Angles angles = FacePoseMath.fromColumnMajor(sensorFrame, 270);
        assertNotNull(angles);
        assertEquals(0.0, angles.yawDegrees, 0.02);
        assertEquals(35.0, angles.pitchDegrees, 0.02);
        assertEquals(0.0, angles.rollDegrees, 0.02);
    }

    private static float[] rotateObservedFrame(float[] matrix, int degrees) {
        double angle = Math.toRadians(degrees);
        double c = Math.cos(angle), s = Math.sin(angle);
        float[] out = matrix.clone();
        // Left multiply Rz(degrees) * matrix, preserving column-major storage.
        for (int column = 0; column < 3; column++) {
            int base = column * 4;
            double x = matrix[base];
            double y = matrix[base + 1];
            out[base] = (float) (c * x - s * y);
            out[base + 1] = (float) (s * x + c * y);
        }
        return out;
    }

    @Test public void rejectsMissingOrNonFiniteMatrices() {
        assertNull(FacePoseMath.fromColumnMajor(null));
        assertNull(FacePoseMath.fromColumnMajor(new float[8]));
        float[] invalid = rotation(0.0, 0.0, 0.0);
        invalid[9] = Float.NaN;
        assertNull(FacePoseMath.fromColumnMajor(invalid));
    }

    private static float[] rotation(double yawDegrees, double pitchDegrees, double rollDegrees) {
        double y = Math.toRadians(yawDegrees);
        double p = Math.toRadians(pitchDegrees);
        double r = Math.toRadians(rollDegrees);
        double cy = Math.cos(y), sy = Math.sin(y);
        double cp = Math.cos(p), sp = Math.sin(p);
        double cr = Math.cos(r), sr = Math.sin(r);

        // R = Ry(yaw) * Rx(pitch) * Rz(roll)
        double r00 = sp * sr * sy + cr * cy;
        double r01 = sp * sy * cr - sr * cy;
        double r02 = sy * cp;
        double r10 = sr * cp;
        double r11 = cp * cr;
        double r12 = -sp;
        double r20 = sp * sr * cy - sy * cr;
        double r21 = sp * cr * cy + sr * sy;
        double r22 = cp * cy;

        float[] matrix = new float[16];
        // Flat column-major storage: matrix[column * 4 + row].
        matrix[0] = (float) r00;
        matrix[1] = (float) r10;
        matrix[2] = (float) r20;
        matrix[4] = (float) r01;
        matrix[5] = (float) r11;
        matrix[6] = (float) r21;
        matrix[8] = (float) r02;
        matrix[9] = (float) r12;
        matrix[10] = (float) r22;
        matrix[15] = 1.0f;
        return matrix;
    }
}
