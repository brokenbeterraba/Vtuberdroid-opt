package com.brokenbeterraba.vtuberdroidopt;

/**
 * Extracts independent Y-X-Z Euler angles from MediaPipe's flat column-major
 * canonical-to-observed 4x4 facial transformation matrix.
 *
 * MediaPipe reports the transform in the processed image's camera coordinate
 * frame. The camera frame itself rotates when ImageProcessingOptions rotates
 * the sensor image, so that Z rotation must be removed before mapping the face
 * to the device/avatar axes.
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

    /** Compatibility overload for matrices already expressed in upright coordinates. */
    static Angles fromColumnMajor(float[] matrix) {
        return fromColumnMajor(matrix, 0);
    }

    /**
     * @param matrix flat column-major MediaPipe 4x4 canonical-to-observed matrix
     * @param clockwiseInputRotationDegrees clockwise rotation passed to MediaPipe
     */
    static Angles fromColumnMajor(float[] matrix, int clockwiseInputRotationDegrees) {
        if (matrix == null || matrix.length < 16) return null;

        // Extract the 3x3 rotation block from column-major storage.
        double r00 = matrix[0], r10 = matrix[1], r20 = matrix[2];
        double r01 = matrix[4], r11 = matrix[5], r21 = matrix[6];
        double r02 = matrix[8], r12 = matrix[9], r22 = matrix[10];

        if (!finite(r00) || !finite(r10) || !finite(r20)
                || !finite(r01) || !finite(r11) || !finite(r21)
                || !finite(r02) || !finite(r12) || !finite(r22)) {
            return null;
        }

        // Remove the camera/image-frame Z rotation. This is a left multiply:
        // observed = cameraFrame * headPose, so headPose = inverse(cameraFrame)
        // * observed. Keeping it here (rather than as sign hacks on Euler values)
        // prevents pitch from leaking into yaw when the phone rotates.
        int normalizedRotation = ((clockwiseInputRotationDegrees % 360) + 360) % 360;
        if (normalizedRotation != 0) {
            // Camera rotations are quantized to right angles. Exact coefficients
            // avoid per-frame trigonometric work and remove tiny residual errors.
            double c, s;
            switch (normalizedRotation) {
                case 90:  c = 0.0;  s = -1.0; break;
                case 180: c = -1.0; s = 0.0;  break;
                case 270: c = 0.0;  s = 1.0;  break;
                default: {
                    // Keep compatibility with non-cardinal callers; camera
                    // sensor values normally arrive quantized to right angles.
                    double angle = Math.toRadians(-normalizedRotation);
                    c = Math.cos(angle);
                    s = Math.sin(angle);
                    break;
                }
            }

            double n00 = c * r00 - s * r10;
            double n01 = c * r01 - s * r11;
            double n02 = c * r02 - s * r12;
            double n10 = s * r00 + c * r10;
            double n11 = s * r01 + c * r11;
            double n12 = s * r02 + c * r12;

            r00 = n00; r01 = n01; r02 = n02;
            r10 = n10; r11 = n11; r12 = n12;
        }

        // Reject matrices that are not plausibly rotational. This avoids feeding
        // malformed/partially initialized transforms into the avatar as huge angles.
        double determinant =
                r00 * (r11 * r22 - r12 * r21)
              - r01 * (r10 * r22 - r12 * r20)
              + r02 * (r10 * r21 - r11 * r20);
        if (!finite(determinant) || determinant < 0.50 || determinant > 1.50) return null;

        double cosPitch = Math.hypot(r02, r22);
        double pitch = Math.atan2(-r12, cosPitch);
        double yaw;
        double roll;

        if (cosPitch > GIMBAL_EPSILON) {
            // For R = Ry(yaw) * Rx(pitch) * Rz(roll).
            yaw = Math.atan2(r02, r22);
            roll = Math.atan2(r10, r11);
        } else {
            // At |pitch| ~= 90 degrees yaw and roll are not separately observable.
            yaw = Math.atan2(-r20, r00);
            roll = 0.0;
        }

        float yawDegrees = (float) Math.toDegrees(yaw);
        float pitchDegrees = (float) Math.toDegrees(pitch);
        float rollDegrees = (float) Math.toDegrees(roll);
        if (!finite(yawDegrees) || !finite(pitchDegrees) || !finite(rollDegrees)) return null;
        return new Angles(yawDegrees, pitchDegrees, rollDegrees);
    }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private static boolean finite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }
}
