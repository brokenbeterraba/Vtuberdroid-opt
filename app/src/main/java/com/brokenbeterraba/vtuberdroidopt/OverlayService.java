package com.brokenbeterraba.vtuberdroidopt;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.Range;
import android.util.Size;
import android.util.Log;
import android.graphics.PointF;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceContour;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicBoolean;

public final class OverlayService extends Service {
    static final String ACTION_START = "vtuberdroid.START";
    static final String ACTION_STOP = "vtuberdroid.STOP";
    static final String ACTION_SCALE = "vtuberdroid.SCALE";
    static final String ACTION_TOUCH = "vtuberdroid.TOUCH";
    static final String ACTION_MODEL = "vtuberdroid.MODEL";
    static final String ACTION_CAMERA = "vtuberdroid.CAMERA";
    static final String ACTION_MIC = "vtuberdroid.MIC";
    static final String ACTION_CONFIG = "vtuberdroid.CONFIG";
    static final String EXTRA_MODEL = "model_path";
    static final String EXTRA_SCALE = "scale";
    static final String EXTRA_ENABLED = "enabled";

    private static final String TAG = "VtuberDroid";
    private static final String CHANNEL_ID = "vtuberdroid_overlay";
    private static final int NOTIFICATION_ID = 4107;

    private volatile boolean nativeLoaded;
    private volatile long cameraGeneration;

    private native void nativeRun(Surface surface, String modelPath, int width, int height);
    private native void nativeStop();
    private native void nativeResize(int width, int height);
    private native void nativeSetLipSync(float level);
    private native void nativeSetFaceTracking(boolean enabled, float yaw, float pitch, float roll,
                                              float leftEyeOpen, float rightEyeOpen,
                                              float mouthOpen, float smoothing);
    private native void nativeSetTextureConfig(int maxTextureSide, int memoryBudgetMb, int renderFps);

    private WindowManager windowManager;
    private WindowManager.LayoutParams windowParams;
    private SurfaceView surfaceView;
    private SurfaceHolder.Callback surfaceCallback;
    private Thread renderThread;
    private String selectedModelPath;
    private boolean touchThrough;
    private boolean overlayAdded;
    private float scale = 1.0f;
    private float dragX;
    private float dragY;
    private int originalX;
    private int originalY;

    private AudioRecord audioRecord;
    private Thread audioThread;
    private volatile boolean micRunning;

    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private volatile CameraDevice cameraDevice;
    private volatile CameraCaptureSession cameraSession;
    private volatile ImageReader imageReader;
    private FaceDetector faceDetector;
    private final AtomicBoolean faceFrameInFlight = new AtomicBoolean(false);
    private volatile long lastFaceTimestamp;
    private long lastRecenterTimestamp;
    private boolean faceBaselineReady;
    private float faceBaseYaw, faceBasePitch, faceBaseRoll;
    private float latestYaw, latestPitch, latestRoll;
    private int cameraSensorOrientation;
    private int lastCameraRotation;

    @Override
    public void onCreate() {
        super.onCreate();
        VtuberLog.initialize(this);
        VtuberLog.i("OverlayService", "onCreate; API=" + Build.VERSION.SDK_INT
                + ", native bridge loading");
        try {
            // Load the Rust dependency explicitly first. The CMake/linker build also
            // verifies that the bridge depends on the SONAME, never the CI path.
            System.loadLibrary("vtuberdroid_engine");
            VtuberLog.i("OverlayService", "Rust Live2D engine library loaded");
            System.loadLibrary("vtuberdroid_bridge");
            nativeLoaded = true;
            VtuberLog.i("OverlayService", "Native JNI bridge loaded; engine ready");
        } catch (Throwable error) {
            nativeLoaded = false;
            VtuberLog.e("OverlayService", "Could not load vtuberdroid_bridge", error);
        }
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (Throwable error) {
            VtuberLog.e("OverlayService", "startForeground failed", error);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent == null || intent.getAction() == null) {
            VtuberLog.w("OverlayService", "Received null service intent/action");
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        VtuberLog.i("OverlayService", "Action received: " + action);
        if (ACTION_START.equals(action)) {
            if (!nativeLoaded) {
                VtuberLog.e("OverlayService", "Overlay start refused: native engine did not load", null);
                android.widget.Toast.makeText(this,
                        "Motor Live2D não carregou. Consulte vtuberdroid/logs/latest.log.",
                        android.widget.Toast.LENGTH_LONG).show();
                return START_NOT_STICKY;
            }
            String requestedModel = intent.getStringExtra(EXTRA_MODEL);
            boolean modelChanged = requestedModel != null
                    && !requestedModel.equals(selectedModelPath);
            if (requestedModel != null) selectedModelPath = requestedModel;
            ensureOverlay();
            if (modelChanged) restartRenderEngine();
            else startRenderEngineIfReady();
        } else if (ACTION_STOP.equals(action)) {
            stopMedia();
            removeOverlay();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        } else if (ACTION_SCALE.equals(action)) {
            scale = Math.max(0.5f, Math.min(2.0f,
                    intent.getFloatExtra(EXTRA_SCALE, 1.0f)));
            updateOverlaySize();
        } else if (ACTION_TOUCH.equals(action)) {
            touchThrough = intent.getBooleanExtra(EXTRA_ENABLED, false);
            updateTouchFlags();
        } else if (ACTION_MODEL.equals(action)) {
            if (!nativeLoaded) {
                VtuberLog.e("OverlayService", "Model selection ignored: native engine did not load", null);
                return START_NOT_STICKY;
            }
            selectedModelPath = intent.getStringExtra(EXTRA_MODEL);
            ensureOverlay();
            restartRenderEngine();
        } else if (ACTION_CAMERA.equals(action)) {
            if (intent.getBooleanExtra(EXTRA_ENABLED, false)) startCameraCapture();
            else stopCameraCapture();
        } else if (ACTION_MIC.equals(action)) {
            if (intent.getBooleanExtra(EXTRA_ENABLED, false)) startMicrophone();
            else stopMicrophone();
        } else if (ACTION_CONFIG.equals(action)) {
            boolean wasCameraRunning = cameraThread != null;
            if (wasCameraRunning) {
                stopCameraCapture();
                startCameraCapture();
            }
            if (nativeLoaded) {
                nativeSetTextureConfig(AppSettings.textureSide(this), AppSettings.textureBudget(this), AppSettings.renderFps(this));
                if (renderThread != null && renderThread.isAlive()) restartRenderEngine();
            }
            if (!wasCameraRunning && (renderThread == null || !renderThread.isAlive())) {
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        return START_STICKY;
    }

    private void ensureOverlay() {
        if (overlayAdded || selectedModelPath == null || selectedModelPath.isEmpty()) {
            VtuberLog.w("OverlayService", "Overlay not created: existing view or no selected model");
            return;
        }

        VtuberLog.i("OverlayService", "Creating floating SurfaceView for " + selectedModelPath);
        surfaceView = new SurfaceView(this);
        surfaceView.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        surfaceView.setZOrderOnTop(true);
        SurfaceHolder holder = surfaceView.getHolder();
        holder.setFormat(PixelFormat.TRANSLUCENT);

        surfaceCallback = new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder callbackHolder) {
                VtuberLog.i("OverlaySurface", "surfaceCreated");
                startRenderEngineIfReady();
            }

            @Override
            public void surfaceChanged(SurfaceHolder callbackHolder, int format,
                                       int width, int height) {
                VtuberLog.i("OverlaySurface", "surfaceChanged " + width + "x" + height);
                if (nativeLoaded) nativeResize(Math.max(1, width), Math.max(1, height));
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder callbackHolder) {
                VtuberLog.i("OverlaySurface", "surfaceDestroyed; stopping renderer");
                stopRenderEngine();
            }
        };
        holder.addCallback(surfaceCallback);
        surfaceView.setOnTouchListener(this::onOverlayTouch);
        surfaceView.setClickable(true);

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int viewFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        if (touchThrough) viewFlags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;

        windowParams = new WindowManager.LayoutParams(
                Math.max(dp(120), (int) (dp(220) * scale)),
                Math.max(dp(140), (int) (dp(260) * scale)),
                type, viewFlags, PixelFormat.TRANSLUCENT);
        windowParams.gravity = Gravity.TOP | Gravity.START;
        windowParams.x = dp(24);
        windowParams.y = dp(120);

        try {
            windowManager.addView(surfaceView, windowParams);
            overlayAdded = true;
            VtuberLog.i("OverlayService", "WindowManager.addView succeeded; type=" + type
                    + ", size=" + windowParams.width + "x" + windowParams.height);
        } catch (RuntimeException error) {
            Log.e(TAG, "Unable to create floating SurfaceView", error);
            VtuberLog.e("OverlayService", "WindowManager.addView failed", error);
            holder.removeCallback(surfaceCallback);
            surfaceView = null;
            surfaceCallback = null;
            windowParams = null;
        }
    }

    private void startRenderEngineIfReady() {
        if (!nativeLoaded) {
            VtuberLog.e("Renderer", "Native engine unavailable; cannot start renderer", null);
            return;
        }
        if (surfaceView == null || selectedModelPath == null || selectedModelPath.isEmpty()) {
            VtuberLog.w("Renderer", "Renderer start skipped: surface/model missing");
            return;
        }
        Surface surface = surfaceView.getHolder().getSurface();
        if (surface == null || !surface.isValid()) {
            VtuberLog.w("Renderer", "Renderer start skipped: invalid Android Surface");
            return;
        }
        if (renderThread != null && renderThread.isAlive()) {
            VtuberLog.w("Renderer", "Renderer thread already running");
            return;
        }

        final String modelPath = selectedModelPath;
        final int width = Math.max(1, surfaceView.getWidth());
        final int height = Math.max(1, surfaceView.getHeight());
        final Surface nativeSurface = surface;
        if (nativeLoaded) nativeSetTextureConfig(AppSettings.textureSide(this), AppSettings.textureBudget(this), AppSettings.renderFps(this));
        renderThread = new Thread(() -> {
            VtuberLog.i("Renderer", "Starting OpenGL ES renderer for " + modelPath
                    + " at " + width + "x" + height);
            try {
                nativeRun(nativeSurface, modelPath, width, height);
                VtuberLog.i("Renderer", "Native render loop returned");
            } catch (Throwable error) {
                VtuberLog.e("Renderer", "Native renderer threw while starting/running", error);
            } finally {
                VtuberLog.i("Renderer", "Render thread ended");
                VtuberLog.captureLogcatAsync("renderer-thread-ended");
                if (renderThread == Thread.currentThread()) renderThread = null;
            }
        }, "vt-live2d");
        renderThread.setPriority(Thread.NORM_PRIORITY);
        renderThread.start();
    }

    private void restartRenderEngine() {
        VtuberLog.i("Renderer", "Restart requested");
        stopRenderEngine();
        startRenderEngineIfReady();
    }

    private void stopRenderEngine() {
        Thread active = renderThread;
        if (active == null) return;
        VtuberLog.i("Renderer", "Stopping render thread");
        if (nativeLoaded) nativeStop();
        if (active != Thread.currentThread()) {
            try {
                active.join(2500);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                VtuberLog.w("Renderer", "Interrupted while waiting for render thread");
            }
        }
        if (active.isAlive()) {
            VtuberLog.e("Renderer", "Render thread did not stop within 2500 ms", null);
        } else if (renderThread == active) {
            renderThread = null;
        }
    }

    private boolean onOverlayTouch(View view, MotionEvent event) {
        if (touchThrough || windowParams == null) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragX = event.getRawX();
                dragY = event.getRawY();
                originalX = windowParams.x;
                originalY = windowParams.y;
                return true;
            case MotionEvent.ACTION_MOVE:
                windowParams.x = originalX + (int) (event.getRawX() - dragX);
                windowParams.y = originalY + (int) (event.getRawY() - dragY);
                try { windowManager.updateViewLayout(surfaceView, windowParams); }
                catch (RuntimeException ignored) { }
                return true;
            default:
                return true;
        }
    }

    private void updateTouchFlags() {
        if (surfaceView == null || windowParams == null) return;
        if (touchThrough) windowParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else windowParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try { windowManager.updateViewLayout(surfaceView, windowParams); }
        catch (RuntimeException ignored) { }
    }

    private void updateOverlaySize() {
        if (surfaceView == null || windowParams == null) return;
        windowParams.width = Math.max(dp(120), (int) (dp(220) * scale));
        windowParams.height = Math.max(dp(140), (int) (dp(260) * scale));
        try { windowManager.updateViewLayout(surfaceView, windowParams); }
        catch (RuntimeException ignored) { }
    }

    private void startMicrophone() {
        if (micRunning || checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) return;
        int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) return;

        int bufferBytes = Math.max(min, 2048);
        AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes);
        if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
            recorder.release();
            return;
        }
        audioRecord = recorder;
        micRunning = true;
        try {
            recorder.startRecording();
        } catch (IllegalStateException error) {
            micRunning = false;
            recorder.release();
            audioRecord = null;
            return;
        }

        audioThread = new Thread(() -> {
            short[] samples = new short[1024];
            float smoothed = 0.0f;
            while (micRunning && !Thread.currentThread().isInterrupted()) {
                int count;
                try { count = recorder.read(samples, 0, samples.length); }
                catch (IllegalStateException error) { break; }
                if (count <= 0) continue;
                double sum = 0.0;
                for (int i = 0; i < count; i++) {
                    double value = samples[i] / 32768.0;
                    sum += value * value;
                }
                float rms = (float) Math.sqrt(sum / count);
                float target = Math.max(0.0f, Math.min(1.0f, (rms - 0.008f) * 16.0f));
                smoothed += (target - smoothed) * 0.35f;
                if (nativeLoaded) nativeSetLipSync(smoothed);
            }
            if (nativeLoaded) nativeSetLipSync(0.0f);
        }, "vt-mic");
        audioThread.setPriority(Thread.NORM_PRIORITY - 1);
        audioThread.start();
    }

    private void stopMicrophone() {
        micRunning = false;
        AudioRecord recorder = audioRecord;
        audioRecord = null;
        Thread thread = audioThread;
        audioThread = null;
        if (recorder != null) {
            try { recorder.stop(); } catch (RuntimeException ignored) { }
        }
        if (thread != null && thread != Thread.currentThread()) {
            try { thread.join(250); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        }
        if (recorder != null) recorder.release();
        if (nativeLoaded) nativeSetLipSync(0.0f);
    }

    private synchronized void startCameraCapture() {
        if (cameraThread != null || cameraDevice != null) {
            VtuberLog.i("Camera", "Camera already starting/running; duplicate request ignored");
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            VtuberLog.w("Camera", "Camera permission missing");
            return;
        }

        final long token = ++cameraGeneration;
        final HandlerThread ownerThread = new HandlerThread("vt-camera");
        cameraThread = ownerThread;
        ownerThread.start();
        final Handler ownerHandler = new Handler(ownerThread.getLooper());
        cameraHandler = ownerHandler;
        final CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        VtuberLog.i("Camera", "Starting Camera2 session; generation=" + token);

        try {
            String selectedId = null;
            String wantedFacing = AppSettings.string(this, AppSettings.CAMERA_FACING, "front");
            int wantedLens = "back".equals(wantedFacing)
                    ? CameraCharacteristics.LENS_FACING_BACK : CameraCharacteristics.LENS_FACING_FRONT;
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics c = manager.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == wantedLens) { selectedId = id; break; }
            }
            if (selectedId == null) {
                VtuberLog.w("Camera", "Requested camera unavailable; trying the other facing");
                int fallbackLens = wantedLens == CameraCharacteristics.LENS_FACING_FRONT
                        ? CameraCharacteristics.LENS_FACING_BACK : CameraCharacteristics.LENS_FACING_FRONT;
                for (String id : manager.getCameraIdList()) {
                    CameraCharacteristics c = manager.getCameraCharacteristics(id);
                    Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                    if (facing != null && facing == fallbackLens) { selectedId = id; break; }
                }
            }
            if (selectedId == null) {
                VtuberLog.e("Camera", "No usable camera is available", null);
                stopCameraCaptureForGeneration(token);
                return;
            }

            final String cameraId = selectedId;
            final CameraCharacteristics characteristics =
                    manager.getCameraCharacteristics(cameraId);
            android.hardware.camera2.params.StreamConfigurationMap map =
                    characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                VtuberLog.e("Camera", "Camera has no StreamConfigurationMap", null);
                stopCameraCaptureForGeneration(token);
                return;
            }
            Size[] sizes = map.getOutputSizes(android.graphics.ImageFormat.YUV_420_888);
            if (sizes == null || sizes.length == 0) {
                VtuberLog.e("Camera", "Camera does not support YUV_420_888 output", null);
                stopCameraCaptureForGeneration(token);
                return;
            }
            final int wantedWidth = AppSettings.cameraWidth(this);
            final int wantedHeight = AppSettings.cameraHeight(this);
            final Size chosen = Collections.min(Arrays.asList(sizes), Comparator.comparingDouble(s -> {
                double aspectPenalty = Math.abs((double) s.getWidth() / Math.max(1, s.getHeight())
                        - (double) wantedWidth / wantedHeight) * 1000000.0;
                double sizePenalty = Math.abs((long) s.getWidth() * s.getHeight()
                        - (long) wantedWidth * wantedHeight);
                return aspectPenalty + sizePenalty;
            }));
            Integer sensor = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
            cameraSensorOrientation = sensor == null ? 0 : sensor;
            VtuberLog.i("Camera", "Selected " + wantedFacing + " camera " + cameraId + " stream "
                    + chosen.getWidth() + "x" + chosen.getHeight()
                    + ", target FPS=" + AppSettings.cameraFps(this)
                    + ", AE range=" + chooseFps(characteristics));

            final ImageReader reader = ImageReader.newInstance(
                    chosen.getWidth(), chosen.getHeight(),
                    android.graphics.ImageFormat.YUV_420_888, 2);
            imageReader = reader;
            FaceDetectorOptions faceOptions = new FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                    .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
                    .enableTracking()
                    .build();
            if (faceDetector != null) {
                try { faceDetector.close(); } catch (Throwable ignored) { }
            }
            faceDetector = FaceDetection.getClient(faceOptions);
            faceBaselineReady = false;
            lastFaceTimestamp = 0L;
            lastRecenterTimestamp = System.currentTimeMillis();
            reader.setOnImageAvailableListener(availableReader -> {
                Image image = null;
                try {
                    image = availableReader.acquireLatestImage();
                    if (image == null) return;
                    if (!faceFrameInFlight.compareAndSet(false, true)) {
                        image.close();
                        return;
                    }
                    FaceDetector detector = faceDetector;
                    if (detector == null) {
                        faceFrameInFlight.set(false);
                        image.close();
                        return;
                    }
                    int rotation = getCameraRotationDegrees(characteristics);
                    InputImage input = InputImage.fromMediaImage(image, rotation);
                    final Image ownedImage = image;
                    detector.process(input)
                            .addOnSuccessListener(faces -> handleFaceResults(faces, token))
                            .addOnFailureListener(error ->
                                    VtuberLog.e("FaceTrack", "Face detection failed", error))
                            .addOnCompleteListener(task -> {
                                try { ownedImage.close(); } catch (Throwable ignored) { }
                                if (cameraGeneration == token) faceFrameInFlight.set(false);
                            });
                } catch (Throwable error) {
                    if (cameraGeneration == token) faceFrameInFlight.set(false);
                    if (image != null) try { image.close(); } catch (Throwable ignored) { }
                    VtuberLog.e("FaceTrack", "Could not submit camera frame to detector", error);
                }
            }, ownerHandler);

            manager.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    try {
                        if (!isCameraGenerationCurrent(token, ownerThread, reader)) {
                            VtuberLog.w("Camera", "Late onOpened callback ignored");
                            camera.close();
                            return;
                        }
                        cameraDevice = camera;
                        VtuberLog.i("Camera", "Camera opened; creating capture session");
                        camera.createCaptureSession(Collections.singletonList(reader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(CameraCaptureSession session) {
                                        try {
                                            if (!isCameraGenerationCurrent(token, ownerThread, reader)) {
                                                VtuberLog.w("Camera", "Late onConfigured callback ignored");
                                                session.close();
                                                return;
                                            }
                                            cameraSession = session;
                                            CaptureRequest.Builder request =
                                                    camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                            request.addTarget(reader.getSurface());
                                            request.set(CaptureRequest.CONTROL_MODE,
                                                    CaptureRequest.CONTROL_MODE_AUTO);
                                            request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                                    chooseFps(characteristics));
                                            session.setRepeatingRequest(request.build(), null, ownerHandler);
                                            VtuberLog.i("Camera", "Low-resolution camera capture is running");
                                        } catch (Throwable error) {
                                            VtuberLog.e("Camera", "Could not configure repeating camera request", error);
                                            try { session.close(); } catch (Throwable ignored) { }
                                            stopCameraCaptureForGeneration(token);
                                        }
                                    }

                                    @Override public void onConfigureFailed(CameraCaptureSession session) {
                                        VtuberLog.e("Camera", "Camera capture session configuration failed", null);
                                        try { session.close(); } catch (Throwable ignored) { }
                                        stopCameraCaptureForGeneration(token);
                                    }
                                }, ownerHandler);
                    } catch (Throwable error) {
                        VtuberLog.e("Camera", "Camera onOpened callback failed", error);
                        try { camera.close(); } catch (Throwable ignored) { }
                        stopCameraCaptureForGeneration(token);
                    }
                }

                @Override public void onDisconnected(CameraDevice camera) {
                    VtuberLog.w("Camera", "Camera disconnected");
                    try { camera.close(); } catch (Throwable ignored) { }
                    if (cameraDevice == camera) cameraDevice = null;
                    stopCameraCaptureForGeneration(token);
                }

                @Override public void onError(CameraDevice camera, int error) {
                    VtuberLog.e("Camera", "Camera2 device error code=" + error, null);
                    try { camera.close(); } catch (Throwable ignored) { }
                    if (cameraDevice == camera) cameraDevice = null;
                    stopCameraCaptureForGeneration(token);
                }
            }, ownerHandler);
        } catch (Throwable error) {
            VtuberLog.e("Camera", "Camera initialization failed", error);
            stopCameraCaptureForGeneration(token);
        }
    }

    private synchronized boolean isCameraGenerationCurrent(
            long token, HandlerThread ownerThread, ImageReader reader) {
        return cameraGeneration == token
                && cameraThread == ownerThread
                && imageReader == reader;
    }

    private void stopCameraCaptureForGeneration(long token) {
        synchronized (this) {
            if (cameraGeneration != token) return;
            stopCameraCaptureLocked();
        }
    }

    private Range<Integer> chooseFps(CameraCharacteristics c) {
        int requested = AppSettings.cameraFps(this);
        Range<Integer>[] ranges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (ranges == null || ranges.length == 0) return new Range<>(15, 15);
        Range<Integer> best = ranges[0];
        int bestScore = Integer.MAX_VALUE;
        for (Range<Integer> range : ranges) {
            int score;
            if (range.getLower() == requested && range.getUpper() == requested) {
                score = 0; // Prefer a fixed exact rate when the camera advertises it.
            } else if (range.getUpper() <= requested) {
                score = 10 + requested - range.getUpper();
            } else {
                score = 100 + range.getUpper() - requested;
            }
            if (score < bestScore) { bestScore = score; best = range; }
        }
        return best;
    }

    private int getCameraRotationDegrees(CameraCharacteristics characteristics) {
        int rotation = 0;
        try {
            int display = getWindowManager().getDefaultDisplay().getRotation();
            switch (display) {
                case Surface.ROTATION_90: rotation = 90; break;
                case Surface.ROTATION_180: rotation = 180; break;
                case Surface.ROTATION_270: rotation = 270; break;
                default: rotation = 0;
            }
        } catch (Throwable ignored) { }
        Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
        if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
            return (cameraSensorOrientation + rotation) % 360;
        }
        return (cameraSensorOrientation - rotation + 360) % 360;
    }

    private void handleFaceResults(java.util.List<Face> faces, long token) {
        if (cameraGeneration != token) return;
        if (faces == null || faces.isEmpty()) {
            if (AppSettings.bool(this, AppSettings.AUTO_RECENTER_LOST, true)) {
                faceBaselineReady = false;
            }
            if (nativeLoaded) {
                nativeSetFaceTracking(false, 0.0f, 0.0f, 0.0f, 1.0f, 1.0f, 0.0f,
                        AppSettings.smoothing(this));
            }
            return;
        }
        Face face = faces.get(0);
        long now = System.currentTimeMillis();
        String profile = AppSettings.string(this, AppSettings.RECENTER_PROFILE, "lost");
        long interval = "2".equals(profile) ? 2000L : "5".equals(profile) ? 5000L
                : "10".equals(profile) ? 10000L : Long.MAX_VALUE;
        if (!faceBaselineReady || (interval != Long.MAX_VALUE && now - lastRecenterTimestamp >= interval)) {
            faceBaseYaw = face.getHeadEulerAngleY();
            faceBasePitch = face.getHeadEulerAngleX();
            faceBaseRoll = face.getHeadEulerAngleZ();
            faceBaselineReady = true;
            lastRecenterTimestamp = now;
            VtuberLog.i("FaceTrack", "Tracking reference recalibrated; profile=" + profile);
        }
        lastFaceTimestamp = now;
        float yaw = face.getHeadEulerAngleY() - faceBaseYaw;
        float pitch = face.getHeadEulerAngleX() - faceBasePitch;
        float roll = face.getHeadEulerAngleZ() - faceBaseRoll;
        float leftEye = face.getLeftEyeOpenProbability() == null ? 1.0f
                : face.getLeftEyeOpenProbability();
        float rightEye = face.getRightEyeOpenProbability() == null ? 1.0f
                : face.getRightEyeOpenProbability();
        float mouth = estimateMouthOpen(face);
        float blinkGain = AppSettings.blinkSensitivity(this);
        float mouthGain = AppSettings.mouthSensitivity(this);
        leftEye = clamp(1.0f - (1.0f - leftEye) * blinkGain, 0.0f, 1.0f);
        rightEye = clamp(1.0f - (1.0f - rightEye) * blinkGain, 0.0f, 1.0f);
        mouth = clamp(mouth * mouthGain, 0.0f, 1.0f);
        float headGain = AppSettings.headSensitivity(this);
        nativeSetFaceTracking(true, clamp(yaw * headGain, -60.0f, 60.0f),
                clamp(pitch * headGain, -60.0f, 60.0f),
                clamp(roll * headGain, -60.0f, 60.0f),
                leftEye, rightEye, mouth, AppSettings.smoothing(this));
    }

    private float estimateMouthOpen(Face face) {
        android.graphics.Rect bounds = face.getBoundingBox();
        java.util.List<PointF> upper = face.getContour(FaceContour.UPPER_LIP_BOTTOM) == null
                ? null : face.getContour(FaceContour.UPPER_LIP_BOTTOM).getPoints();
        java.util.List<PointF> lower = face.getContour(FaceContour.LOWER_LIP_TOP) == null
                ? null : face.getContour(FaceContour.LOWER_LIP_TOP).getPoints();
        if (upper == null || lower == null || upper.isEmpty() || lower.isEmpty()) return 0.0f;
        float upperY = averageY(upper);
        float lowerY = averageY(lower);
        float normalizedGap = Math.abs(lowerY - upperY) / Math.max(1.0f, bounds.height());
        return clamp((normalizedGap - 0.008f) * 18.0f, 0.0f, 1.0f);
    }

    private float averageY(java.util.List<PointF> points) {
        float sum = 0.0f;
        for (PointF point : points) sum += point.y;
        return sum / points.size();
    }

    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private synchronized void stopCameraCapture() {
        stopCameraCaptureLocked();
    }

    private void stopCameraCaptureLocked() {
        ++cameraGeneration; // Invalidates every asynchronous callback from the old session.
        VtuberLog.i("Camera", "Stopping camera; next generation=" + cameraGeneration);

        CameraCaptureSession session = cameraSession;
        cameraSession = null;
        if (session != null) {
            try { session.stopRepeating(); } catch (Throwable error) {
                VtuberLog.w("Camera", "stopRepeating: " + error);
            }
            try { session.close(); } catch (Throwable error) {
                VtuberLog.w("Camera", "session.close: " + error);
            }
        }

        CameraDevice device = cameraDevice;
        cameraDevice = null;
        if (device != null) {
            try { device.close(); } catch (Throwable error) {
                VtuberLog.w("Camera", "device.close: " + error);
            }
        }

        ImageReader reader = imageReader;
        imageReader = null;
        if (reader != null) {
            try { reader.setOnImageAvailableListener(null, null); } catch (Throwable ignored) { }
            try { reader.close(); } catch (Throwable error) {
                VtuberLog.w("Camera", "ImageReader.close: " + error);
            }
        }

        FaceDetector detector = faceDetector;
        faceDetector = null;
        if (detector != null) {
            try { detector.close(); } catch (Throwable error) {
                VtuberLog.w("FaceTrack", "Face detector close: " + error);
            }
        }
        if (nativeLoaded) nativeSetFaceTracking(false, 0, 0, 0, 1, 1, 0, AppSettings.smoothing(this));
        faceBaselineReady = false;
        faceFrameInFlight.set(false);

        HandlerThread thread = cameraThread;
        cameraThread = null;
        cameraHandler = null;
        if (thread != null) {
            try { thread.quitSafely(); } catch (Throwable ignored) { }
            if (Thread.currentThread() != thread) {
                try { thread.join(700); }
                catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    VtuberLog.w("Camera", "Interrupted while joining camera thread");
                }
            }
        }
    }

    private void stopMedia() {
        stopMicrophone();
        stopCameraCapture();
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setContentTitle("VtuberDroid Opt")
                .setContentText("Live2D overlay ativo")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "VtuberDroid overlay", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Mantém a sobreposição VTuber ativa.");
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(channel);
        }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void removeOverlay() {
        stopRenderEngine();
        if (surfaceView != null) {
            try {
                if (surfaceCallback != null) surfaceView.getHolder().removeCallback(surfaceCallback);
                if (overlayAdded) windowManager.removeView(surfaceView);
            } catch (RuntimeException ignored) { }
            surfaceView = null;
            surfaceCallback = null;
        }
        overlayAdded = false;
        windowParams = null;
    }

    @Override
    public void onDestroy() {
        VtuberLog.i("OverlayService", "onDestroy");
        stopMedia();
        removeOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
