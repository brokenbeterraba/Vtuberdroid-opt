package com.brokenbeterraba.vtuberdroidopt;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.ComponentCallbacks;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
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
import android.os.Debug;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import rikka.shizuku.Shizuku;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.util.Log;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MediaImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker;
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class OverlayService extends Service {
    static final String ACTION_START = "vtuberdroid.START";
    static final String ACTION_STOP = "vtuberdroid.STOP";
    static final String ACTION_SCALE = "vtuberdroid.SCALE";
    static final String ACTION_RESET_POSITION = "vtuberdroid.RESET_POSITION";
    static final String ACTION_TOUCH = "vtuberdroid.TOUCH";
    static final String ACTION_TOUCH_GAZE = "com.brokenbeterraba.vtuberdroidopt.TOUCH_GAZE";
    static final String ACTION_TOUCH_GAZE_ENABLED = "vtuberdroid.TOUCH_GAZE_ENABLED";
    static final String ACTION_TOUCH_CAPTURE_START = "vtuberdroid.TOUCH_CAPTURE_START";
    static final String ACTION_TOUCH_CAPTURE_STOP = "vtuberdroid.TOUCH_CAPTURE_STOP";
    static final String ACTION_TOUCH_CAPTURE_ROTATION = "vtuberdroid.TOUCH_CAPTURE_ROTATION";
    static final String ACTION_TOUCH_CAPTURE_STATUS = "vtuberdroid.TOUCH_CAPTURE_STATUS";
    static final String ACTION_CALIBRATE = "vtuberdroid.CALIBRATE";
    static final String ACTION_EXIT = "vtuberdroid.EXIT";
    static final String ACTION_MODEL = "vtuberdroid.MODEL";
    static final String ACTION_CAMERA = "vtuberdroid.CAMERA";
    static final String ACTION_MIC = "vtuberdroid.MIC";
    static final String ACTION_CONFIG = "vtuberdroid.CONFIG";
    static final String ACTION_EXPRESSION = "vtuberdroid.EXPRESSION";
    static final String ACTION_MOTION = "vtuberdroid.MOTION";
    static final String ACTION_STOP_EXPRESSIONS = "vtuberdroid.STOP_EXPRESSIONS";
    static final String ACTION_STOP_MOTIONS = "vtuberdroid.STOP_MOTIONS";
    static final String ACTION_VARIANT = "vtuberdroid.VARIANT";
    static final String ACTION_PART_VISIBILITY = "vtuberdroid.PART_VISIBILITY";
    static final String EXTRA_PART_ID = "part_id";
    static final String EXTRA_ASSET_PATH = "asset_path";
    static final String EXTRA_MODEL = "model_path";
    static final String EXTRA_SCALE = "scale";
    static final String EXTRA_ENABLED = "enabled";

    private static final String TAG = "VtuberDroid";
    private static final String CHANNEL_ID = "vtuberdroid_overlay";
    private static final int NOTIFICATION_ID = 4107;

    private volatile boolean nativeLoaded;
    private volatile boolean nativeYuvConverterUnavailable;
    private volatile long cameraGeneration;
    private volatile int appliedTextureSide = -1;
    private volatile int appliedTextureBudgetMb = -1;
    private volatile String appliedCameraConfig = null;

    // Face tracking and touch-gaze updates can arrive on different threads.
    // Keep a coherent snapshot and serialize all JNI updates through one lock.
    private final Object faceTrackingLock = new Object();
    private boolean touchGazeEnabled;
    private float touchGazeX;
    private float touchGazeY;
    private boolean lastFaceTrackingEnabled;
    private float lastYaw, lastPitch, lastRoll;
    private float lastLeftEyeOpen = 1.0f, lastRightEyeOpen = 1.0f;
    private float lastFaceGazeX, lastFaceGazeY;
    private float lastMouthOpen, lastMouthForm, lastBrowLeft, lastBrowRight;
    private float lastEyeSquintLeft, lastEyeSquintRight, lastCheekPuff;
    private float lastFaceSmoothing = 0.40f;
    private android.content.BroadcastReceiver touchGazeReceiver;
    private volatile boolean touchCaptureRequested;
    private volatile boolean touchServiceBindRequested;
    private volatile ITouchDebugService touchInputService;
    private final Shizuku.UserServiceArgs touchUserServiceArgs =
            new Shizuku.UserServiceArgs(new ComponentName(
                    BuildConfig.APPLICATION_ID, TouchInputUserService.class.getName()))
                    .tag("VtuberDroidTouchInput")
                    .daemon(false)
                    .processNameSuffix("touchinput")
                    .debuggable(BuildConfig.DEBUG)
                    .version(BuildConfig.VERSION_CODE);
    private final ITouchDebugCallback.Stub touchInputCallback = new ITouchDebugCallback.Stub() {
        @Override public void onTouch(float gazeX, float gazeY, boolean fingerDown) {
            synchronized (faceTrackingLock) {
                touchGazeX = Math.max(-1.0f, Math.min(1.0f, gazeX));
                touchGazeY = Math.max(-1.0f, Math.min(1.0f, gazeY));
                publishFaceTrackingLocked();
            }
        }
        @Override public void onStatus(String state, String detail) {
            publishTouchStatus(state, detail);
        }
    };
    private final ServiceConnection touchServiceConnection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            touchInputService = ITouchDebugService.Stub.asInterface(binder);
            touchServiceBindRequested = true;
            publishTouchStatus("CONNECTED", "Leitor ADB conectado ao serviço persistente.");
            if (touchCaptureRequested) startRemoteTouchCapture();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            touchInputService = null;
            touchServiceBindRequested = false;
            publishTouchStatus("DISCONNECTED", "O serviço ADB do Shizuku foi desconectado.");
        }
    };

    private native void nativeRun(Surface surface, String modelPath, int width, int height);
    private native void nativeStop();
    private native void nativeResize(int width, int height);
    private native void nativeSetLipSync(float level);
    private native void nativeSetLipSyncActive(boolean active);
    private native void nativePlayExpression(String path);
    private native void nativePlayMotion(String path);
    private native void nativeStopExpressions();
    private native void nativeStopMotions();
    private native void nativeSetVariant(String path, boolean enabled);
    private native void nativeSetPartVisibility(String partId, boolean visible);
    private native void nativeSetCacheDirectory(String path);
    private native void nativeSetFaceTracking(boolean enabled, float yaw, float pitch, float roll,
                                              float leftEyeOpen, float rightEyeOpen,
                                              float gazeX, float gazeY, float mouthOpen,
                                              float mouthForm, float browLeft, float browRight,
                                              float eyeSquintLeft, float eyeSquintRight,
                                              float cheekPuff, float smoothing);
    private native void nativeSetTextureConfig(int maxTextureSide, int memoryBudgetMb, int renderFps, int physicsFps);
    private native boolean nativeConvertYuv420ToBitmap(
            ByteBuffer y, ByteBuffer u, ByteBuffer v,
            int sourceWidth, int sourceHeight, int targetWidth, int targetHeight,
            int yRowStride, int yPixelStride,
            int uRowStride, int uPixelStride, int vRowStride, int vPixelStride,
            int yPosition, int uPosition, int vPosition,
            int yLimit, int uLimit, int vLimit, Bitmap output);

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
    private int portraitX = -1, portraitY = -1;
    private int landscapeX = -1, landscapeY = -1;
    private boolean portraitPositionSaved, landscapePositionSaved;
    private boolean lastLandscape;
    private ComponentCallbacks orientationCallbacks;
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayRotationListener;
    private OrientationEventListener faceOrientationListener;
    private volatile int deviceOrientationDegrees = -1;
    private volatile int pendingDeviceOrientationDegrees = -1;
    private volatile long pendingDeviceOrientationSinceMs;
    private volatile int lastDisplayRotationDegrees = -1;

    private AudioRecord audioRecord;
    private Thread audioThread;
    private volatile boolean micRunning;

    private final Object cameraStopLock = new Object();
    private volatile HandlerThread cameraThread;
    private volatile Handler cameraHandler;
    private volatile HandlerThread faceThread;
    private volatile Handler faceHandler;
    private volatile FaceLandmarker faceLandmarker;
    private volatile CameraDevice cameraDevice;
    private volatile CameraCaptureSession cameraSession;
    private volatile CountDownLatch cameraSessionClosedLatch;
    private volatile boolean cameraSessionCreatePending;
    private volatile ImageReader imageReader;
    private volatile long lastFaceTimestamp;
    private volatile long lastCameraFrameTimestamp;
    private volatile long lastFaceResultTimestamp;
    private volatile long lastInferenceCompletedTimestamp;
    private volatile long faceTrackerStartupTimestampMs;
    private static final long FACE_TRACKER_STARTUP_GRACE_MS = 60_000L;
    private volatile String faceLandmarkerInitError;
    private volatile boolean cameraDesiredEnabled;
    private volatile boolean cameraRestartPending;
    private int cameraRecoveryAttempts;
    private int poseCalibrationFrames;
    private double poseCalibrationYaw, poseCalibrationPitch, poseCalibrationRoll;
    private final AtomicLong cameraFrameCount = new AtomicLong();
    private final AtomicLong inferenceFrameCount = new AtomicLong();
    private final AtomicLong droppedCameraFrameCount = new AtomicLong();
    private volatile long lastInferenceDurationMs;
    private volatile long lastFrameConversionDurationMs;
    private volatile int lastCameraFrameWidth, lastCameraFrameHeight;
    private volatile int lastInferenceFrameWidth, lastInferenceFrameHeight;
    private volatile double measuredCameraFps, measuredInferenceFps, measuredDropPercent;
    private long lastDiagnosticsWallMs;
    private long lastDiagnosticsCpuMs;
    private long lastDiagnosticsCameraFrames;
    private long lastDiagnosticsInferenceFrames;
    private long lastDiagnosticsDroppedFrames;
    private HandlerThread diagnosticsThread;
    private Handler diagnosticsHandler;
    private final Object cameraStatusLogLock = new Object();
    private String lastCameraStatusLogged;
    private String lastCameraStatusBroadcast;
    private long lastCameraStatusBroadcastAtMs;
    // A short startup-local sample avoids waiting for the 30-second diagnostics
    // interval before deciding whether FaceTrack is actually keeping up.
    private long lastHealthSampleAtMs;
    private long lastHealthInferenceFrames;
    private volatile double healthInferenceFps;
    private volatile boolean healthSampleReady;
    private final Runnable runtimeDiagnostics = new Runnable() {
        @Override public void run() {
            long wall = SystemClock.elapsedRealtime();
            long cpu = android.os.Process.getElapsedCpuTime();
            long wallDelta = lastDiagnosticsWallMs == 0L ? 0L : wall - lastDiagnosticsWallMs;
            long cpuDelta = lastDiagnosticsCpuMs == 0L ? 0L : cpu - lastDiagnosticsCpuMs;
            double cpuPercent = wallDelta <= 0L ? 0.0 : (100.0 * cpuDelta / wallDelta);
            long cameraNow = cameraFrameCount.get();
            long inferenceNow = inferenceFrameCount.get();
            long droppedNow = droppedCameraFrameCount.get();
            double cameraFps = wallDelta <= 0L ? 0.0
                    : 1000.0 * (cameraNow - lastDiagnosticsCameraFrames) / wallDelta;
            double inferenceFps = wallDelta <= 0L ? 0.0
                    : 1000.0 * (inferenceNow - lastDiagnosticsInferenceFrames) / wallDelta;
            long cameraDelta = cameraNow - lastDiagnosticsCameraFrames;
            long droppedDelta = droppedNow - lastDiagnosticsDroppedFrames;
            double dropPercent = cameraDelta <= 0L ? 0.0 : 100.0 * droppedDelta / cameraDelta;
            measuredCameraFps = cameraFps;
            measuredInferenceFps = inferenceFps;
            measuredDropPercent = dropPercent;
            lastDiagnosticsWallMs = wall;
            lastDiagnosticsCpuMs = cpu;
            lastDiagnosticsCameraFrames = cameraNow;
            lastDiagnosticsInferenceFrames = inferenceNow;
            lastDiagnosticsDroppedFrames = droppedNow;
            Runtime runtime = Runtime.getRuntime();
            long javaUsed = runtime.totalMemory() - runtime.freeMemory();
            VtuberLog.i("RuntimeDiag", String.format(java.util.Locale.US,
                    "pss=%dKB nativeHeap=%dMB javaHeap=%d/%dMB cpu=%.1f%% threads=%d cameraFrames=%d inferenceFrames=%d droppedFrames=%d dropPercent=%.1f cameraFPS=%.2f inferenceFPS=%.2f cameraSize=%dx%d inferenceSize=%dx%d convert=%dms inference=%dms delegate=%s",
                    Debug.getPss(), Debug.getNativeHeapAllocatedSize() / (1024L * 1024L),
                    javaUsed / (1024L * 1024L), runtime.maxMemory() / (1024L * 1024L),
                    cpuPercent, Thread.activeCount(), cameraNow, inferenceNow, droppedNow,
                    dropPercent, cameraFps, inferenceFps, lastCameraFrameWidth, lastCameraFrameHeight,
                    lastInferenceFrameWidth, lastInferenceFrameHeight, lastFrameConversionDurationMs,
                    lastInferenceDurationMs, faceLandmarkerGpuActive ? "GPU" : "CPU"));
            diagnosticsHandler.postDelayed(this, 30000L);
        }
    };
    private final Handler cameraHealthHandler = new Handler(Looper.getMainLooper());
    private final Runnable cameraHealthCheck = new Runnable() {
        @Override public void run() {
            if (cameraThread == null && cameraDevice == null && cameraSession == null) return;
            long now = SystemClock.elapsedRealtime();
            long inferenceNow = inferenceFrameCount.get();
            if (lastHealthSampleAtMs == 0L) {
                lastHealthSampleAtMs = now;
                lastHealthInferenceFrames = inferenceNow;
                healthSampleReady = false;
            } else if (now > lastHealthSampleAtMs) {
                healthInferenceFps = 1000.0 * (inferenceNow - lastHealthInferenceFrames)
                        / (now - lastHealthSampleAtMs);
                lastHealthSampleAtMs = now;
                lastHealthInferenceFrames = inferenceNow;
                healthSampleReady = true;
            }
            long frameAge = lastCameraFrameTimestamp == 0L ? Long.MAX_VALUE : now - lastCameraFrameTimestamp;
            long faceAge = lastFaceResultTimestamp == 0L ? Long.MAX_VALUE : now - lastFaceResultTimestamp;
            long inferenceAge = lastInferenceCompletedTimestamp == 0L
                    ? Long.MAX_VALUE : now - lastInferenceCompletedTimestamp;
            if (faceLandmarkerInitError != null) {
                publishCameraStatus("TRACKER_ERROR", "MediaPipe não inicializou: " + faceLandmarkerInitError);
                scheduleCameraRecovery("Falha ao inicializar MediaPipe");
            } else if (frameAge > 4000L) {
                publishCameraStatus("STALLED", "Câmera aberta, mas sem quadros há "
                        + (frameAge == Long.MAX_VALUE ? "mais de 4" : (frameAge / 1000)) + " s.");
                scheduleCameraRecovery("Fluxo de quadros da câmera parou");
            } else if (lastInferenceCompletedTimestamp == 0L
                    && FaceTrackStartupGate.shouldWaitForFirstInference(
                            faceTrackerStartupTimestampMs, now, FACE_TRACKER_STARTUP_GRACE_MS)) {
                // First model initialization/inference can take several seconds on
                // older GPUs. Do not repeatedly destroy the VIDEO task during startup.
                publishCameraStatus("TRACKER_INITIALIZING", faceLandmarker == null
                        ? "Carregando o modelo facial e inicializando o acelerador…"
                        : "Modelo carregado; aguardando a primeira inferência facial…");
            } else if (inferenceAge > 8000L) {
                publishCameraStatus("TRACKER_STALLED", "A câmera recebe quadros, mas o FaceLandmarker não conclui inferências.");
                scheduleCameraRecovery("Inferência facial sem resposta");
            } else if (faceAge > 4000L) {
                publishCameraStatus("NO_FACE", "Inferência ativa; nenhum rosto reconhecido. Ajuste luz e enquadramento.");
                cameraRecoveryAttempts = 0;
            } else if (!healthSampleReady) {
                publishCameraStatus("TRACKER_INITIALIZING",
                        "FaceTrack está processando; medindo a taxa real de inferência para confirmar estabilidade.");
            } else if (!faceBaselineReady) {
                publishCameraStatus("CALIBRATING",
                        "FaceTrack detectou um rosto; concluindo a calibração neutra antes de liberar o personagem.");
            } else if (!nativeLoaded || !overlayAdded || renderThread == null || !renderThread.isAlive()) {
                publishCameraStatus("RENDER_INITIALIZING",
                        "Câmera e FaceTrack estão prontos; aguardando o motor Live2D e a janela flutuante.");
            } else if (healthInferenceFps < 8.0) {
                // Low-end phones may deliver a valid, continuous face stream below
                // 8 FPS. It is degraded performance, not a failed startup: the
                // timestamps above already prove recent inference and face results.
                publishCameraStatus("DEGRADED", String.format(java.util.Locale.US,
                        "Rastreamento funcional em baixa taxa: captura=%.1ffps; inferência=%.1ffps; descartes=%.0f%%; JNI=pronto; overlay=true; render=true",
                        measuredCameraFps, healthInferenceFps, measuredDropPercent));
                cameraRecoveryAttempts = 0;
            } else {
                publishCameraStatus("OK", String.format(java.util.Locale.US,
                        "Câmera + MediaPipe + rosto OK; captura=%.1ffps; rastreio=%.1ffps; descartes=%.0f%%; delegate=%s; JNI=%s; overlay=%s; render=%s",
                        measuredCameraFps, healthInferenceFps, measuredDropPercent,
                        faceLandmarkerGpuActive ? "GPU" : "CPU",
                        nativeLoaded ? "pronto" : "indisponível", overlayAdded,
                        renderThread != null && renderThread.isAlive()));
                cameraRecoveryAttempts = 0;
            }
            cameraHealthHandler.postDelayed(this, 2000L);
        }
    };
    private long lastFaceInferenceTimestamp;
    private long lastFaceDiagnosticsTimestamp;
    private long lastRecenterTimestamp;
    private volatile boolean faceBaselineReady;
    private boolean faceTrackingLost;
    private long faceLostAtMs;
    private volatile boolean faceLandmarkerGpuActive;
    private volatile boolean faceLandmarkerGpuUnavailable;
    private float faceBaseYaw, faceBasePitch, faceBaseRoll;
    // Last valid raw matrix pose is retained for a bad/empty matrix result so a
    // single orientation-transition frame cannot snap all head channels to zero.
    private float lastValidPoseYaw, lastValidPosePitch, lastValidPoseRoll;
    private boolean hasLastValidPose;
    // Accessed only by the serialized FaceLandmarker worker.
    private final Map<String, Float> neutralBlendshapeBaseline = new HashMap<>();
    private int neutralCalibrationFrames;
    private int neutralCalibrationAttempts;
    private boolean expressionBaselineReady;
    private int cameraSensorOrientation;
    private int lastCameraRotation;
    // Diagnostic only: ImageProcessingOptions applies the per-frame rotation.
    // The temporal VIDEO tracker and calibration must survive device rotation.
    private int lastInferenceRotation = -1;

    private static final int EXPRESSION_NEUTRAL_FRAMES = 18;
    private static final int POSE_NEUTRAL_FRAMES = 8;
    private static final int MAX_CAMERA_RECOVERY_ATTEMPTS = 2;

    private static final class CameraStop {
        final HandlerThread cameraThread;
        final HandlerThread faceThread;
        final Handler faceHandler;
        final ImageReader imageReader;
        final CountDownLatch cameraSessionClosedLatch;
        CameraStop(HandlerThread cameraThread, HandlerThread faceThread, Handler faceHandler,
                   ImageReader imageReader, CountDownLatch cameraSessionClosedLatch) {
            this.cameraThread = cameraThread;
            this.faceThread = faceThread;
            this.faceHandler = faceHandler;
            this.imageReader = imageReader;
            this.cameraSessionClosedLatch = cameraSessionClosedLatch;
        }
    }

    private void publishTouchStatus(String state, String detail) {
        Intent status = new Intent("com.brokenbeterraba.vtuberdroidopt.TOUCH_STATUS");
        status.setPackage(getPackageName());
        status.putExtra("state", state);
        status.putExtra("detail", detail);
        sendBroadcast(status);
        VtuberLog.i("TouchGaze", state + ": " + detail);
    }

    private void startTouchCapture() {
        touchCaptureRequested = true;
        try {
            if (!Shizuku.pingBinder()) {
                publishTouchStatus("SHIZUKU_OFFLINE",
                        "Inicie o Shizuku pela Depuração sem fio e tente novamente.");
                return;
            }
            if (Shizuku.getVersion() < 13) {
                publishTouchStatus("SHIZUKU_OLD", "Atualize o Shizuku para a versão 13 ou superior.");
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                publishTouchStatus("PERMISSION_REQUIRED",
                        "Autorize o VtuberDroid no Shizuku e inicie a captura novamente.");
                return;
            }
            if (touchInputService != null) {
                startRemoteTouchCapture();
                return;
            }
            if (touchServiceBindRequested) {
                publishTouchStatus("CONNECTING", "A conexão persistente com o leitor ADB já está iniciando.");
                return;
            }
            publishTouchStatus("CONNECTING", "Iniciando o leitor ADB no serviço persistente da sobreposição…");
            Shizuku.bindUserService(touchUserServiceArgs, touchServiceConnection);
            touchServiceBindRequested = true;
        } catch (Throwable error) {
            touchCaptureRequested = false;
            touchServiceBindRequested = false;
            publishTouchStatus("ERROR", "Falha ao iniciar Shizuku: "
                    + error.getClass().getSimpleName() + " — " + String.valueOf(error.getMessage()));
            VtuberLog.e("TouchGaze", "Could not bind persistent Shizuku touch reader", error);
        }
    }

    private void startRemoteTouchCapture() {
        ITouchDebugService remote = touchInputService;
        if (!touchCaptureRequested || remote == null) return;
        try {
            int rotation = windowManager.getDefaultDisplay().getRotation();
            remote.startCapture(touchInputCallback, rotation);
            publishTouchStatus("STARTING", "Captura ativa fora da tela de depuração; aguardando eventos do digitalizador.");
        } catch (Throwable error) {
            touchCaptureRequested = false;
            publishTouchStatus("ERROR", "Não foi possível iniciar getevent: " + error.getMessage());
            VtuberLog.e("TouchGaze", "Remote touch capture start failed", error);
        }
    }

    private void stopTouchCapture() {
        touchCaptureRequested = false;
        ITouchDebugService remote = touchInputService;
        if (remote != null) {
            try { remote.stopCapture(); } catch (Throwable error) {
                VtuberLog.w("TouchGaze", "Remote stopCapture failed: " + error);
            }
        }
        if (touchServiceBindRequested && Shizuku.pingBinder()) {
            try {
                Shizuku.unbindUserService(touchUserServiceArgs, touchServiceConnection, true);
            } catch (Throwable error) {
                VtuberLog.w("TouchGaze", "Could not unbind Shizuku user service: " + error);
            }
        }
        touchInputService = null;
        touchServiceBindRequested = false;
        publishTouchStatus("STOPPED", "Captura de toque interrompida; o leitor ADB foi encerrado.");
    }

    private void requestCameraRestart(String reason, boolean resetAttempts) {
        if (resetAttempts) cameraRecoveryAttempts = 0;
        if (!cameraDesiredEnabled || cameraRestartPending) return;
        cameraRestartPending = true;
        publishCameraStatus("RESTARTING", reason + ". Encerrando a sessão antiga antes de abrir outra.");
        Thread teardown = new Thread(() -> {
            long startedAt = SystemClock.elapsedRealtime();
            try {
                stopCameraCapture();
            } catch (Throwable error) {
                VtuberLog.e("Camera", "Camera teardown failed during orientation/config restart", error);
            } finally {
                new Handler(Looper.getMainLooper()).post(() -> {
                    cameraRestartPending = false;
                    if (cameraDesiredEnabled) {
                        try {
                            startCameraCapture();
                            VtuberLog.i("CameraOrientation", "Camera restart path completed in "
                                    + (SystemClock.elapsedRealtime() - startedAt) + " ms");
                        } catch (Throwable error) {
                            VtuberLog.e("Camera", "Camera reopen failed after teardown", error);
                            scheduleCameraRecovery("Falha ao reabrir a câmera após mudança de orientação");
                        }
                    }
                });
            }
        }, "vt-camera-restart");
        teardown.setPriority(Thread.NORM_PRIORITY);
        teardown.start();
    }

    private void scheduleCameraRecovery(String reason) {
        if (!cameraDesiredEnabled || cameraRestartPending || cameraRecoveryAttempts >= MAX_CAMERA_RECOVERY_ATTEMPTS) {
            if (cameraRecoveryAttempts >= MAX_CAMERA_RECOVERY_ATTEMPTS) {
                publishCameraStatus("RECOVERY_FAILED",
                        "A recuperação automática atingiu o limite. Desative e ative o FaceTrack manualmente.");
            }
            return;
        }
        cameraRecoveryAttempts++;
        publishCameraStatus("RECOVERING", reason + ". Tentativa automática "
                + cameraRecoveryAttempts + " de " + MAX_CAMERA_RECOVERY_ATTEMPTS + ".");
        cameraHealthHandler.postDelayed(() -> requestCameraRestart(reason, false), 900L);
    }

    private void publishCameraStatus(String state, String detail) {
        boolean logTransition;
        boolean broadcastUpdate;
        long now = SystemClock.elapsedRealtime();
        synchronized (cameraStatusLogLock) {
            logTransition = !state.equals(lastCameraStatusLogged);
            if (logTransition) lastCameraStatusLogged = state;
            broadcastUpdate = !state.equals(lastCameraStatusBroadcast)
                    || now - lastCameraStatusBroadcastAtMs >= 5000L;
            if (broadcastUpdate) {
                lastCameraStatusBroadcast = state;
                lastCameraStatusBroadcastAtMs = now;
            }
        }
        if (!broadcastUpdate && !logTransition) return;
        Intent status = new Intent("com.brokenbeterraba.vtuberdroidopt.CAMERA_STATUS");
        status.setPackage(getPackageName());
        status.putExtra("state", state);
        status.putExtra("detail", detail);
        status.putExtra("frames", lastCameraFrameTimestamp);
        status.putExtra("face", lastFaceResultTimestamp);
        if (broadcastUpdate) sendBroadcast(status);
        // The health UI refreshes at most every five seconds; persistent logs
        // record only state transitions instead of identical two-second probes.
        if (logTransition) VtuberLog.i("CameraHealth", state + ": " + detail);
    }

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
        // Keep engine tuning initialization lazy: only load native tuning when overlay starts.
        if (nativeLoaded) EngineTuning.initialize(this);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        lastDisplayRotationDegrees = getDisplayRotationDegrees();
        if (displayManager != null) {
            displayRotationListener = new DisplayManager.DisplayListener() {
                @Override public void onDisplayAdded(int displayId) { }
                @Override public void onDisplayRemoved(int displayId) { }
                @Override public void onDisplayChanged(int displayId) {
                    if (displayId == android.view.Display.DEFAULT_DISPLAY) {
                        handleDisplayRotationChanged("DisplayManager callback");
                    }
                }
            };
            displayManager.registerDisplayListener(displayRotationListener,
                    new Handler(Looper.getMainLooper()));
            VtuberLog.i("CameraOrientation", "DisplayManager listener registered; rotation="
                    + lastDisplayRotationDegrees + " degrees");
        }
        faceOrientationListener = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int orientation) {
                if (orientation == ORIENTATION_UNKNOWN) return;
                updateStablePhysicalOrientation(orientation);
            }
        };
        lastLandscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        orientationCallbacks = new ComponentCallbacks() {
            @Override public void onConfigurationChanged(Configuration configuration) {
                applyOrientationLayout(configuration.orientation == Configuration.ORIENTATION_LANDSCAPE);
                handleDisplayRotationChanged("configuration callback");
                if (touchCaptureRequested && touchInputService != null) startRemoteTouchCapture();
            }
            @Override public void onLowMemory() { }
        };
        registerComponentCallbacks(orientationCallbacks);
        createNotificationChannel();
        diagnosticsThread = new HandlerThread("vt-runtime-diagnostics",
                android.os.Process.THREAD_PRIORITY_LOWEST);
        diagnosticsThread.start();
        diagnosticsHandler = new Handler(diagnosticsThread.getLooper());
        diagnosticsHandler.postDelayed(runtimeDiagnostics, 15000L);
        cameraDesiredEnabled = AppSettings.bool(this, AppSettings.CAMERA_ENABLED, false);
        touchGazeEnabled = getSharedPreferences("vtuberdroid_touch", MODE_PRIVATE)
                .getBoolean("gaze_enabled", false);
        touchGazeReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                boolean stopCapture = false;
                synchronized (faceTrackingLock) {
                    if (ACTION_TOUCH_GAZE.equals(intent.getAction())) {
                        float x = intent.getFloatExtra("gaze_x", 0.0f);
                        float y = intent.getFloatExtra("gaze_y", 0.0f);
                        touchGazeX = Math.max(-1.0f, Math.min(1.0f, x));
                        touchGazeY = Math.max(-1.0f, Math.min(1.0f, y));
                    } else if (ACTION_TOUCH_GAZE_ENABLED.equals(intent.getAction())) {
                        touchGazeEnabled = intent.getBooleanExtra(EXTRA_ENABLED, false);
                        stopCapture = !touchGazeEnabled && touchCaptureRequested;
                    }
                    publishFaceTrackingLocked();
                }
                if (stopCapture) stopTouchCapture();
            }
        };
        android.content.IntentFilter touchFilter = new android.content.IntentFilter();
        touchFilter.addAction(ACTION_TOUCH_GAZE);
        touchFilter.addAction(ACTION_TOUCH_GAZE_ENABLED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(touchGazeReceiver, touchFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(touchGazeReceiver, touchFilter);
        }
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
            cameraDesiredEnabled = AppSettings.bool(this, AppSettings.CAMERA_ENABLED, true);
            if (cameraDesiredEnabled && cameraThread == null) {
                requestCameraRestart("Início do overlay: reabrindo a câmera conforme a preferência salva", false);
            }
            if (AppSettings.bool(this, AppSettings.MIC_ENABLED, false) && !micRunning) startMicrophone();
        } else if (ACTION_STOP.equals(action) || ACTION_EXIT.equals(action)) {
            boolean fullExit = ACTION_EXIT.equals(action);
            touchCaptureRequested = false;
            stopTouchCapture();
            cameraDesiredEnabled = AppSettings.bool(this, AppSettings.CAMERA_ENABLED, true);
            AppSettings.prefs(this).edit().putBoolean(AppSettings.MIC_ENABLED, false).apply();
            stopMedia();
            removeOverlay();
            stopForeground(true);
            if (fullExit) {
                Intent complete = new Intent("com.brokenbeterraba.vtuberdroidopt.SHUTDOWN_COMPLETE");
                complete.setPackage(getPackageName());
                sendBroadcast(complete);
                // Close the complete app process after releasing media and overlay resources.
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                        () -> android.os.Process.killProcess(android.os.Process.myPid()), 350L);
            }
            stopSelf();
            return START_NOT_STICKY;
        } else if (ACTION_TOUCH_CAPTURE_START.equals(action)) {
            startTouchCapture();
        } else if (ACTION_TOUCH_CAPTURE_STOP.equals(action)) {
            stopTouchCapture();
            if (!overlayAdded && cameraThread == null && faceThread == null && !micRunning) {
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            }
        } else if (ACTION_TOUCH_CAPTURE_ROTATION.equals(action)) {
            if (touchCaptureRequested && touchInputService != null) startRemoteTouchCapture();
        } else if (ACTION_TOUCH_CAPTURE_STATUS.equals(action)) {
            publishTouchStatus(touchCaptureRequested
                    ? (touchInputService != null ? "RUNNING" : "CONNECTING")
                    : "STOPPED",
                    touchCaptureRequested
                            ? "O leitor ADB permanece sob controle do OverlayService."
                            : "Captura de toque desligada.");
            if (!touchCaptureRequested && !overlayAdded && cameraThread == null
                    && faceThread == null && !micRunning) {
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            }
        } else if (ACTION_CALIBRATE.equals(action)) {
            faceBaselineReady = false;
            poseCalibrationFrames = 0;
            poseCalibrationYaw = poseCalibrationPitch = poseCalibrationRoll = 0.0;
            neutralBlendshapeBaseline.clear();
            neutralCalibrationFrames = 0;
            neutralCalibrationAttempts = 0;
            expressionBaselineReady = false;
            publishCameraStatus("CALIBRATING", "Olhe para a câmera com expressão neutra por aproximadamente 1 segundo.");
        } else if (ACTION_SCALE.equals(action)) {
            scale = Math.max(0.5f, Math.min(2.0f,
                    intent.getFloatExtra(EXTRA_SCALE, 1.0f)));
            if (windowParams != null) {
                saveOverlayPlacement();
                updateOverlaySize();
            } else {
                getSharedPreferences("vtuberdroid_overlay", MODE_PRIVATE).edit()
                        .putFloat("scale", scale).apply();
                if (renderThread == null && cameraThread == null && !micRunning) {
                    stopForeground(true);
                    stopSelf();
                    return START_NOT_STICKY;
                }
            }
        } else if (ACTION_RESET_POSITION.equals(action)) {
            scale = 1.0f;
            portraitX = dp(24);
            portraitY = dp(120);
            portraitPositionSaved = true;
            landscapeX = dp(24);
            landscapeY = dp(24);
            landscapePositionSaved = true;
            if (windowParams != null) {
                windowParams.x = lastLandscape ? landscapeX : portraitX;
                windowParams.y = lastLandscape ? landscapeY : portraitY;
                saveOverlayPlacement();
                updateOverlaySize();
            } else {
                getSharedPreferences("vtuberdroid_overlay", MODE_PRIVATE).edit()
                        .putInt("x", lastLandscape ? landscapeX : portraitX)
                        .putInt("y", lastLandscape ? landscapeY : portraitY)
                        .putFloat("scale", 1.0f)
                        .putInt("portrait_x", portraitX).putInt("portrait_y", portraitY)
                        .putBoolean("portrait_saved", true)
                        .putInt("landscape_x", landscapeX).putInt("landscape_y", landscapeY)
                        .putBoolean("landscape_saved", true)
                        .apply();
                if (renderThread == null && cameraThread == null && !micRunning) {
                    stopForeground(true);
                    stopSelf();
                    return START_NOT_STICKY;
                }
            }
        } else if (ACTION_TOUCH.equals(action)) {
            touchThrough = intent.getBooleanExtra(EXTRA_ENABLED, false);
            updateTouchFlags();
        } else if (ACTION_TOUCH_GAZE_ENABLED.equals(action)) {
            synchronized (faceTrackingLock) {
                touchGazeEnabled = intent.getBooleanExtra(EXTRA_ENABLED, false);
                publishFaceTrackingLocked();
            }
            VtuberLog.i("TouchGaze", "Touch-follow gaze enabled=" + touchGazeEnabled);
        } else if (ACTION_MODEL.equals(action)) {
            if (!nativeLoaded) {
                VtuberLog.e("OverlayService", "Model selection ignored: native engine did not load", null);
                return START_NOT_STICKY;
            }
            selectedModelPath = intent.getStringExtra(EXTRA_MODEL);
            ensureOverlay();
            restartRenderEngine();
        } else if (ACTION_EXPRESSION.equals(action)) {
            String path = intent.getStringExtra(EXTRA_ASSET_PATH);
            if (nativeLoaded && path != null && isAssetInsideActiveModel(path)) {
                // Rust keeps this command queued until the render loop consumes it,
                // including when the user selects an expression just before startup.
                nativePlayExpression(path);
                VtuberLog.i("ModelAnimation", "Expression queued: " + path);
            } else {
                VtuberLog.w("ModelAnimation", "Expression request ignored: overlay renderer is not running");
            }
        } else if (ACTION_VARIANT.equals(action)) {
            String path = intent.getStringExtra(EXTRA_ASSET_PATH);
            boolean enabled = intent.getBooleanExtra(EXTRA_ENABLED, false);
            if (nativeLoaded && path != null && isAssetInsideActiveModel(path)) {
                persistVariantState(path, enabled);
                nativeSetVariant(path, enabled);
                VtuberLog.i("ModelVariant", (enabled ? "Enabled: " : "Disabled: ") + path);
            } else {
                VtuberLog.w("ModelVariant", "Variant request ignored: engine or model asset unavailable");
            }
        } else if (ACTION_PART_VISIBILITY.equals(action)) {
            String partId = intent.getStringExtra(EXTRA_PART_ID);
            boolean visible = intent.getBooleanExtra(EXTRA_ENABLED, true);
            if (nativeLoaded && isSafePartId(partId)) {
                nativeSetPartVisibility(partId, visible);
                VtuberLog.i("ModelPart", (visible ? "Visible: " : "Hidden: ") + partId);
            } else {
                VtuberLog.w("ModelPart", "Part visibility request ignored: invalid ID or native engine unavailable");
            }
        } else if (ACTION_MOTION.equals(action)) {
            String path = intent.getStringExtra(EXTRA_ASSET_PATH);
            if (nativeLoaded && path != null && isAssetInsideActiveModel(path)) {
                // Motions use the same deferred command queue as expressions.
                nativePlayMotion(path);
                VtuberLog.i("ModelAnimation", "Motion queued: " + path);
            } else {
                VtuberLog.w("ModelAnimation", "Motion request ignored: overlay renderer is not running");
            }
        } else if (ACTION_STOP_EXPRESSIONS.equals(action)) {
            if (nativeLoaded) {
                // The native engine queues stop commands until the next frame.
                // Do not drop a user action merely because the SurfaceView/render
                // thread has not started yet.
                nativeStopExpressions();
                VtuberLog.i("ModelAnimation", "Stop-expressions command queued");
            } else {
                VtuberLog.w("ModelAnimation", "Stop-expressions ignored: native engine unavailable");
            }
        } else if (ACTION_STOP_MOTIONS.equals(action)) {
            if (nativeLoaded) {
                nativeStopMotions();
                VtuberLog.i("ModelAnimation", "Stop-motions command queued");
            } else {
                VtuberLog.w("ModelAnimation", "Stop-motions ignored: native engine unavailable");
            }
        } else if (ACTION_CAMERA.equals(action)) {
            cameraDesiredEnabled = intent.getBooleanExtra(EXTRA_ENABLED, false);
            AppSettings.prefs(this).edit().putBoolean(AppSettings.CAMERA_ENABLED, cameraDesiredEnabled).apply();
            if (cameraDesiredEnabled) {
                requestCameraRestart("Reinício solicitado pelo usuário", true);
            } else {
                if (faceOrientationListener != null) faceOrientationListener.disable();
                pendingDeviceOrientationDegrees = -1;
                pendingDeviceOrientationSinceMs = 0L;
                new Thread(this::stopCameraCapture, "vt-camera-stop").start();
            }
        } else if (ACTION_MIC.equals(action)) {
            boolean enabled = intent.getBooleanExtra(EXTRA_ENABLED, false);
            AppSettings.prefs(this).edit().putBoolean(AppSettings.MIC_ENABLED, enabled).apply();
            if (enabled) startMicrophone();
            else stopMicrophone();
            synchronized (faceTrackingLock) { publishFaceTrackingLocked(); }
        } else if (ACTION_CONFIG.equals(action)) {
            boolean wasCameraRunning = cameraThread != null || faceThread != null
                    || cameraDevice != null || cameraSession != null;
            boolean cameraConfigChanged = !currentCameraConfigKey().equals(appliedCameraConfig);
            if (wasCameraRunning && cameraDesiredEnabled && cameraConfigChanged) {
                requestCameraRestart("Resolução, FPS ou câmera alterados", true);
            }
            if (nativeLoaded) {
                int newTextureSide = AppSettings.textureSide(this);
                int newTextureBudget = AppSettings.textureBudget(this);
                nativeSetTextureConfig(newTextureSide, newTextureBudget, AppSettings.renderFps(this), AppSettings.physicsFps(this));
                boolean texturesChanged = newTextureSide != appliedTextureSide
                        || newTextureBudget != appliedTextureBudgetMb;
                // Camera/FPS/sensitivity changes do not require tearing down Live2D.
                if (texturesChanged && renderThread != null && renderThread.isAlive()) {
                    restartRenderEngine();
                }
            }
            if (!wasCameraRunning && (renderThread == null || !renderThread.isAlive())) {
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        return START_STICKY;
    }

    private boolean isAssetInsideActiveModel(String assetPath) {
        if (selectedModelPath == null || selectedModelPath.isEmpty()) return false;
        try {
            java.io.File model = new java.io.File(selectedModelPath).getCanonicalFile();
            java.io.File root = model.getParentFile();
            java.io.File asset = new java.io.File(assetPath).getCanonicalFile();
            return root != null && asset.toPath().startsWith(root.toPath());
        } catch (java.io.IOException error) {
            VtuberLog.w("ModelAnimation", "Could not validate animation path: " + error);
            return false;
        }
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
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (touchThrough) viewFlags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;

        boolean initialLandscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        lastLandscape = initialLandscape;
        windowParams = new WindowManager.LayoutParams(
                Math.max(dp(120), (int) (dp(initialLandscape ? 260 : 220) * scale)),
                Math.max(dp(140), (int) (dp(initialLandscape ? 220 : 260) * scale)),
                type, viewFlags, PixelFormat.TRANSLUCENT);
        windowParams.gravity = Gravity.TOP | Gravity.START;
        android.content.SharedPreferences placement = getSharedPreferences("vtuberdroid_overlay", MODE_PRIVATE);
        scale = placement.getFloat("scale", scale);
        portraitX = placement.getInt("portrait_x", -1);
        portraitY = placement.getInt("portrait_y", -1);
        portraitPositionSaved = placement.getBoolean("portrait_saved", portraitX != -1 || portraitY != -1);
        landscapeX = placement.getInt("landscape_x", -1);
        landscapeY = placement.getInt("landscape_y", -1);
        landscapePositionSaved = placement.getBoolean("landscape_saved", landscapeX != -1 || landscapeY != -1);
        boolean activePositionSaved = initialLandscape ? landscapePositionSaved : portraitPositionSaved;
        if (activePositionSaved) {
            windowParams.x = initialLandscape ? landscapeX : portraitX;
            windowParams.y = initialLandscape ? landscapeY : portraitY;
        } else {
            // Migrate the previous single-position preference on first run after upgrade.
            windowParams.x = placement.getInt("x", dp(24));
            windowParams.y = placement.getInt("y", dp(120));
        }
        updateOverlaySize();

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

    private String selectedModelPreferenceKey() {
        if (selectedModelPath == null) return "";
        try { return new java.io.File(selectedModelPath).getCanonicalPath(); }
        catch (java.io.IOException ignored) { return new java.io.File(selectedModelPath).getAbsolutePath(); }
    }

    private void persistVariantState(String path, boolean enabled) {
        String key = selectedModelPreferenceKey();
        if (key.isEmpty()) return;
        android.content.SharedPreferences preferences =
                getSharedPreferences("vtuberdroid_variants", MODE_PRIVATE);
        Set<String> selected = new HashSet<>(preferences.getStringSet(key, Collections.emptySet()));
        if (enabled) selected.add(path); else selected.remove(path);
        preferences.edit().putStringSet(key, selected).apply();
    }

    private void restoreSavedModelVariants() {
        String key = selectedModelPreferenceKey();
        if (key.isEmpty()) return;
        Set<String> selected = new HashSet<>(getSharedPreferences("vtuberdroid_variants", MODE_PRIVATE)
                .getStringSet(key, Collections.emptySet()));
        for (String path : selected) {
            if (isAssetInsideActiveModel(path)) nativeSetVariant(path, true);
            else VtuberLog.w("ModelVariant", "Saved variant skipped because it is outside the selected model: " + path);
        }
        Set<String> hiddenParts = new HashSet<>(getSharedPreferences("vtuberdroid_parts", MODE_PRIVATE)
                .getStringSet(key, Collections.emptySet()));
        for (String partId : hiddenParts) {
            if (isSafePartId(partId)) nativeSetPartVisibility(partId, false);
            else VtuberLog.w("ModelPart", "Saved part visibility skipped because its ID is invalid");
        }
        String expressionKey = key + ":face_expression";
        String savedFaceExpression = getSharedPreferences("vtuberdroid_models", MODE_PRIVATE)
                .getString(expressionKey, null);
        if (savedFaceExpression != null && isAssetInsideActiveModel(savedFaceExpression)) {
            nativePlayExpression(savedFaceExpression);
            VtuberLog.i("ModelAnimation", "Restored saved facial expression: " + savedFaceExpression);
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
        if (nativeLoaded) {
            appliedTextureSide = AppSettings.textureSide(this);
            appliedTextureBudgetMb = AppSettings.textureBudget(this);
            nativeSetTextureConfig(appliedTextureSide, appliedTextureBudgetMb, AppSettings.renderFps(this), AppSettings.physicsFps(this));
            nativeSetCacheDirectory(getCacheDir().getAbsolutePath());
            restoreSavedModelVariants();
        }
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
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                saveOverlayPlacement();
                return true;
            default:
                return true;
        }
    }

    private void saveOverlayPlacement() {
        if (windowParams == null) return;
        android.content.SharedPreferences.Editor editor =
                getSharedPreferences("vtuberdroid_overlay", MODE_PRIVATE).edit()
                        .putInt("x", windowParams.x)
                        .putInt("y", windowParams.y)
                        .putFloat("scale", scale);
        if (lastLandscape) {
            landscapeX = windowParams.x;
            landscapeY = windowParams.y;
            landscapePositionSaved = true;
            editor.putInt("landscape_x", landscapeX).putInt("landscape_y", landscapeY)
                    .putBoolean("landscape_saved", true);
        } else {
            portraitX = windowParams.x;
            portraitY = windowParams.y;
            portraitPositionSaved = true;
            editor.putInt("portrait_x", portraitX).putInt("portrait_y", portraitY)
                    .putBoolean("portrait_saved", true);
        }
        // Keep both orientations in storage; this also makes "reset position"
        // persist the inactive orientation instead of only the currently visible one.
        editor.putInt("portrait_x", portraitX).putInt("portrait_y", portraitY)
                .putBoolean("portrait_saved", portraitPositionSaved)
                .putInt("landscape_x", landscapeX).putInt("landscape_y", landscapeY)
                .putBoolean("landscape_saved", landscapePositionSaved);
        editor.apply();
    }

    private void updateTouchFlags() {
        if (surfaceView == null || windowParams == null) return;
        if (touchThrough) {
            windowParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            // Android 12+ blocks touch-through from opaque application overlays.
            // Stay at the documented maximum obscuring opacity while pass-through is enabled.
            windowParams.alpha = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? 0.8f : 1.0f;
        } else {
            windowParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            windowParams.alpha = 1.0f;
        }
        try { windowManager.updateViewLayout(surfaceView, windowParams); }
        catch (RuntimeException ignored) { }
    }

    private void updateOverlaySize() {
        if (surfaceView == null || windowParams == null) return;
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        windowParams.width = Math.max(dp(120), (int) (dp(landscape ? 260 : 220) * scale));
        windowParams.height = Math.max(dp(140), (int) (dp(landscape ? 220 : 260) * scale));
        try { windowManager.updateViewLayout(surfaceView, windowParams); }
        catch (RuntimeException ignored) { }
    }

    private void applyOrientationLayout(boolean landscape) {
        if (surfaceView == null || windowParams == null || !overlayAdded || landscape == lastLandscape) return;
        // Persist the outgoing orientation before switching to its counterpart.
        saveOverlayPlacement();
        if (lastLandscape) {
            landscapeX = windowParams.x;
            landscapeY = windowParams.y;
            landscapePositionSaved = true;
        } else {
            portraitX = windowParams.x;
            portraitY = windowParams.y;
            portraitPositionSaved = true;
        }
        lastLandscape = landscape;
        windowParams.width = Math.max(dp(120), (int) (dp(landscape ? 260 : 220) * scale));
        windowParams.height = Math.max(dp(140), (int) (dp(landscape ? 220 : 260) * scale));
        if (landscape && landscapePositionSaved) {
            windowParams.x = landscapeX;
            windowParams.y = landscapeY;
        } else if (!landscape && portraitPositionSaved) {
            windowParams.x = portraitX;
            windowParams.y = portraitY;
        } else {
            windowParams.x = dp(24);
            windowParams.y = dp(landscape ? 24 : 120);
        }
        android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(metrics);
        // Keep intentional off-screen placement. Only recover when the entire
        // overlay is outside the new orientation's display bounds.
        boolean completelyOutside = windowParams.x >= metrics.widthPixels
                || windowParams.y >= metrics.heightPixels
                || windowParams.x + windowParams.width <= 0
                || windowParams.y + windowParams.height <= 0;
        if (completelyOutside) {
            windowParams.x = dp(24);
            windowParams.y = dp(landscape ? 24 : 120);
            VtuberLog.i("Overlay", "Overlay was fully outside after rotation; restored to visible position");
        }
        try { windowManager.updateViewLayout(surfaceView, windowParams); saveOverlayPlacement(); }
        catch (RuntimeException error) { VtuberLog.w("Overlay", "Orientation layout update failed: " + error); }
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
        if (nativeLoaded) nativeSetLipSyncActive(true);
        synchronized (faceTrackingLock) { publishFaceTrackingLocked(); }

        audioThread = new Thread(() -> {
            short[] samples = new short[1024];
            float smoothed = 0.0f;
            try {
                while (micRunning && !Thread.currentThread().isInterrupted()) {
                    int count;
                    try { count = recorder.read(samples, 0, samples.length); }
                    catch (IllegalStateException error) { break; }
                    if (count < 0) {
                        VtuberLog.w("Microphone", "AudioRecord read failed with code=" + count);
                        break;
                    }
                    if (count == 0) continue;
                double sum = 0.0;
                for (int i = 0; i < count; i++) {
                    double value = samples[i] / 32768.0;
                    sum += value * value;
                }
                float rms = (float) Math.sqrt(sum / count);
                float noiseGate = AppSettings.integer(this, AppSettings.MIC_NOISE_GATE, 8) / 1000.0f;
                float micGain = 16.0f * AppSettings.integer(this, AppSettings.MIC_LIPSYNC_SENSITIVITY, 100) / 100.0f;
                float target = Math.max(0.0f, Math.min(1.0f, (rms - noiseGate) * micGain));
                smoothed += (target - smoothed) * 0.35f;
                    if (nativeLoaded) nativeSetLipSync(smoothed);
                }
            } finally {
                boolean failedWhileRunning = micRunning;
                micRunning = false;
                if (failedWhileRunning) {
                    if (audioRecord == recorder) audioRecord = null;
                    if (audioThread == Thread.currentThread()) audioThread = null;
                    try { recorder.stop(); } catch (RuntimeException ignored) { }
                    try { recorder.release(); } catch (RuntimeException ignored) { }
                    VtuberLog.w("Microphone", "Audio capture ended unexpectedly; resources released");
                }
                if (nativeLoaded) {
                    nativeSetLipSync(0.0f);
                    nativeSetLipSyncActive(false);
                }
                synchronized (faceTrackingLock) { publishFaceTrackingLocked(); }
            }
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
        if (nativeLoaded) {
            nativeSetLipSync(0.0f);
            nativeSetLipSyncActive(false);
        }
        synchronized (faceTrackingLock) { publishFaceTrackingLocked(); }
    }

    private String currentCameraConfigKey() {
        return AppSettings.string(this, AppSettings.CAMERA_FACING, "front") + "|"
                + AppSettings.string(this, AppSettings.CAMERA_SIZE, "original") + "|"
                + AppSettings.cameraFps(this) + "|"
                + AppSettings.integer(this, AppSettings.FACE_DETECTION_CONFIDENCE, 40) + "|"
                + AppSettings.integer(this, AppSettings.FACE_PRESENCE_CONFIDENCE, 40) + "|"
                + AppSettings.integer(this, AppSettings.FACE_TRACKING_CONFIDENCE, 35);
    }

    private synchronized void startCameraCapture() {
        if (cameraThread != null && !cameraThread.isAlive()) cameraThread = null;
        if (faceThread != null && !faceThread.isAlive()) {
            faceThread = null;
            faceHandler = null;
            faceLandmarker = null;
        }
        if (cameraThread != null || faceThread != null || cameraDevice != null) {
            VtuberLog.w("Camera", "Camera start ignored: previous capture/inference session is still stopping");
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            VtuberLog.w("Camera", "Camera permission missing");
            publishCameraStatus("PERMISSION_REQUIRED", "Conceda a permissão de câmera para iniciar o FaceTrack.");
            cameraDesiredEnabled = false;
            AppSettings.prefs(this).edit().putBoolean(AppSettings.CAMERA_ENABLED, false).apply();
            return;
        }

        if (faceOrientationListener != null && faceOrientationListener.canDetectOrientation()) {
            faceOrientationListener.enable();
        }
        final long token = ++cameraGeneration;
        lastCameraRotation = -1;
        lastInferenceRotation = -1;
        lastCameraFrameTimestamp = 0L;
        lastFaceResultTimestamp = 0L;
        lastInferenceCompletedTimestamp = 0L;
        faceTrackerStartupTimestampMs = SystemClock.elapsedRealtime();
        faceLandmarker = null;
        faceLandmarkerInitError = null;
        poseCalibrationFrames = 0;
        poseCalibrationYaw = poseCalibrationPitch = poseCalibrationRoll = 0.0;
        cameraHealthHandler.removeCallbacks(cameraHealthCheck);
        publishCameraStatus("STARTING", "Abrindo câmera e inicializando o rastreador facial…");
        cameraHealthHandler.postDelayed(cameraHealthCheck, 4000L);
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
            // Only use normal real-time YUV output sizes. High-resolution still
            // capture modes are intentionally excluded from the "original" option.
            java.util.ArrayList<Size> supportedSizes = new java.util.ArrayList<>(Arrays.asList(sizes));
            final int wantedWidth = AppSettings.cameraWidth(this);
            final int wantedHeight = AppSettings.cameraHeight(this);
            final Size chosen;
            if (wantedWidth <= 0 || wantedHeight <= 0) {
                // "Original" means the largest useful real-time input for FaceTrack.
                // The model input is capped at 640x480, so larger Camera2 streams
                // only add bandwidth and CPU conversion cost.
                java.util.ArrayList<Size> normalVideoSizes = new java.util.ArrayList<>();
                for (Size candidate : supportedSizes) {
                    double ratio = (double) Math.max(candidate.getWidth(), candidate.getHeight())
                            / Math.max(1, Math.min(candidate.getWidth(), candidate.getHeight()));
                    if (ratio >= 1.25 && ratio <= 2.0
                            && CameraSizeMath.isWithinSourceLimit(candidate.getWidth(), candidate.getHeight())) {
                        normalVideoSizes.add(candidate);
                    }
                }
                if (normalVideoSizes.isEmpty()) {
                    for (Size candidate : supportedSizes) {
                        if (CameraSizeMath.isWithinSourceLimit(candidate.getWidth(), candidate.getHeight())) {
                            normalVideoSizes.add(candidate);
                        }
                    }
                }
                if (normalVideoSizes.isEmpty()) {
                    // No stream fits the inference budget. Use the smallest available
                    // stream rather than opening a multi-megapixel camera output.
                    chosen = Collections.min(supportedSizes,
                            Comparator.comparingLong(size -> (long) size.getWidth() * size.getHeight()));
                } else {
                    // Automatic mode adapts to low-memory phones: 480x360 has 44%
                    // fewer pixels than 640x480, reducing MediaPipe CPU work while
                    // retaining enough facial detail for head pose and expressions.
                    android.app.ActivityManager activityManager =
                            (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
                    boolean lowMemoryDevice = activityManager != null
                            && (activityManager.isLowRamDevice() || activityManager.getMemoryClass() <= 256);
                    final int autoWidth = lowMemoryDevice ? 480 : 640;
                    final int autoHeight = lowMemoryDevice ? 360 : 480;
                    final double autoAspect = (double) autoWidth / autoHeight;
                    final double autoArea = (double) autoWidth * autoHeight;
                    chosen = Collections.min(normalVideoSizes, Comparator.comparingDouble(size -> {
                        double aspectDifference = Math.abs((double) size.getWidth()
                                / Math.max(1, size.getHeight()) - autoAspect);
                        double areaRatio = (double) size.getWidth() * size.getHeight() / autoArea;
                        return Math.abs(Math.log(Math.max(0.01, areaRatio))) * 0.65
                                + aspectDifference * 0.80;
                    }));
                    VtuberLog.i("Camera", "Automatic FaceTrack input target="
                            + autoWidth + "x" + autoHeight
                            + " (lowMemory=" + lowMemoryDevice + ")");
                }
                VtuberLog.i("Camera", "Automatic profile selected " + chosen.getWidth() + "x"
                        + chosen.getHeight() + " from " + supportedSizes.size() + " supported YUV sizes");
            } else {
                final double targetAspect = (double) wantedWidth / wantedHeight;
                final double targetArea = (double) wantedWidth * wantedHeight;
                java.util.ArrayList<Size> withinInferenceBudget = new java.util.ArrayList<>();
                for (Size candidate : supportedSizes) {
                    if (CameraSizeMath.isWithinSourceLimit(candidate.getWidth(), candidate.getHeight())) {
                        withinInferenceBudget.add(candidate);
                    }
                }
                if (withinInferenceBudget.isEmpty()) {
                    // No camera output fits the inference budget. Minimize source
                    // bandwidth and let the bounded converter resize it once.
                    chosen = Collections.min(supportedSizes,
                            Comparator.comparingLong(size -> (long) size.getWidth() * size.getHeight()));
                    VtuberLog.w("Camera", "No YUV camera output fits the 640x480 FaceTrack source budget; selected the smallest available stream");
                } else {
                    // Filter first, score second: an exact-aspect 720p stream must
                    // never beat a slightly different 480p stream on quality.
                    chosen = Collections.min(withinInferenceBudget, Comparator.comparingDouble(size -> {
                        double aspectDifference = Math.abs((double) size.getWidth()
                                / Math.max(1, size.getHeight()) - targetAspect);
                        double areaRatio = (double) size.getWidth() * size.getHeight() / targetArea;
                        double areaPenalty = Math.abs(Math.log(Math.max(0.01, areaRatio)));
                        return areaPenalty * 0.65 + aspectDifference * 0.80;
                    }));
                }
            }
            Integer sensor = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
            cameraSensorOrientation = sensor == null ? 0 : sensor;
            final Range<Integer> selectedFpsRange = chooseFps(characteristics, map, chosen);
            appliedCameraConfig = currentCameraConfigKey();
            VtuberLog.i("Camera", "Selected " + wantedFacing + " camera " + cameraId + " stream "
                    + chosen.getWidth() + "x" + chosen.getHeight()
                    + ", requested FPS=" + (AppSettings.cameraFps(this) <= 0 ? "ORIGINAL" : AppSettings.cameraFps(this))
                    + ", effective AE range=" + selectedFpsRange);

            // Prefer a camera-provided RGBA stream at the exact selected size.
            // This lets MediaPipe wrap the camera Image directly, skipping CPU YUV conversion.
            Size[] rgbaSizes = map.getOutputSizes(android.graphics.ImageFormat.FLEX_RGBA_8888);
            boolean exactRgbaSize = false;
            // Keep GPU/RGBA wrapping for small inputs only. High-resolution camera
            // frames use the existing YUV path, which downsamples inference to 640x480.
            if (rgbaSizes != null && chosen.getWidth() <= 640 && chosen.getHeight() <= 480) {
                for (Size rgbaSize : rgbaSizes) {
                    if (rgbaSize.getWidth() == chosen.getWidth()
                            && rgbaSize.getHeight() == chosen.getHeight()) {
                        exactRgbaSize = true;
                        break;
                    }
                }
            }
            final int cameraImageFormat = exactRgbaSize
                    ? android.graphics.ImageFormat.FLEX_RGBA_8888
                    : android.graphics.ImageFormat.YUV_420_888;
            final ImageReader reader = ImageReader.newInstance(
                    chosen.getWidth(), chosen.getHeight(), cameraImageFormat, 2);
            imageReader = reader;
            VtuberLog.i("Camera", "Face inference input="
                    + (exactRgbaSize ? "RGBA direct (<=640x480)" : "YUV resized to max 640x480")
                    + "; camera stream=" + chosen.getWidth() + "x" + chosen.getHeight());
            final AtomicBoolean faceFrameInFlight = new AtomicBoolean(false);
            final CameraFrameBuffer frameBuffer = new CameraFrameBuffer();
            // Prefer GPU inference where supported, but keep a CPU options set
            // ready so older/quirky Android drivers never prevent face tracking.
            final FaceLandmarker.FaceLandmarkerOptions gpuFaceOptions = buildFaceLandmarkerOptions(true);
            final FaceLandmarker.FaceLandmarkerOptions cpuFaceOptions = buildFaceLandmarkerOptions(false);

            // Camera2 only copies frames. MediaPipe runs on its own serialized
            // worker so stop/reconfigure cannot close a task during inference.
            final HandlerThread inferenceThread = new HandlerThread("vt-face-inference");
            inferenceThread.start();
            final Handler inferenceHandler = new Handler(inferenceThread.getLooper());
            faceThread = inferenceThread;
            faceHandler = inferenceHandler;
            inferenceHandler.post(() -> {
                FaceLandmarker created = null;
                try {
                    created = createFaceLandmarkerWithFallback(gpuFaceOptions, cpuFaceOptions);
                    if (!isCameraGenerationCurrent(token, ownerThread, reader)) {
                        created.close();
                        return;
                    }
                    faceLandmarker = created;
                    // This worker exclusively owns the new session's face state.
                    // Reset all pose/expression calibration here, after the old
                    // worker has fully stopped, so an in-flight old frame cannot
                    // overwrite the new session's neutral reference.
                    faceBaselineReady = false;
                    faceBaseYaw = faceBasePitch = faceBaseRoll = 0.0f;
                    lastValidPoseYaw = lastValidPosePitch = lastValidPoseRoll = 0.0f;
                    hasLastValidPose = false;
                    neutralBlendshapeBaseline.clear();
                    neutralCalibrationFrames = 0;
                    neutralCalibrationAttempts = 0;
                    expressionBaselineReady = false;
                    lastFaceTimestamp = 0L;
                    lastFaceInferenceTimestamp = 0L;
                    lastFaceDiagnosticsTimestamp = 0L;
                    // The task is new for every camera session; do not recreate it
                    // again on the first frame just because the prior session used
                    // a different rotation.
                    lastInferenceRotation = -1;
                    lastRecenterTimestamp = System.currentTimeMillis();
                    faceTrackingLost = false;
                    faceLostAtMs = 0L;
                    VtuberLog.i("FaceTrack", "FaceLandmarker initialized on dedicated inference worker; delegate="
                            + (faceLandmarkerGpuActive ? "GPU" : "CPU"));
                } catch (Throwable error) {
                    if (created != null) {
                        try { created.close(); } catch (Throwable ignored) { }
                    }
                    faceLandmarkerInitError = error.getClass().getSimpleName()
                            + (error.getMessage() == null ? "" : ": " + error.getMessage());
                    VtuberLog.e("FaceTrack", "Could not initialize FaceLandmarker", error);
                }
            });

            reader.setOnImageAvailableListener(availableReader -> {
                Image image = null;
                Bitmap bitmap = null;
                try {
                    // Do not touch a reader after its generation has been invalidated.
                    // Teardown waits for this camera worker before closing the reader.
                    if (!isCameraGenerationCurrent(token, ownerThread, reader)) return;
                    image = availableReader.acquireLatestImage();
                    if (image == null) return;
                    lastCameraFrameTimestamp = SystemClock.elapsedRealtime();
                    cameraFrameCount.incrementAndGet();
                    // Acquire and immediately release camera buffers when inference is busy.
                    if (!faceFrameInFlight.compareAndSet(false, true)) {
                        droppedCameraFrameCount.incrementAndGet();
                        image.close();
                        image = null;
                        return;
                    }
                    // Use the camera RGBA buffer directly when available. YUV-only
                    // camera HALs keep the old conversion path as a compatibility fallback.
                    lastCameraFrameWidth = image.getWidth();
                    lastCameraFrameHeight = image.getHeight();
                    final boolean directRgba = image.getFormat()
                            == android.graphics.ImageFormat.FLEX_RGBA_8888;
                    final Image directImage;
                    if (directRgba) {
                        directImage = image;
                        image = null; // inference worker owns this camera buffer now
                        lastFrameConversionDurationMs = 0L;
                    } else {
                        long conversionStarted = SystemClock.elapsedRealtime();
                        // Keep the camera stream at its negotiated native size, but cap the
                        // CPU YUV conversion/inference input at 640x480 while preserving
                        // aspect ratio. This prevents multi-megapixel per-pixel Java work.
                        bitmap = yuv420ToBitmap(image, 640, 480, frameBuffer);
                        lastFrameConversionDurationMs = SystemClock.elapsedRealtime() - conversionStarted;
                        image.close();
                        image = null;
                        if (bitmap == null) {
                            faceFrameInFlight.set(false);
                            return;
                        }
                        FaceTrackDiagnostics.publishFrame(bitmap, getCameraRotationDegrees(characteristics));
                        directImage = null;
                    }
                    final int frameRotation = getCameraRotationDegrees(characteristics);
                    final Bitmap frameBitmap = bitmap;
                    bitmap = null;
                    if (!isCameraGenerationCurrent(token, ownerThread, reader)) {
                        recycleCameraFrame(frameBitmap);
                        faceFrameInFlight.set(false);
                        return;
                    }
                    boolean posted = inferenceHandler.post(() -> {
                        MPImage mpImage = null;
                        try {
                            if (!isCameraGenerationCurrent(token, ownerThread, reader)) return;
                            if (lastInferenceRotation != frameRotation) {
                                VtuberLog.i("CameraOrientation", "Frame rotation changed "
                                        + lastInferenceRotation + " -> " + frameRotation
                                        + " degrees; keeping the same FaceLandmarker VIDEO task "
                                        + "and neutral calibration because rotation is per-frame metadata");
                                lastInferenceRotation = frameRotation;
                            }
                            FaceLandmarker detector = faceLandmarker;
                            if (detector == null) return;
                            lastInferenceFrameWidth = directImage != null
                                    ? directImage.getWidth() : frameBitmap.getWidth();
                            lastInferenceFrameHeight = directImage != null
                                    ? directImage.getHeight() : frameBitmap.getHeight();
                            mpImage = directImage != null
                                    ? new MediaImageBuilder(directImage).build()
                                    : new BitmapImageBuilder(frameBitmap).build();
                            ImageProcessingOptions processingOptions = ImageProcessingOptions.builder()
                                    .setRotationDegrees(frameRotation)
                                    .build();
                            long timestamp = SystemClock.uptimeMillis();
                            if (timestamp <= lastFaceInferenceTimestamp) {
                                timestamp = lastFaceInferenceTimestamp + 1L;
                            }
                            lastFaceInferenceTimestamp = timestamp;
                            long inferenceStarted = SystemClock.elapsedRealtime();
                            FaceLandmarkerResult result = detector.detectForVideo(mpImage, processingOptions, timestamp);
                            lastInferenceCompletedTimestamp = SystemClock.elapsedRealtime();
                            lastInferenceDurationMs = lastInferenceCompletedTimestamp - inferenceStarted;
                            inferenceFrameCount.incrementAndGet();
                            handleFaceResults(result, token, frameRotation);
                        } catch (Throwable error) {
                            VtuberLog.e("FaceTrack", "MediaPipe inference failed", error);
                            // Some GPU drivers allow task creation but fail on the
                            // first real inference. Disable that delegate and retry
                            // subsequent frames on CPU rather than losing tracking.
                            if (faceLandmarkerGpuActive) {
                                FaceLandmarker failedDetector = faceLandmarker;
                                faceLandmarker = null;
                                faceLandmarkerGpuActive = false;
                                faceLandmarkerGpuUnavailable = true;
                                if (failedDetector != null) {
                                    try { failedDetector.close(); } catch (Throwable ignored) { }
                                }
                                try {
                                    faceLandmarker = FaceLandmarker.createFromOptions(this, cpuFaceOptions);
                                    VtuberLog.w("FaceTrack", "GPU inference failed; CPU fallback initialized");
                                } catch (Throwable fallbackError) {
                                    faceLandmarkerInitError = fallbackError.getClass().getSimpleName()
                                            + (fallbackError.getMessage() == null ? "" : ": " + fallbackError.getMessage());
                                    VtuberLog.e("FaceTrack", "CPU fallback after GPU inference failure also failed", fallbackError);
                                }
                            }
                        } finally {
                            if (mpImage != null) {
                                try { mpImage.close(); } catch (Throwable ignored) { }
                            }
                            // Keep the camera Image alive until synchronous VIDEO inference ends.
                            if (directImage != null) {
                                try { directImage.close(); } catch (Throwable ignored) { }
                            }
                            // MPImage may recycle its backing Bitmap on close.
                            recycleCameraFrame(frameBitmap);
                            if (cameraGeneration == token) faceFrameInFlight.set(false);
                        }
                    });
                    if (!posted) {
                        if (directImage != null) {
                            try { directImage.close(); } catch (Throwable ignored) { }
                        }
                        recycleCameraFrame(frameBitmap);
                        faceFrameInFlight.set(false);
                        VtuberLog.w("FaceTrack", "Inference worker rejected a camera frame");
                    }
                } catch (Throwable error) {
                    if (image != null) try { image.close(); } catch (Throwable ignored) { }
                    recycleCameraFrame(bitmap);
                    faceFrameInFlight.set(false);
                    VtuberLog.e("FaceTrack", "Could not copy/queue camera frame", error);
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
                        final CountDownLatch sessionClosed = new CountDownLatch(1);
                        cameraSessionClosedLatch = sessionClosed;
                        cameraSessionCreatePending = true;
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
                                            cameraSessionCreatePending = false;
                                            CaptureRequest.Builder request =
                                                    camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                            request.addTarget(reader.getSurface());
                                            request.set(CaptureRequest.CONTROL_MODE,
                                                    CaptureRequest.CONTROL_MODE_AUTO);
                                            int[] afModes = characteristics.get(
                                                    CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
                                            if (afModes != null) {
                                                for (int mode : afModes) {
                                                    if (mode == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO) {
                                                        request.set(CaptureRequest.CONTROL_AF_MODE,
                                                                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
                                                        break;
                                                    }
                                                }
                                            }
                                            request.set(CaptureRequest.CONTROL_AWB_MODE,
                                                    CaptureRequest.CONTROL_AWB_MODE_AUTO);
                                            request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                                    selectedFpsRange);
                                            session.setRepeatingRequest(request.build(), null, ownerHandler);
                                            VtuberLog.i("Camera", "Low-resolution camera capture is running");
                                            publishCameraStatus("WAITING_FRAMES", "Sessão configurada; aguardando os primeiros quadros da câmera.");
                                        } catch (Throwable error) {
                                            VtuberLog.e("Camera", "Could not configure repeating camera request", error);
                                            cameraSession = session;
                                            cameraSessionCreatePending = false;
                                            try { session.close(); } catch (Throwable ignored) {
                                                sessionClosed.countDown();
                                            }
                                            stopCameraCaptureForGeneration(token);
                                        }
                                    }

                                    @Override public void onConfigureFailed(CameraCaptureSession session) {
                                        VtuberLog.e("Camera", "Camera capture session configuration failed", null);
                                        // Keep the create-pending flag until onClosed is delivered,
                                        // so teardown knows it must await this callback.
                                        try { session.close(); } catch (Throwable ignored) {
                                            sessionClosed.countDown();
                                            cameraSessionCreatePending = false;
                                        }
                                        stopCameraCaptureForGeneration(token);
                                    }

                                    @Override public void onClosed(CameraCaptureSession session) {
                                        if (cameraSession == session) cameraSession = null;
                                        if (cameraSessionClosedLatch == sessionClosed) {
                                            cameraSessionCreatePending = false;
                                        }
                                        sessionClosed.countDown();
                                        VtuberLog.i("Camera", "CameraCaptureSession.onClosed delivered");
                                    }
                                }, ownerHandler);
                    } catch (Throwable error) {
                        VtuberLog.e("Camera", "Camera onOpened callback failed", error);
                        CountDownLatch pendingClose = cameraSessionClosedLatch;
                        if (pendingClose != null && cameraSessionCreatePending) {
                            pendingClose.countDown();
                            cameraSessionCreatePending = false;
                        }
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

    private boolean isCameraGenerationCurrent(
            long token, HandlerThread ownerThread, ImageReader reader) {
        return cameraGeneration == token
                && cameraThread == ownerThread
                && imageReader == reader;
    }

    private void stopCameraCaptureForGeneration(long token) {
        // Camera2 callbacks run on the camera worker. Perform teardown from the
        // service thread so it can join the camera worker without self-joining.
        new Handler(Looper.getMainLooper()).post(() -> {
            synchronized (OverlayService.this) {
                if (cameraGeneration != token) return;
            }
            VtuberLog.w("Camera", "Camera session failed; scheduling orderly teardown");
            new Thread(() -> {
                stopCameraCapture();
                scheduleCameraRecovery("A sessão Camera2 foi encerrada por erro");
            }, "vt-camera-failure-stop").start();
        });
    }

    private Range<Integer> chooseFps(CameraCharacteristics c,
                                     android.hardware.camera2.params.StreamConfigurationMap map,
                                     Size size) {
        int requested = AppSettings.cameraFps(this);
        long minFrameDuration = map.getOutputMinFrameDuration(
                android.graphics.ImageFormat.YUV_420_888, size);
        int sizeLimit = minFrameDuration > 0L
                ? Math.max(1, (int) (1_000_000_000L / minFrameDuration)) : 60;
        int effectiveTarget = requested <= 0 ? sizeLimit : Math.min(requested, sizeLimit);
        Range<Integer>[] ranges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (ranges == null || ranges.length == 0) return new Range<>(Math.min(15, effectiveTarget), effectiveTarget);
        Range<Integer> best = ranges[0];
        if (requested <= 0) {
            for (Range<Integer> range : ranges) {
                if (range.getUpper() <= sizeLimit && range.getUpper() > best.getUpper()) best = range;
            }
            return best;
        }
        int bestScore = Integer.MAX_VALUE;
        for (Range<Integer> range : ranges) {
            int score;
            if (range.getUpper() == effectiveTarget && range.getLower() <= effectiveTarget) {
                // Prefer a variable AE range (for example 15-30) over fixed 30 FPS.
                // It lets the camera lengthen exposure and slow down in dim rooms.
                score = Math.abs(range.getLower() - Math.min(15, effectiveTarget)) * 2;
            } else if (range.getLower() <= effectiveTarget && range.getUpper() >= effectiveTarget) {
                score = 100 + (range.getUpper() - effectiveTarget)
                        + (effectiveTarget - range.getLower()) / 4;
            } else if (range.getUpper() <= effectiveTarget) {
                score = 100 + effectiveTarget - range.getUpper();
            } else {
                score = 200 + range.getLower() - effectiveTarget;
            }
            if (score < bestScore) { bestScore = score; best = range; }
        }
        return best;
    }

    private void updateStablePhysicalOrientation(int rawDegrees) {
        int normalized = CameraOrientationMath.normalizeDegrees(rawDegrees);
        int candidate = CameraOrientationMath.quantizePhysicalOrientation(normalized);
        if (candidate < 0) return;
        long now = SystemClock.elapsedRealtime();

        if (candidate == deviceOrientationDegrees) {
            pendingDeviceOrientationDegrees = -1;
            pendingDeviceOrientationSinceMs = 0L;
            return;
        }

        // Hysteresis: do not switch at the 45-degree boundary. Require the
        // sensor to be within 30 degrees of the new cardinal orientation.
        int distance = CameraOrientationMath.circularDistance(normalized, candidate);
        if (distance > 30) {
            if (pendingDeviceOrientationDegrees == candidate) {
                pendingDeviceOrientationDegrees = -1;
                pendingDeviceOrientationSinceMs = 0L;
            }
            return;
        }

        if (pendingDeviceOrientationDegrees != candidate) {
            pendingDeviceOrientationDegrees = candidate;
            pendingDeviceOrientationSinceMs = now;
            return;
        }

        // A short debounce prevents sensor noise near diagonal positions from
        // flipping the camera transform repeatedly while the phone is held still.
        if (now - pendingDeviceOrientationSinceMs < 220L) return;

        int previous = deviceOrientationDegrees;
        deviceOrientationDegrees = candidate;
        pendingDeviceOrientationDegrees = -1;
        pendingDeviceOrientationSinceMs = 0L;
        VtuberLog.i("CameraOrientation", "Stable physical orientation changed "
                + previous + " -> " + candidate + " degrees; label="
                + physicalOrientationLabel(candidate) + "; display="
                + getDisplayRotationDegrees() + " degrees");
        if (previous >= 0 && previous != candidate) {
            VtuberLog.i("CameraOrientation", "Physical orientation changed without restarting "
                    + "Camera2; subsequent frames will carry the updated rotation metadata");
        }
    }

    private String physicalOrientationLabel(int degrees) {
        switch (degrees) {
            case 0: return "retrato normal";
            case 90: return "lado esquerdo no topo (90 graus)";
            case 180: return "retrato invertido (180 graus)";
            case 270: return "lado direito no topo (270 graus)";
            default: return "desconhecida";
        }
    }

    private int getDisplayRotationDegrees() {
        try {
            switch (windowManager.getDefaultDisplay().getRotation()) {
                case Surface.ROTATION_90: return 90;
                case Surface.ROTATION_180: return 180;
                case Surface.ROTATION_270: return 270;
                default: return 0;
            }
        } catch (Throwable error) {
            VtuberLog.w("CameraOrientation", "Could not read display rotation: " + error);
            return -1;
        }
    }

    private void handleDisplayRotationChanged(String source) {
        int current = getDisplayRotationDegrees();
        if (current < 0) return;
        int previous = lastDisplayRotationDegrees;
        if (previous == current) return;
        lastDisplayRotationDegrees = current;
        VtuberLog.i("CameraOrientation", "Display rotation changed " + previous + " -> "
                + current + " degrees; source=" + source + "; physical="
                + deviceOrientationDegrees + " degrees");
        if (previous >= 0) {
            VtuberLog.i("CameraOrientation", "Display rotation changed without restarting "
                    + "Camera2; subsequent frames will carry the updated rotation metadata");
        }
    }

    private FaceLandmarker.FaceLandmarkerOptions buildFaceLandmarkerOptions(boolean useGpu) {
        BaseOptions baseOptions = BaseOptions.builder()
                .setModelAssetPath("face_landmarker.task")
                .setDelegate(useGpu ? Delegate.GPU : Delegate.CPU)
                .build();
        return FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.VIDEO)
                .setNumFaces(1)
                .setMinFaceDetectionConfidence(AppSettings.faceDetectionConfidence(this))
                .setMinFacePresenceConfidence(AppSettings.facePresenceConfidence(this))
                .setMinTrackingConfidence(AppSettings.faceTrackingConfidence(this))
                .setOutputFaceBlendshapes(true)
                .setOutputFacialTransformationMatrixes(true)
                .build();
    }

    /** Must be called and subsequently used only on the inference worker thread. */
    private FaceLandmarker createFaceLandmarkerWithFallback(
            FaceLandmarker.FaceLandmarkerOptions gpuOptions,
            FaceLandmarker.FaceLandmarkerOptions cpuOptions) {
        if (!faceLandmarkerGpuUnavailable) {
            try {
                FaceLandmarker detector = FaceLandmarker.createFromOptions(this, gpuOptions);
                faceLandmarkerGpuActive = true;
                return detector;
            } catch (Throwable gpuError) {
                faceLandmarkerGpuUnavailable = true;
                faceLandmarkerGpuActive = false;
                VtuberLog.w("FaceTrack", "GPU delegate unavailable; falling back to CPU: " + gpuError);
            }
        }
        faceLandmarkerGpuActive = false;
        return FaceLandmarker.createFromOptions(this, cpuOptions);
    }

    private int getCameraRotationDegrees(CameraCharacteristics characteristics) {
        Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);
        boolean front = facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT;

        // Android reports physical OrientationEventListener angles clockwise,
        // but Display#getRotation is counter-clockwise. Keep the two formulas
        // explicit so fallback mode cannot silently invert the front/back sign.
        int physicalRotation = deviceOrientationDegrees;
        int result;
        if (physicalRotation >= 0) {
            result = CameraOrientationMath.inputRotationFromPhysicalSensor(
                    cameraSensorOrientation, physicalRotation, front);
        } else {
            int displayRotation = getDisplayRotationDegrees();
            if (displayRotation < 0) displayRotation = 0;
            result = CameraOrientationMath.inputRotationFromDisplay(
                    cameraSensorOrientation, displayRotation, front);
        }
        if (result != lastCameraRotation) {
            VtuberLog.i("CameraOrientation", "Input rotation=" + result
                    + " sensor=" + cameraSensorOrientation
                    + " physical-clockwise=" + deviceOrientationDegrees
                    + " physical-label=" + physicalOrientationLabel(deviceOrientationDegrees)
                    + " display-clockwise=" + getDisplayRotationDegrees()
                    + " source=" + (deviceOrientationDegrees >= 0 ? "stable-physical-sensor" : "display-fallback")
                    + " facing=" + (front ? "front" : "back"));
            lastCameraRotation = result;
        }
        return result;
    }

    private void handleFaceResults(FaceLandmarkerResult result, long token, int frameRotation) {
        if (cameraGeneration != token) return;
        long now = System.currentTimeMillis();
        if (result == null || result.faceLandmarks().isEmpty()) {
            FaceTrackDiagnostics.publishNoFace(frameRotation, lastInferenceFrameWidth, lastInferenceFrameHeight);
            if (lastFaceTimestamp == 0L || now - lastFaceTimestamp > 850L) {
                if (!faceTrackingLost) {
                    faceTrackingLost = true;
                    faceLostAtMs = now;
                    neutralizeFaceAfterTrackingLoss();
                    VtuberLog.i("FaceTrack", "Face temporarily lost; retaining head calibration for fast reacquisition");
                    // If initial calibration never completed, discard its partial
                    // samples. A later reacquisition must not average across a gap.
                    if (!faceBaselineReady) {
                        poseCalibrationFrames = 0;
                        poseCalibrationYaw = poseCalibrationPitch = poseCalibrationRoll = 0.0;
                    }
                }
                String profile = AppSettings.string(this, AppSettings.RECENTER_PROFILE, "lost");
                if ("lost".equals(profile)
                        && AppSettings.bool(this, AppSettings.AUTO_RECENTER_LOST, false)
                        && faceBaselineReady && faceLostAtMs > 0L
                        && now - faceLostAtMs > 3000L) {
                    faceBaselineReady = false;
                    poseCalibrationFrames = 0;
                    poseCalibrationYaw = poseCalibrationPitch = poseCalibrationRoll = 0.0;
                    neutralBlendshapeBaseline.clear();
                    neutralCalibrationFrames = 0;
                    neutralCalibrationAttempts = 0;
                    expressionBaselineReady = false;
                    VtuberLog.i("FaceTrack", "Face absent for 3s; optional auto-recenter is starting a fresh calibration");
                }
            }
            return;
        }
        if (faceTrackingLost) {
            long lostDuration = faceLostAtMs > 0L ? now - faceLostAtMs : 0L;
            VtuberLog.i("FaceTrack", "Face reacquired after " + lostDuration
                    + "ms; restoring previous head reference");
            faceTrackingLost = false;
            faceLostAtMs = 0L;
        }

        Map<String, Float> blend = new HashMap<>();
        boolean hasBlendshapes = result.faceBlendshapes().isPresent()
                && !result.faceBlendshapes().get().isEmpty();
        if (hasBlendshapes) {
            for (Category category : result.faceBlendshapes().get().get(0)) {
                blend.put(category.categoryName(), category.score());
            }
            updateExpressionNeutralBaseline(blend);
        }

        float[] matrix = result.facialTransformationMatrixes().isPresent()
                && !result.facialTransformationMatrixes().get().isEmpty()
                ? result.facialTransformationMatrixes().get().get(0) : null;
        float yaw = 0.0f, pitch = 0.0f, roll = 0.0f;
        FacePoseMath.Angles pose = FacePoseMath.fromColumnMajor(matrix, frameRotation);
        if (pose != null) {
            yaw = pose.yawDegrees;
            pitch = pose.pitchDegrees;
            roll = pose.rollDegrees;
            lastValidPoseYaw = yaw;
            lastValidPosePitch = pitch;
            lastValidPoseRoll = roll;
            hasLastValidPose = true;
        } else if (hasLastValidPose) {
            // A transient null/degenerate matrix is not a real head movement.
            // Keep the last valid pose while continuing to accept current
            // blendshapes (mouth, eyelids and expressions) from this frame.
            yaw = lastValidPoseYaw;
            pitch = lastValidPosePitch;
            roll = lastValidPoseRoll;
            if (matrix != null) {
                VtuberLog.w("FaceTrack", "Rejected invalid facial matrix; retaining previous valid head pose");
            }
        } else if (matrix != null) {
            VtuberLog.w("FaceTrack", "Rejected invalid facial transformation matrix before first valid pose");
        }

        List<NormalizedLandmark> landmarks = result.faceLandmarks().get(0);
        String profile = AppSettings.string(this, AppSettings.RECENTER_PROFILE, "lost");
        long interval = "2".equals(profile) ? 2000L : "5".equals(profile) ? 5000L
                : "10".equals(profile) ? 10000L : Long.MAX_VALUE;
        if (!faceBaselineReady || (interval != Long.MAX_VALUE
                && now - lastRecenterTimestamp >= interval)) {
            if (!faceBaselineReady) {
                poseCalibrationYaw += yaw;
                poseCalibrationPitch += pitch;
                poseCalibrationRoll += roll;
                poseCalibrationFrames++;
                if (poseCalibrationFrames < POSE_NEUTRAL_FRAMES) {
                    lastFaceTimestamp = now;
                    lastFaceResultTimestamp = SystemClock.elapsedRealtime();
                    return;
                }
                faceBaseYaw = (float) (poseCalibrationYaw / poseCalibrationFrames);
                faceBasePitch = (float) (poseCalibrationPitch / poseCalibrationFrames);
                faceBaseRoll = (float) (poseCalibrationRoll / poseCalibrationFrames);
            } else {
                faceBaseYaw = yaw;
                faceBasePitch = pitch;
                faceBaseRoll = roll;
            }
            faceBaselineReady = true;
            lastRecenterTimestamp = now;
            VtuberLog.i("FaceTrack", "Head reference calibrated from "
                    + poseCalibrationFrames + " neutral frames; profile=" + profile);
        }
        lastFaceTimestamp = now;
        lastFaceResultTimestamp = SystemClock.elapsedRealtime();

        float headGain = AppSettings.headSensitivity(this);
        float pitchGain = AppSettings.pitchSensitivity(this);
        float gazeGain = AppSettings.gazeSensitivity(this);
        float blinkGain = AppSettings.blinkSensitivity(this);
        float mouthGain = AppSettings.mouthSensitivity(this);
        float expressionGain = AppSettings.expressionSensitivity(this);

        yaw = -clamp((yaw - faceBaseYaw) * headGain, -60.0f, 60.0f);
        pitch = clamp((pitch - faceBasePitch) * pitchGain, -60.0f, 60.0f);
        roll = AppSettings.bool(this, AppSettings.HEAD_ROLL_ENABLED, true)
                ? clamp((roll - faceBaseRoll) * headGain, -60.0f, 60.0f) : 0.0f;

        float neutralBlinkLeft = expressionBaselineReady
                ? neutralBlendshapeBaseline.getOrDefault("eyeBlinkLeft", 0.0f) : 0.0f;
        float neutralBlinkRight = expressionBaselineReady
                ? neutralBlendshapeBaseline.getOrDefault("eyeBlinkRight", 0.0f) : 0.0f;
        float blinkLeft = FaceExpressionMath.normalizeBlinkScore(
                score(blend, "eyeBlinkLeft"), neutralBlinkLeft);
        float blinkRight = FaceExpressionMath.normalizeBlinkScore(
                score(blend, "eyeBlinkRight"), neutralBlinkRight);
        float squintLeft = expressionScore(blend, "eyeSquintLeft");
        float squintRight = expressionScore(blend, "eyeSquintRight");
        float leftEyeVisibility = eyeVisibility(landmarks, 362, 385, 387, 263, 373, 380);
        float rightEyeVisibility = eyeVisibility(landmarks, 33, 160, 158, 133, 153, 144);
        // Use the model's blink scores directly. The former per-eye geometry
        // veto could damp one side more than the other and create a wide-open eye.
        float leftEyeOpen = clamp(1.0f - blinkLeft * blinkGain, 0.0f, 1.0f);
        float rightEyeOpen = clamp(1.0f - blinkRight * blinkGain, 0.0f, 1.0f);
        // Correct both eyes from the same original pair to avoid order bias.
        float[] correctedEyes = FaceOcclusionMath.correctBilateralEyeOpenness(
                leftEyeOpen, rightEyeOpen, leftEyeVisibility, rightEyeVisibility);
        leftEyeOpen = correctedEyes[0];
        rightEyeOpen = correctedEyes[1];
        // Preserve independent winks by default. When optional turned-head
        // linking is enabled, converge only partway toward the average instead
        // of forcing both eyelids to the most-open score.
        if (AppSettings.linkBlinkWhenTurned(this)) {
            float linkStart = AppSettings.blinkLinkAngle(this);
            float linkAmount = clamp((Math.abs(yaw) - linkStart) / 18.0f, 0.0f, 1.0f);
            float[] linkedEyes = FaceOcclusionMath.linkTowardAverage(
                    leftEyeOpen, rightEyeOpen, linkAmount);
            leftEyeOpen = linkedEyes[0];
            rightEyeOpen = linkedEyes[1];
        }
        // A zero value leaves the model's natural eye openness untouched.
        int maxEyeOpenPercent = AppSettings.maxEyeOpen(this);
        if (maxEyeOpenPercent > 0) {
            float maxEyeOpen = maxEyeOpenPercent / 100.0f;
            leftEyeOpen = Math.min(leftEyeOpen, maxEyeOpen);
            rightEyeOpen = Math.min(rightEyeOpen, maxEyeOpen);
        }

        float lookLeft = score(blend, "eyeLookOutLeft") - score(blend, "eyeLookInLeft");
        float lookRight = score(blend, "eyeLookInRight") - score(blend, "eyeLookOutRight");
        float gazeX = -clamp(FaceOcclusionMath.visibilityWeightedAverage(
                lookLeft, lookRight, leftEyeVisibility, rightEyeVisibility) * gazeGain, -1.0f, 1.0f);
        float gazeUpLeft = score(blend, "eyeLookUpLeft");
        float gazeUpRight = score(blend, "eyeLookUpRight");
        float gazeDownLeft = score(blend, "eyeLookDownLeft");
        float gazeDownRight = score(blend, "eyeLookDownRight");
        float gazeUp = FaceOcclusionMath.visibilityWeightedAverage(
                gazeUpLeft, gazeUpRight, leftEyeVisibility, rightEyeVisibility);
        float gazeDown = FaceOcclusionMath.visibilityWeightedAverage(
                gazeDownLeft, gazeDownRight, leftEyeVisibility, rightEyeVisibility);
        float gazeY = clamp((gazeUp - gazeDown) * gazeGain, -1.0f, 1.0f);

        float jaw = expressionScore(blend, "jawOpen");
        float funnel = expressionScore(blend, "mouthFunnel");
        // Face Landmarker maps its landmark results back to the unrotated
        // input-frame coordinate system. Use the actual Bitmap dimensions here;
        // do not swap them when ImageProcessingOptions rotates the model input.
        float mouthLandmarkOpen = landmarks.size() > 291
                ? FaceExpressionMath.mouthOpenFromLandmarks(
                        landmarks.get(13).x(), landmarks.get(13).y(),
                        landmarks.get(14).x(), landmarks.get(14).y(),
                        landmarks.get(61).x(), landmarks.get(61).y(),
                        landmarks.get(291).x(), landmarks.get(291).y(),
                        lastInferenceFrameWidth, lastInferenceFrameHeight)
                : 0.0f;
        float blendshapeMouthOpen = Math.max(jaw, funnel * 0.60f);
        float mouthOpen = clamp(Math.max(blendshapeMouthOpen, mouthLandmarkOpen)
                * mouthGain, 0.0f, 1.0f);
        float smileLeft = expressionScore(blend, "mouthSmileLeft");
        float smileRight = expressionScore(blend, "mouthSmileRight");
        // A max/mean blend keeps a slightly occluded cheek from suppressing a smile.
        float smile = Math.max(smileLeft, smileRight) * 0.75f
                + (smileLeft + smileRight) * 0.125f;
        float frown = (expressionScore(blend, "mouthFrownLeft")
                + expressionScore(blend, "mouthFrownRight")) * 0.5f;
        float mouthPress = (expressionScore(blend, "mouthPressLeft")
                + expressionScore(blend, "mouthPressRight")) * 0.5f;
        float mouthPucker = expressionScore(blend, "mouthPucker");
        float noseSneer = (expressionScore(blend, "noseSneerLeft")
                + expressionScore(blend, "noseSneerRight")) * 0.5f;
        float mouthForm = clamp((smile - frown * 1.10f - mouthPress * 0.70f
                - mouthPucker * 0.25f - noseSneer * 0.30f) * expressionGain,
                -1.0f, 1.0f);

        float innerUp = expressionScore(blend, "browInnerUp");
        float browLeftRaw = clamp(innerUp * 0.45f
                + expressionScore(blend, "browOuterUpLeft") * 0.25f
                - expressionScore(blend, "browDownLeft") * 0.95f, -1.0f, 1.0f);
        float browRightRaw = clamp(innerUp * 0.45f
                + expressionScore(blend, "browOuterUpRight") * 0.25f
                - expressionScore(blend, "browDownRight") * 0.95f, -1.0f, 1.0f);
        // A fringe can hide only one eyebrow. Keep independent brow motion, but
        // borrow a small amount from the opposite side when the two estimates
        // disagree sharply, reducing one-frame hallucinations without flattening
        // intentional asymmetric expressions.
        float[] stableBrows = FaceExpressionMath.stabilizeBilateral(browLeftRaw, browRightRaw);
        float browLeft = clamp(stableBrows[0] * expressionGain, -1.0f, 1.0f);
        float browRight = clamp(stableBrows[1] * expressionGain, -1.0f, 1.0f);

        float cheekPuff = clamp(Math.max(expressionScore(blend, "cheekPuff"),
                (expressionScore(blend, "cheekSquintLeft")
                        + expressionScore(blend, "cheekSquintRight")) * 0.5f)
                * expressionGain, 0.0f, 1.0f);

        FaceTrackDiagnostics.publishFace(landmarks, AppSettings.maxTrackingLandmarks(this), blend,
                frameRotation, lastInferenceFrameWidth, lastInferenceFrameHeight,
                yaw, pitch, roll, leftEyeOpen, rightEyeOpen);

        updateNativeFaceTracking(true, yaw, pitch, roll,
                leftEyeOpen, rightEyeOpen, gazeX, gazeY, mouthOpen,
                mouthForm, browLeft, browRight, squintLeft, squintRight,
                cheekPuff, AppSettings.smoothing(this));

        if (now - lastFaceDiagnosticsTimestamp >= 5000L) {
            lastFaceDiagnosticsTimestamp = now;
            VtuberLog.i("FaceTrack", String.format(java.util.Locale.US,
                    "pose=(%.1f,%.1f,%.1f) matrix3x3=[%.3f,%.3f,%.3f;%.3f,%.3f,%.3f;%.3f,%.3f,%.3f] inputRotation=%d physical=%d display=%d delegate=%s gaze=(%.2f,%.2f) eyeVisibility=(%.2f,%.2f) blink=(%.2f,%.2f) jaw=%.2f mouthGeom=%.2f blendshapes=%s smile=%.2f frown=%.2f press=%.2f sneer=%.2f brow=(%.2f,%.2f) squint=(%.2f,%.2f) baseline=%s",
                    yaw, pitch, roll,
                    matrix != null && matrix.length >= 16 ? matrix[0] : 0.0f,
                    matrix != null && matrix.length >= 16 ? matrix[4] : 0.0f,
                    matrix != null && matrix.length >= 16 ? matrix[8] : 0.0f,
                    matrix != null && matrix.length >= 16 ? matrix[1] : 0.0f,
                    matrix != null && matrix.length >= 16 ? matrix[5] : 0.0f,
                    matrix != null && matrix.length >= 16 ? matrix[9] : 0.0f,
                    matrix != null && matrix.length >= 16 ? matrix[2] : 0.0f,
                    matrix != null && matrix.length >= 16 ? matrix[6] : 0.0f,
                    matrix != null && matrix.length >= 16 ? matrix[10] : 0.0f,
                    lastInferenceRotation, deviceOrientationDegrees, getDisplayRotationDegrees(),
                    faceLandmarkerGpuActive ? "GPU" : "CPU", gazeX, gazeY, leftEyeVisibility, rightEyeVisibility,
                    blinkLeft, blinkRight,
                    jaw, mouthLandmarkOpen, hasBlendshapes ? "yes" : "no",
                    smile, frown, mouthPress, noseSneer, browLeft, browRight,
                    squintLeft, squintRight, expressionBaselineReady ? "ready" : "calibrating"));
        }
    }

    private float eyeVisibility(List<NormalizedLandmark> points, int... indices) {
        if (points == null) return -1.0f;
        float total = 0.0f;
        int count = 0;
        for (int index : indices) {
            if (index < 0 || index >= points.size()) continue;
            java.util.Optional<Float> visibility = points.get(index).visibility();
            if (visibility == null || !visibility.isPresent()) continue;
            float value = visibility.get();
            if (!Float.isFinite(value)) continue;
            total += clamp(value, 0.0f, 1.0f);
            count++;
        }
        // Some MediaPipe model bundles do not emit visibility. Unknown must not
        // be interpreted as occluded; the normal two-eye tracking path remains.
        return count == 0 ? -1.0f : total / count;
    }

    private void updateExpressionNeutralBaseline(Map<String, Float> blend) {
        if (expressionBaselineReady) return;
        neutralCalibrationAttempts++;
        boolean relaxedFrame = FaceExpressionMath.isNeutralCalibrationFrame(blend);
        // Prefer a genuinely relaxed face, but do not leave all expressions
        // disabled forever if the user starts the app while talking/smiling.
        // After five seconds, use a bounded fallback calibration window.
        if (!relaxedFrame && neutralCalibrationAttempts < 150) return;
        if (!relaxedFrame && neutralCalibrationAttempts == 150) {
            VtuberLog.w("FaceTrack", "No neutral expression found after 5s; using fallback baseline window");
        }
        neutralCalibrationFrames++;
        for (Map.Entry<String, Float> entry : blend.entrySet()) {
            float previous = neutralBlendshapeBaseline.containsKey(entry.getKey())
                    ? neutralBlendshapeBaseline.get(entry.getKey()) : 0.0f;
            float next = previous + (entry.getValue() - previous) / neutralCalibrationFrames;
            neutralBlendshapeBaseline.put(entry.getKey(), next);
        }
        if (neutralCalibrationFrames >= EXPRESSION_NEUTRAL_FRAMES) {
            expressionBaselineReady = true;
            VtuberLog.i("FaceTrack", "Neutral expression calibration completed ("
                    + neutralCalibrationFrames + " frames)");
        }
    }

    private float expressionScore(Map<String, Float> blend, String name) {
        float value = score(blend, name);
        if (!expressionBaselineReady) return 0.0f;
        float neutral = neutralBlendshapeBaseline.containsKey(name)
                ? neutralBlendshapeBaseline.get(name) : 0.0f;
        float headroom = Math.max(0.18f, 1.0f - neutral);
        return clamp((value - neutral) / headroom, 0.0f, 1.0f);
    }

    private float score(Map<String, Float> blend, String name) {
        Float value = blend.get(name);
        return value == null || !Float.isFinite(value) ? 0.0f : clamp(value, 0.0f, 1.0f);
    }

    private static final class CameraFrameBuffer {
        int width;
        int height;
        int[] pixels;

        void ensureSize(int nextWidth, int nextHeight) {
            if (pixels != null && width == nextWidth && height == nextHeight) return;
            width = nextWidth;
            height = nextHeight;
            pixels = new int[Math.multiplyExact(nextWidth, nextHeight)];
        }
    }

    private Bitmap yuv420ToBitmap(Image image, int maxWidth, int maxHeight, CameraFrameBuffer reusable) {
        int sourceWidth = image.getWidth();
        int sourceHeight = image.getHeight();
        Image.Plane[] planes = image.getPlanes();
        if (planes == null || planes.length < 3) return null;

        float scale = Math.min(1.0f, Math.min(
                (float) maxWidth / sourceWidth, (float) maxHeight / sourceHeight));
        int width = Math.max(1, Math.round(sourceWidth * scale));
        int height = Math.max(1, Math.round(sourceHeight * scale));
        ByteBuffer yBuffer = planes[0].getBuffer();
        ByteBuffer uBuffer = planes[1].getBuffer();
        ByteBuffer vBuffer = planes[2].getBuffer();
        int yBase = yBuffer.position(), uBase = uBuffer.position(), vBase = vBuffer.position();
        int yLimit = yBuffer.limit(), uLimit = uBuffer.limit(), vLimit = vBuffer.limit();
        int yStride = planes[0].getRowStride();
        int yPixelStride = planes[0].getPixelStride();
        int uvStride = planes[1].getRowStride();
        int uvPixelStride = planes[1].getPixelStride();
        int vStride = planes[2].getRowStride();
        int vPixelStride = planes[2].getPixelStride();

        // Convert the camera's direct YUV planes straight into a Bitmap pixel
        // buffer in native code. This removes the Java per-pixel loop, the
        // reusable int[] staging buffer and the subsequent Bitmap copy.
        // Keep the proven Java implementation below as a compatibility fallback.
        if (nativeLoaded && !nativeYuvConverterUnavailable
                && yBuffer.isDirect() && uBuffer.isDirect() && vBuffer.isDirect()) {
            Bitmap output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            boolean converted = false;
            try {
                converted = nativeConvertYuv420ToBitmap(
                        yBuffer, uBuffer, vBuffer,
                        sourceWidth, sourceHeight, width, height,
                        yStride, yPixelStride, uvStride, uvPixelStride, vStride, vPixelStride,
                        yBase, uBase, vBase, yLimit, uLimit, vLimit, output);
            } catch (Throwable error) {
                nativeYuvConverterUnavailable = true;
                VtuberLog.w("Camera", "Native YUV conversion unavailable; using Java fallback: "
                        + error.getClass().getSimpleName());
            }
            if (converted) return output;
            recycleCameraFrame(output);
            if (!nativeYuvConverterUnavailable) {
                nativeYuvConverterUnavailable = true;
                VtuberLog.w("Camera", "Native YUV conversion rejected this camera buffer; using Java fallback for this session");
            }
        }

        reusable.ensureSize(width, height);
        int[] pixels = reusable.pixels;

        // Sample the YUV planes directly at inference resolution. This avoids
        // allocating a full 4K ARGB bitmap just to downscale it immediately.
        for (int row = 0; row < height; row++) {
            int sourceY = Math.min(sourceHeight - 1, row * sourceHeight / height);
            int yRow = yBase + sourceY * yStride;
            int uvRow = uBase + (sourceY >> 1) * uvStride;
            int vvRow = vBase + (sourceY >> 1) * vStride;
            for (int col = 0; col < width; col++) {
                int sourceX = Math.min(sourceWidth - 1, col * sourceWidth / width);
                int yi = yRow + sourceX * yPixelStride;
                int ui = uvRow + (sourceX >> 1) * uvPixelStride;
                int vi = vvRow + (sourceX >> 1) * vPixelStride;
                if (yi >= yLimit || ui >= uLimit || vi >= vLimit) return null;
                int y = yBuffer.get(yi) & 0xff;
                int u = (uBuffer.get(ui) & 0xff) - 128;
                int v = (vBuffer.get(vi) & 0xff) - 128;
                int luminance = Math.max(0, y - 16);
                int red = clamp255((298 * luminance + 409 * v + 128) >> 8);
                int green = clamp255((298 * luminance - 100 * u - 208 * v + 128) >> 8);
                int blue = clamp255((298 * luminance + 516 * u + 128) >> 8);
                pixels[row * width + col] = 0xff000000 | (red << 16) | (green << 8) | blue;
            }
        }
        // BitmapImageBuilder transfers the Bitmap's lifetime to MPImage. Its
        // close() recycles that Bitmap, so every submitted frame must own an
        // independent Bitmap. Only the int[] staging buffer is reusable.
        return Bitmap.createBitmap(pixels, 0, width, width, height, Bitmap.Config.ARGB_8888);
    }

    private static void recycleCameraFrame(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            try { bitmap.recycle(); } catch (RuntimeException ignored) { }
        }
    }

    private int clamp255(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private void stopCameraCapture() {
        // Serialize all teardown callers. Without this lock, a second stop could
        // observe faceThread=null while the first caller is still executing inference,
        // then close FaceLandmarker concurrently with detectForVideo().
        synchronized (cameraStopLock) {
            final CameraStop stop;
            synchronized (this) {
                stop = stopCameraCaptureLocked();
            }
            finishCameraStop(stop);
        }
    }

    // This method only invalidates and detaches resources while holding the
    // service monitor. It never joins a worker while holding the monitor.
    private CameraStop stopCameraCaptureLocked() {
        ++cameraGeneration;
        cameraHealthHandler.removeCallbacks(cameraHealthCheck);
        publishCameraStatus("STOPPED", "Captura da câmera desligada.");
        VtuberLog.i("Camera", "Stopping camera; next generation=" + cameraGeneration);

        CameraCaptureSession session = cameraSession;
        boolean sessionClosePending = session != null || cameraSessionCreatePending;
        CountDownLatch oldSessionClosedLatch = sessionClosePending
                ? cameraSessionClosedLatch : null;
        cameraSession = null;
        cameraSessionClosedLatch = null;
        cameraSessionCreatePending = false;
        if (session != null) {
            try { session.stopRepeating(); } catch (Throwable error) {
                VtuberLog.w("Camera", "stopRepeating: " + error);
            }
            try { session.close(); } catch (Throwable error) {
                VtuberLog.w("Camera", "session.close: " + error);
                if (oldSessionClosedLatch != null) oldSessionClosedLatch.countDown();
            }
        }

        CameraDevice device = cameraDevice;
        cameraDevice = null;
        if (device != null) {
            try { device.close(); } catch (Throwable error) {
                VtuberLog.w("Camera", "device.close: " + error);
            }
        }

        // Keep the orientation listener active during a requested restart. Disabling it
        // here creates a blind interval in which a second device rotation can be lost.
        // It is disabled only when FaceTrack is explicitly turned off or the service dies.
        // Preserve the last stable physical orientation across camera restarts.
        // Resetting it here caused a temporary fallback to display rotation and
        // could feed MediaPipe a differently oriented frame during every restart.
        pendingDeviceOrientationDegrees = -1;
        pendingDeviceOrientationSinceMs = 0L;
        ImageReader reader = imageReader;
        imageReader = null;
        if (reader != null) {
            // Detach new callbacks now, but do not close the reader yet: a callback
            // may currently be copying YUV ByteBuffers on the camera worker. Closing
            // ImageReader invalidates those buffers. finishCameraStop closes it only
            // after the camera worker has completely exited.
            try { reader.setOnImageAvailableListener(null, null); } catch (Throwable error) {
                VtuberLog.w("Camera", "Could not detach ImageReader listener: " + error);
            }
        }

        HandlerThread oldCameraThread = cameraThread;
        cameraThread = null;
        cameraHandler = null;
        // Keep the camera callback looper alive until CameraCaptureSession.onClosed
        // has been delivered; otherwise Camera2 posts onClosed to a dead Handler.

        HandlerThread oldFaceThread = faceThread;
        Handler oldFaceHandler = faceHandler;
        faceThread = null;
        faceHandler = null;

        freezePoseAndCloseEyes();
        // Pose/expression state is reset by the next inference worker after
        // this worker has been joined; do not race an in-flight result here.
        return new CameraStop(oldCameraThread, oldFaceThread, oldFaceHandler, reader,
                oldSessionClosedLatch);
    }

    private void finishCameraStop(CameraStop stop) {
        if (stop == null) return;

        // Wait briefly for Camera2's asynchronous close callback while its handler
        // is still alive. Closing a session and immediately quitting its HandlerThread
        // caused "sending message to a Handler on a dead thread" in the supplied logs.
        if (stop.cameraSessionClosedLatch != null) {
            try {
                if (!stop.cameraSessionClosedLatch.await(1500L, TimeUnit.MILLISECONDS)) {
                    VtuberLog.w("Camera", "Timed out waiting for CameraCaptureSession.onClosed; continuing safe teardown");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                VtuberLog.w("Camera", "Interrupted while awaiting CameraCaptureSession.onClosed");
            }
        }
        if (stop.cameraThread != null) {
            try { stop.cameraThread.quitSafely(); } catch (Throwable ignored) { }
        }

        // Stop frame production first. The camera worker only copies and queues
        // frames; once it exits, no new task can be submitted to FaceLandmarker.
        joinWorker(stop.cameraThread, "camera");
        if (stop.imageReader != null) {
            try {
                stop.imageReader.close();
                VtuberLog.i("Camera", "ImageReader closed after camera-worker join");
            } catch (Throwable error) {
                VtuberLog.w("Camera", "ImageReader close after worker shutdown failed: " + error);
            }
        }

        if (stop.faceHandler != null && stop.faceThread != null) {
            // This close is queued behind any in-flight detectForVideo call.
            // quitSafely drains due work, so the task is never closed concurrently
            // with inference and the next camera session cannot reuse a half-closed task.
            boolean closeQueued = stop.faceHandler.post(() -> {
                FaceLandmarker detector = faceLandmarker;
                faceLandmarker = null;
                if (detector != null) {
                    try { detector.close(); }
                    catch (Throwable error) {
                        VtuberLog.w("FaceTrack", "FaceLandmarker close failed: " + error);
                    }
                }
                neutralBlendshapeBaseline.clear();
                neutralCalibrationFrames = 0;
                neutralCalibrationAttempts = 0;
                expressionBaselineReady = false;
            });
            if (!closeQueued) {
                VtuberLog.w("FaceTrack", "Close task rejected; worker will be joined before fallback close");
            }
            try { stop.faceThread.quitSafely(); } catch (Throwable ignored) { }
            joinWorker(stop.faceThread, "face-inference");
            if (!closeQueued) {
                FaceLandmarker detector = faceLandmarker;
                faceLandmarker = null;
                if (detector != null) {
                    try { detector.close(); }
                    catch (Throwable error) { VtuberLog.w("FaceTrack", "FaceLandmarker fallback close failed: " + error); }
                }
            }
        } else if (faceLandmarker != null) {
            // Defensive fallback: there is no worker left that can be using the task.
            FaceLandmarker detector = faceLandmarker;
            faceLandmarker = null;
            try { detector.close(); }
            catch (Throwable error) { VtuberLog.w("FaceTrack", "FaceLandmarker fallback close failed: " + error); }
        }
        neutralBlendshapeBaseline.clear();
        neutralCalibrationFrames = 0;
        neutralCalibrationAttempts = 0;
        expressionBaselineReady = false;
        poseCalibrationFrames = 0;
        poseCalibrationYaw = poseCalibrationPitch = poseCalibrationRoll = 0.0;
        VtuberLog.i("Camera", "Camera and face-inference workers have fully stopped");
    }

    private void joinWorker(HandlerThread thread, String label) {
        if (thread == null) return;
        if (Thread.currentThread() == thread) {
            VtuberLog.e("Camera", "Refusing to join " + label + " worker from itself", null);
            return;
        }
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException error) {
                interrupted = true;
                VtuberLog.w("Camera", "Interrupted while waiting for " + label + " worker; continuing orderly shutdown");
            }
        }
        VtuberLog.i("Camera", label + " worker stopped cleanly");
        if (interrupted) Thread.currentThread().interrupt();
    }

    private void stopMedia() {
        if (faceOrientationListener != null) faceOrientationListener.disable();
        pendingDeviceOrientationDegrees = -1;
        pendingDeviceOrientationSinceMs = 0L;
        stopMicrophone();
        stopCameraCapture();
    }

    private void neutralizeFaceAfterTrackingLoss() {
        synchronized (faceTrackingLock) {
            // Keep the last head pose, but release stale eyelid/expression values quickly.
            // Tracking stays active so the engine's filter moves to this safe neutral pose.
            lastFaceTrackingEnabled = true;
            lastLeftEyeOpen = 0.78f;
            lastRightEyeOpen = 0.78f;
            lastFaceGazeX = 0.0f;
            lastFaceGazeY = 0.0f;
            lastMouthOpen = 0.0f;
            lastMouthForm = 0.0f;
            lastBrowLeft = 0.0f;
            lastBrowRight = 0.0f;
            lastEyeSquintLeft = 0.0f;
            lastEyeSquintRight = 0.0f;
            lastCheekPuff = 0.0f;
            lastFaceSmoothing = 0.0f;
            publishFaceTrackingLocked();
        }
    }

    private void freezePoseAndCloseEyes() {
        synchronized (faceTrackingLock) {
            // Keep the last head direction so the avatar does not snap back to
            // its default pose when the camera is disabled or briefly loses the face.
            lastFaceTrackingEnabled = false;
            // Keep a neutral half-open gaze on tracking loss instead of forcing
            // both eyelids shut. Preserve a more-open last pose when available.
            lastLeftEyeOpen = Math.max(0.5f, lastLeftEyeOpen);
            lastRightEyeOpen = Math.max(0.5f, lastRightEyeOpen);
            lastMouthOpen = 0.0f;
            lastMouthForm = 0.0f;
            lastBrowLeft = 0.0f;
            lastBrowRight = 0.0f;
            lastEyeSquintLeft = 0.0f;
            lastEyeSquintRight = 0.0f;
            lastCheekPuff = 0.0f;
            publishFaceTrackingLocked();
        }
    }

    private void updateNativeFaceTracking(boolean enabled, float yaw, float pitch, float roll,
                                          float leftEyeOpen, float rightEyeOpen,
                                          float gazeX, float gazeY, float mouthOpen,
                                          float mouthForm, float browLeft, float browRight,
                                          float eyeSquintLeft, float eyeSquintRight,
                                          float cheekPuff, float smoothing) {
        synchronized (faceTrackingLock) {
            lastFaceTrackingEnabled = enabled;
            lastYaw = yaw;
            lastPitch = pitch;
            lastRoll = roll;
            lastLeftEyeOpen = leftEyeOpen;
            lastRightEyeOpen = rightEyeOpen;
            lastFaceGazeX = gazeX;
            lastFaceGazeY = gazeY;
            lastMouthOpen = mouthOpen;
            lastMouthForm = mouthForm;
            lastBrowLeft = browLeft;
            lastBrowRight = browRight;
            lastEyeSquintLeft = eyeSquintLeft;
            lastEyeSquintRight = eyeSquintRight;
            lastCheekPuff = cheekPuff;
            lastFaceSmoothing = smoothing;
            publishFaceTrackingLocked();
        }
    }

    /** Must be called while holding faceTrackingLock. */
    private void publishFaceTrackingLocked() {
        if (!nativeLoaded) return;
        boolean enabled = lastFaceTrackingEnabled;
        float gazeX = touchGazeEnabled ? touchGazeX : lastFaceGazeX;
        float gazeY = touchGazeEnabled ? touchGazeY : lastFaceGazeY;
        // When microphone lip-sync is active, facial jaw estimates must not
        // compete with the audio channel. Audio remains the sole mouth driver.
        float faceMouthOpen = micRunning ? 0.0f : lastMouthOpen;
        nativeSetFaceTracking(enabled, lastYaw, lastPitch, lastRoll,
                lastLeftEyeOpen, lastRightEyeOpen, gazeX, gazeY, faceMouthOpen,
                lastMouthForm, lastBrowLeft, lastBrowRight,
                lastEyeSquintLeft, lastEyeSquintRight, lastCheekPuff, lastFaceSmoothing);
    }

    private static boolean isSafePartId(String partId) {
        if (partId == null || partId.isEmpty() || partId.length() > 128) return false;
        for (int i = 0; i < partId.length(); i++) {
            char c = partId.charAt(i);
            if (Character.isISOControl(c)) return false;
        }
        return true;
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        Intent stop = new Intent(this, OverlayService.class);
        stop.setAction(ACTION_EXIT);
        PendingIntent stopPending = PendingIntent.getService(this, 17, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return builder.setContentTitle("VtuberDroid Opt")
                .setContentText(AppSettings.text(this, "Live2D overlay ativo"))
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentIntent(pending)
                .addAction(android.R.drawable.ic_media_pause,
                        AppSettings.text(this, "Parar"), stopPending)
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
        if (orientationCallbacks != null) {
            try { unregisterComponentCallbacks(orientationCallbacks); } catch (RuntimeException ignored) { }
            orientationCallbacks = null;
        }
        if (displayManager != null && displayRotationListener != null) {
            try { displayManager.unregisterDisplayListener(displayRotationListener); }
            catch (RuntimeException error) {
                VtuberLog.w("CameraOrientation", "Could not unregister display listener: " + error);
            }
            displayRotationListener = null;
            displayManager = null;
        }
        if (diagnosticsHandler != null) diagnosticsHandler.removeCallbacks(runtimeDiagnostics);
        if (diagnosticsThread != null) {
            diagnosticsThread.quitSafely();
            diagnosticsThread = null;
            diagnosticsHandler = null;
        }
        if (faceOrientationListener != null) {
            faceOrientationListener.disable();
            faceOrientationListener = null;
        }
        if (touchGazeReceiver != null) {
            try { unregisterReceiver(touchGazeReceiver); } catch (RuntimeException ignored) { }
            touchGazeReceiver = null;
        }
        touchCaptureRequested = false;
        stopTouchCapture();
        stopMedia();
        removeOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
