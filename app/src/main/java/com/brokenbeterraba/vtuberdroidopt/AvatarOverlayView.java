package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import java.io.File;

/** Low-cost Canvas avatar placeholder until the Cubism renderer is integrated. */
final class AvatarOverlayView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final SpringMotion spring = new SpringMotion();
    private Bitmap bitmap;
    private float voiceLevel;
    private float scale = 1.0f;
    private long lastFrameNanos;

    AvatarOverlayView(Context context) {
        super(context);
        setWillNotDraw(false);
        paint.setFilterBitmap(true);
        paint.setDither(true);
    }

    void setModelPath(String path) {
        recycleBitmap();
        if (path != null && path.toLowerCase().endsWith(".png")) {
            File file = new File(path);
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), probe);
            int sample = 1;
            int largest = Math.max(probe.outWidth, probe.outHeight);
            while (largest > 0 && largest / sample > 512) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        }
        spring.reset();
        invalidate();
    }

    void setVoiceLevel(float level) {
        voiceLevel = Math.max(0.0f, Math.min(1.0f, level));
        if (voiceLevel > 0.025f) invalidate();
    }

    void setScale(float value) {
        scale = Math.max(0.5f, Math.min(2.0f, value));
        invalidate();
    }

    private void recycleBitmap() {
        if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        bitmap = null;
    }

    @Override
    protected void onDetachedFromWindow() {
        recycleBitmap();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 1.0f / 24.0f
                : (now - lastFrameNanos) / 1_000_000_000.0f;
        lastFrameNanos = now;
        float targetTilt = voiceLevel > 0.04f ? (voiceLevel - 0.04f) * 7.0f : 0.0f;
        float tilt = spring.step(targetTilt, dt);

        float cx = getWidth() * 0.5f;
        float cy = getHeight() * 0.5f;
        canvas.save();
        canvas.rotate(tilt, cx, cy);
        canvas.scale(scale, scale, cx, cy);

        if (bitmap != null && !bitmap.isRecycled()) {
            float maxW = getWidth() * 0.92f;
            float maxH = getHeight() * 0.92f;
            float ratio = Math.min(maxW / bitmap.getWidth(), maxH / bitmap.getHeight());
            float w = bitmap.getWidth() * ratio;
            float h = bitmap.getHeight() * ratio;
            bounds.set(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f);
            canvas.drawBitmap(bitmap, null, bounds, paint);
        } else {
            drawFallbackAvatar(canvas, cx, cy);
        }
        canvas.restore();

        if (voiceLevel > 0.04f || !spring.isSettled()) {
            postInvalidateDelayed(41L); // 24 FPS ceiling; no idle render loop.
        } else {
            voiceLevel *= 0.72f;
            if (voiceLevel > 0.025f) postInvalidateDelayed(41L);
        }
    }

    private void drawFallbackAvatar(Canvas canvas, float cx, float cy) {
        float unit = Math.min(getWidth(), getHeight()) * 0.36f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(45, 38, 56));
        canvas.drawRoundRect(cx - unit * 0.72f, cy - unit * 0.92f,
                cx + unit * 0.72f, cy + unit * 0.95f, unit * 0.48f, unit * 0.48f, paint);
        paint.setColor(Color.rgb(245, 194, 180));
        canvas.drawCircle(cx, cy - unit * 0.15f, unit * 0.55f, paint);
        paint.setColor(Color.rgb(56, 42, 63));
        canvas.drawOval(cx - unit * 0.62f, cy - unit * 0.78f,
                cx + unit * 0.62f, cy - unit * 0.05f, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(cx - unit * 0.19f, cy - unit * 0.15f, unit * 0.075f, paint);
        canvas.drawCircle(cx + unit * 0.19f, cy - unit * 0.15f, unit * 0.075f, paint);
        paint.setColor(Color.rgb(125, 54, 83));
        paint.setStrokeWidth(Math.max(2.0f, unit * 0.035f));
        paint.setStyle(Paint.Style.STROKE);
        float mouth = unit * (0.025f + Math.min(voiceLevel, 1.0f) * 0.12f);
        canvas.drawOval(cx - unit * 0.09f, cy + unit * 0.13f - mouth,
                cx + unit * 0.09f, cy + unit * 0.13f + mouth, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(Math.max(10.0f, unit * 0.12f));
        canvas.drawText("VtuberDroid", cx, cy + unit * 1.30f, paint);
    }
}
