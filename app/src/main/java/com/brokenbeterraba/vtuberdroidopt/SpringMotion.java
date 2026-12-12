package com.brokenbeterraba.vtuberdroidopt;

/**
 * Tiny allocation-free secondary-motion spring.
 * This is a damped oscillator for subtle avatar sway, not a Cubism
 * Physics3.json interpreter. It creates no objects during frame updates.
 */
final class SpringMotion {
    private float position;
    private float velocity;
    private static final float STIFFNESS = 105.0f;
    private static final float DAMPING = 20.0f;
    private static final float MAX_STEP = 1.0f / 120.0f;

    float step(float target, float elapsedSeconds) {
        float remaining = Math.max(0.0f, Math.min(elapsedSeconds, 0.08f));
        while (remaining > 0.0f) {
            float dt = Math.min(remaining, MAX_STEP);
            float acceleration = (target - position) * STIFFNESS - velocity * DAMPING;
            velocity += acceleration * dt;
            position += velocity * dt;
            remaining -= dt;
        }
        return position;
    }

    void reset() {
        position = 0.0f;
        velocity = 0.0f;
    }

    boolean isSettled() {
        return Math.abs(velocity) < 0.02f && Math.abs(position) < 0.03f;
    }
}
