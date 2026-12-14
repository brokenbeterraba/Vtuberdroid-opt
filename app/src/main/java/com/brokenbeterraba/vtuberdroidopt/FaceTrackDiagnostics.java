package com.brokenbeterraba.vtuberdroidopt;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Private foreground-only preview; frames are never saved or broadcast. */
public final class FaceTrackDiagnostics {
    private static final Object LOCK = new Object();
    private static boolean enabled;
    private static Bitmap frame;
    private static float[] points;
    private static int[] pointIndices;
    private static Map<String, Float> blendshapes = new HashMap<>();
    private static int rotation, sourceWidth, sourceHeight;
    private static String state = "Aguardando câmera";
    private static float yaw, pitch, roll;
    private static float leftEyeOpen = 1.0f, rightEyeOpen = 1.0f;
    private static long frameAtMs, resultAtMs;

    private FaceTrackDiagnostics() { }

    public static void setEnabled(boolean value) {
        synchronized (LOCK) {
            enabled = value;
            if (!value) {
                if (frame != null && !frame.isRecycled()) frame.recycle();
                frame = null;
                points = null;
                pointIndices = null;
                blendshapes.clear();
                leftEyeOpen = rightEyeOpen = 1.0f;
                state = "Diagnóstico pausado";
            } else {
                state = "Aguardando quadro da câmera";
            }
        }
    }

    public static void publishFrame(Bitmap source, int inputRotation) {
        if (source == null || source.isRecycled()) return;
        synchronized (LOCK) {
            if (!enabled) return;
            long now = android.os.SystemClock.elapsedRealtime();
            // The diagnostic preview is intentionally sampled at 5 FPS. Copying
            // every camera frame doubled bitmap memory traffic without improving
            // the 10 FPS diagnostic view.
            if (frameAtMs != 0L && now - frameAtMs < 200L) return;
            Bitmap copy;
            try { copy = source.copy(Bitmap.Config.ARGB_8888, false); }
            catch (Throwable ignored) { return; }
            if (frame != null && !frame.isRecycled()) frame.recycle();
            frame = copy;
            rotation = normalize(inputRotation);
            sourceWidth = source.getWidth();
            sourceHeight = source.getHeight();
            frameAtMs = now;
            state = "Quadro recebido; aguardando resultado";
        }
    }

    public static void publishNoFace(int inputRotation, int width, int height) {
        synchronized (LOCK) {
            if (!enabled) return;
            rotation = normalize(inputRotation);
            sourceWidth = width;
            sourceHeight = height;
            points = null;
            pointIndices = null;
            blendshapes.clear();
            leftEyeOpen = rightEyeOpen = 1.0f;
            resultAtMs = android.os.SystemClock.elapsedRealtime();
            state = "INFERÊNCIA CONCLUÍDA — NENHUM ROSTO";
        }
    }

    public static void publishFace(List<NormalizedLandmark> landmarks, int maxDisplayedPoints,
                                   Map<String, Float> values, int inputRotation,
                                   int width, int height, float headYaw, float headPitch, float headRoll,
                                   float eyeOpenLeft, float eyeOpenRight) {
        synchronized (LOCK) {
            if (!enabled) return;
            long now = android.os.SystemClock.elapsedRealtime();
            // Landmarks are computed every inference frame, but the preview only
            // needs 10 updates per second. Keep live tracking itself untouched.
            if (resultAtMs != 0L && now - resultAtMs < 100L) return;
            if (landmarks == null || landmarks.isEmpty()) {
                points = null;
                state = "INFERÊNCIA CONCLUÍDA — NENHUM ROSTO";
            } else {
                int[] selectedIndices = selectPointIndices(landmarks.size(), maxDisplayedPoints);
                float[] xy = new float[selectedIndices.length * 2];
                for (int i = 0; i < selectedIndices.length; i++) {
                    NormalizedLandmark landmark = landmarks.get(selectedIndices[i]);
                    xy[i * 2] = landmark.x();
                    xy[i * 2 + 1] = landmark.y();
                }
                points = xy;
                pointIndices = selectedIndices;
                state = "ROSTO DETECTADO — " + selectedIndices.length + "/" + landmarks.size() + " pontos";
            }
            blendshapes = values == null ? new HashMap<>() : new HashMap<>(values);
            rotation = normalize(inputRotation);
            sourceWidth = width;
            sourceHeight = height;
            yaw = headYaw;
            pitch = headPitch;
            roll = headRoll;
            leftEyeOpen = clamp01(eyeOpenLeft);
            rightEyeOpen = clamp01(eyeOpenRight);
            resultAtMs = now;
        }
    }

    public static void draw(Canvas canvas, int viewWidth, int viewHeight) {
        synchronized (LOCK) {
            canvas.drawColor(Color.rgb(12, 16, 24));
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            paint.setColor(Color.WHITE);
            paint.setTextSize(27);
            canvas.drawText("FaceTrack • entrada real do modelo", 20, 32, paint);
            paint.setTextSize(18);
            paint.setColor(Color.LTGRAY);
            canvas.drawText("Espelhado • rotação: " + rotation + "° • "
                    + sourceWidth + "×" + sourceHeight, 20, 58, paint);

            // Reserve a compact responsive footer. The preview always uses
            // fit-center scaling: full frame, no crop and no aspect distortion.
            float footerHeight = Math.min(172.0f, Math.max(132.0f, viewHeight * 0.38f));
            float previewTop = 72.0f;
            float previewBottom = Math.max(previewTop + 1.0f, viewHeight - footerHeight);
            float previewWidth = Math.max(1.0f, viewWidth - 32.0f);
            float previewHeight = Math.max(1.0f, previewBottom - previewTop);

            if (frame != null && !frame.isRecycled()) {
                int rotatedWidth = (rotation == 90 || rotation == 270)
                        ? frame.getHeight() : frame.getWidth();
                int rotatedHeight = (rotation == 90 || rotation == 270)
                        ? frame.getWidth() : frame.getHeight();
                float scale = Math.min(previewWidth / rotatedWidth,
                        previewHeight / rotatedHeight);
                float centerY = (previewTop + previewBottom) * 0.5f;
                float left = -frame.getWidth() * 0.5f;
                float top = -frame.getHeight() * 0.5f;
                canvas.save();
                canvas.translate(viewWidth * 0.5f, centerY);
                canvas.scale(-1.0f, 1.0f); // selfie mirror in screen coordinates
                canvas.rotate(rotation);
                canvas.scale(scale, scale);
                canvas.drawBitmap(frame, left, top, null);
                if (points != null) {
                    Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                    for (int i = 0; i + 1 < points.length; i += 2) {
                        int pointPosition = i / 2;
                        int index = pointIndices != null && pointPosition < pointIndices.length
                                ? pointIndices[pointPosition] : pointPosition;
                        dot.setColor(isEye(index) ? Color.YELLOW
                                : isMouth(index) ? Color.MAGENTA
                                : isNose(index) ? Color.GREEN : Color.CYAN);
                        canvas.drawCircle(left + points[i] * frame.getWidth(),
                                top + points[i + 1] * frame.getHeight(),
                                Math.max(1.5f, 2.0f / scale), dot);
                    }
                }
                canvas.restore();
            }

            float footerTop = viewHeight - footerHeight;
            paint.setTextSize(17);
            paint.setColor(points == null ? Color.rgb(255, 190, 80) : Color.rgb(110, 255, 160));
            canvas.drawText(state, 20, footerTop + 20, paint);
            paint.setTextSize(15);
            paint.setColor(Color.WHITE);
            canvas.drawText(String.format(java.util.Locale.US,
                    "Pose yaw %.1f°  pitch %.1f°  roll %.1f°", yaw, pitch, roll),
                    20, footerTop + 42, paint);

            canvas.drawText(String.format(java.util.Locale.US,
                    "Olhos abertos E/D: %.2f / %.2f", leftEyeOpen, rightEyeOpen),
                    20, footerTop + 66, paint);
            paint.setTextSize(13);
            canvas.drawText("Piscar bruto E/D: " + formatValue("eyeBlinkLeft") + " / "
                    + formatValue("eyeBlinkRight") + "  •  boca: " + formatValue("jawOpen"),
                    20, footerTop + 88, paint);
            canvas.drawText("Sorriso E/D: " + formatValue("mouthSmileLeft") + " / "
                    + formatValue("mouthSmileRight"), 20, footerTop + 110, paint);

            paint.setTextSize(13);
            paint.setColor(Color.LTGRAY);
            long now = android.os.SystemClock.elapsedRealtime();
            canvas.drawText("Quadro " + age(now, frameAtMs) + " • resultado "
                    + age(now, resultAtMs), 20, viewHeight - 5, paint);
        }
    }

    /**
     * Select a stable subset for the diagnostic canvas while always retaining
     * the eye, mouth and nose landmarks used to color the important regions.
     * MediaPipe itself still computes its fixed 478-point mesh.
     */
    private static int[] selectPointIndices(int total, int requested) {
        int target = Math.max(0, Math.min(total, requested));
        if (target >= total) {
            int[] all = new int[total];
            for (int i = 0; i < total; i++) all[i] = i;
            return all;
        }
        boolean[] selected = new boolean[total];
        int[] required = {
                33, 133, 362, 263, 385, 387, 373, 380, 160, 158, 153, 144,
                13, 14, 61, 291, 78, 308, 82, 312, 1, 4, 5, 6, 19, 94
        };
        int count = 0;
        for (int index : required) {
            if (index >= 0 && index < total && !selected[index] && count < target) {
                selected[index] = true;
                count++;
            }
        }
        int[] available = new int[Math.max(0, total - count)];
        int cursor = 0;
        for (int i = 0; i < total; i++) if (!selected[i]) available[cursor++] = i;
        int remaining = target - count;
        for (int i = 0; i < remaining; i++) {
            int slot = (int) (((long) (2 * i + 1) * available.length) / (2L * remaining));
            slot = Math.min(available.length - 1, Math.max(0, slot));
            selected[available[slot]] = true;
        }
        int[] result = new int[target];
        cursor = 0;
        for (int i = 0; i < total && cursor < result.length; i++) {
            if (selected[i]) result[cursor++] = i;
        }
        return result;
    }

    private static float clamp01(float value) {
        return Float.isFinite(value) ? Math.max(0.0f, Math.min(1.0f, value)) : 1.0f;
    }

    private static String formatValue(String key) {
        Float value = blendshapes.get(key);
        return value == null ? "—" : String.format(java.util.Locale.US, "%.2f", value);
    }

    private static String age(long now, long timestamp) {
        return timestamp == 0 ? "—" : (now - timestamp) + " ms";
    }

    private static int normalize(int degrees) {
        return ((degrees % 360) + 360) % 360;
    }

    private static boolean isEye(int i) {
        return i >= 33 && i <= 133 || i >= 362 && i <= 398
                || i >= 159 && i <= 161 || i >= 384 && i <= 386;
    }

    private static boolean isMouth(int i) {
        return i == 13 || i == 14 || i == 61 || i == 291
                || i == 78 || i == 308 || i == 82 || i == 312;
    }

    private static boolean isNose(int i) {
        return i == 1 || i == 4 || i == 5 || i == 6 || i == 19 || i == 94;
    }
}
