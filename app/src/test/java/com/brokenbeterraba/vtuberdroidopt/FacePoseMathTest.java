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
