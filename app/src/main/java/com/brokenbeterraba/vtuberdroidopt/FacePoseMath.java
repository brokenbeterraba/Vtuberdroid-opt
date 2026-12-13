package com.brokenbeterraba.vtuberdroidopt;

/**
 * Extracts independent Y-X-Z Euler angles from MediaPipe's flat column-major
 * canonical-to-observed 4x4 facial transformation matrix.
 */
final class FacePoseMath {
    private static final double GIMBAL_EPSILON = 1.0e-5;

    static final class Angles {
        final float yawDegrees;
        final float pitchDegrees;
        final float rollDegrees;

        Angles(float yawDegrees, float pitchDegrees, float rollDegrees) {
            this.yawDegrees = yawDegrees;
            this.pitchDegrees = pitchDegrees;
            this.rollDegrees = rollDegrees;
        }
    }

    private FacePoseMath() { }

    static Angles fromColumnMajor(float[] matrix) {
        if (matrix == null || matrix.length < 16) return null;

        // Row/column values from a flattened column-major 4x4 matrix.
        float r00 = matrix[0];
        float r10 = matrix[1];
        float r11 = matrix[5];
        float r20 = matrix[2];
        float r02 = matrix[8];
        float r12 = matrix[9];
        float r22 = matrix[10];

        if (!finite(r00) || !finite(r10) || !finite(r11)
                || !finite(r20) || !finite(r02) || !finite(r12) || !finite(r22)) {
            return null;
        }

        double cosPitch = Math.hypot(r02, r22);
        double pitch = Math.atan2(-r12, cosPitch);
        double yaw;
        double roll;

        if (cosPitch > GIMBAL_EPSILON) {
            // For R = Ry(yaw) * Rx(pitch) * Rz(roll), these pairs cancel
            // the common cos(pitch) term and keep all three axes independent.
            yaw = Math.atan2(r02, r22);
            roll = Math.atan2(r10, r11);
        } else {
            // At |pitch| ~= 90 degrees yaw and roll are not separately observable.
            // Hold roll at zero and use the remaining stable matrix terms for yaw.
            yaw = Math.atan2(-r20, r00);
            roll = 0.0;
        }

        float yawDegrees = (float) Math.toDegrees(yaw);
        float pitchDegrees = (float) Math.toDegrees(pitch);
        float rollDegrees = (float) Math.toDegrees(roll);
        if (!finite(yawDegrees) || !finite(pitchDegrees) || !finite(rollDegrees)) {
            return null;
        }
        return new Angles(yawDegrees, pitchDegrees, rollDegrees);
    }

    private static boolean finite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }
}
