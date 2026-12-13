package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.content.SharedPreferences;

public final class AppSettings {
    private static final String PREFS = "vtuberdroid_advanced";
    public static final String CAMERA_FACING = "camera_facing";
    public static final String APP_THEME = "app_theme";
    public static final String CAMERA_SIZE = "camera_size";
    public static final String CAMERA_FPS = "camera_fps";
    public static final String RENDER_FPS = "render_fps";
    public static final String PHYSICS_FPS = "physics_fps";
    public static final String TEXTURE_SIDE = "texture_side";
    public static final String TEXTURE_BUDGET = "texture_budget";
    public static final String SENSITIVITY_HEAD = "sensitivity_head";
    public static final String SENSITIVITY_PITCH = "sensitivity_pitch";
    public static final String SENSITIVITY_BLINK = "sensitivity_blink";
    public static final String SENSITIVITY_MOUTH = "sensitivity_mouth";
    public static final String SENSITIVITY_GAZE = "sensitivity_gaze";
    public static final String SENSITIVITY_EXPRESSION = "sensitivity_expression";
    public static final String SMOOTHING = "smoothing";
    public static final String RECENTER_PROFILE = "recenter_profile";
    public static final String AUTO_RECENTER_LOST = "auto_recenter_lost";
    public static final String HEAD_ROLL_ENABLED = "head_roll_enabled";
    public static final String LINK_BLINK_WHEN_TURNED = "link_blink_when_turned";
    public static final String EYE_GEOMETRY_CORRECTION = "eye_geometry_correction";
    public static final String BLINK_LINK_ANGLE = "blink_link_angle";
    public static final String CAMERA_ENABLED = "camera_enabled";
    public static final String MIC_ENABLED = "mic_enabled";
    public static final String MIC_LIPSYNC_SENSITIVITY = "mic_lipsync_sensitivity";
    public static final String MIC_NOISE_GATE = "mic_noise_gate";
    public static final String FACE_DETECTION_CONFIDENCE = "face_detection_confidence";
    public static final String FACE_PRESENCE_CONFIDENCE = "face_presence_confidence";
    public static final String FACE_TRACKING_CONFIDENCE = "face_tracking_confidence";

    private AppSettings() { }

    /**
     * The 0.20 stable FaceTrack restore defaults to the selfie camera once.
     * Preserve all other user preferences; the facing can still be changed in settings.
     */
    public static void migrateStable020CameraDefault(Context context) {
        SharedPreferences preferences = prefs(context);
        if (!preferences.getBoolean("facetrack_stable_020_camera_default_applied", false)) {
            preferences.edit()
                    .putString(CAMERA_FACING, "front")
                    .putInt(SENSITIVITY_BLINK, 100)
                    .putBoolean("facetrack_stable_020_camera_default_applied", true)
                    .apply();
        }
    }
    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    public static String string(Context c, String key, String fallback) {
        return prefs(c).getString(key, fallback);
    }
    public static int integer(Context c, String key, int fallback) {
        return prefs(c).getInt(key, fallback);
    }
    public static boolean bool(Context c, String key, boolean fallback) {
        return prefs(c).getBoolean(key, fallback);
    }
    public static int cameraWidth(Context c) {
        String[] parts = string(c, CAMERA_SIZE, "640x480").split("x");
        try { return Math.max(160, Integer.parseInt(parts[0])); }
        catch (Exception ignored) { return 320; }
    }
    public static int cameraHeight(Context c) {
        String[] parts = string(c, CAMERA_SIZE, "640x480").split("x");
        try { return Math.max(120, Integer.parseInt(parts[1])); }
        catch (Exception ignored) { return 240; }
    }
    private static int parseStringInt(Context c, String key, int fallback) {
        try { return Integer.parseInt(string(c, key, String.valueOf(fallback))); }
        catch (Exception ignored) { return fallback; }
    }
    public static int cameraFps(Context c) { return parseStringInt(c, CAMERA_FPS, 30); }
    public static int renderFps(Context c) { return parseStringInt(c, RENDER_FPS, 30); }
    public static int physicsFps(Context c) { return parseStringInt(c, PHYSICS_FPS, 30); }
    public static int textureSide(Context c) { return parseStringInt(c, TEXTURE_SIDE, 2048); }
    public static int textureBudget(Context c) { return Math.min(100, Math.max(16, parseStringInt(c, TEXTURE_BUDGET, 64))); }
    public static float headSensitivity(Context c) { return integer(c, SENSITIVITY_HEAD, 150) / 100.0f; }
    public static float pitchSensitivity(Context c) { return integer(c, SENSITIVITY_PITCH, 175) / 100.0f; }
    public static float blinkSensitivity(Context c) { return integer(c, SENSITIVITY_BLINK, 100) / 100.0f; }
    public static float mouthSensitivity(Context c) { return integer(c, SENSITIVITY_MOUTH, 150) / 100.0f; }
    public static float gazeSensitivity(Context c) { return integer(c, SENSITIVITY_GAZE, 135) / 100.0f; }
    public static float expressionSensitivity(Context c) { return integer(c, SENSITIVITY_EXPRESSION, 160) / 100.0f; }
    public static float smoothing(Context c) { return integer(c, SMOOTHING, 40) / 100.0f; }
    public static boolean linkBlinkWhenTurned(Context c) {
        return bool(c, LINK_BLINK_WHEN_TURNED, true);
    }
    public static float blinkLinkAngle(Context c) {
        return integer(c, BLINK_LINK_ANGLE, 28);
    }
    public static float faceDetectionConfidence(Context c) {
        return integer(c, FACE_DETECTION_CONFIDENCE, 40) / 100.0f;
    }
    public static float facePresenceConfidence(Context c) {
        return integer(c, FACE_PRESENCE_CONFIDENCE, 40) / 100.0f;
    }
    public static float faceTrackingConfidence(Context c) {
        return integer(c, FACE_TRACKING_CONFIDENCE, 35) / 100.0f;
    }
}
