package com.brokenbeterraba.vtuberdroidopt;

import android.os.RemoteException;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs in Shizuku's ADB (shell UID) process. It reads kernel touch events
 * only; it never injects input and never stores touch coordinates.
 */
public final class TouchInputUserService extends ITouchDebugService.Stub {
    private static final String TAG = "VtuberTouchADB";
    private static final Pattern DEVICE_HEADER =
            Pattern.compile("add device \\d+:\\s*(/dev/input/event\\d+)");
    private static final Pattern AXIS =
            Pattern.compile("(ABS_MT_POSITION_X|ABS_MT_POSITION_Y|ABS_X|ABS_Y)\\s*:\\s*value\\s+-?\\d+,\\s*min\\s+(-?\\d+),\\s*max\\s+(-?\\d+)");
    private static final Pattern EVENT =
            Pattern.compile("EV_(?:ABS|KEY)\\s+([A-Z0-9_]+)\\s+([0-9a-fA-F]+)");

    private final Object lock = new Object();
    private volatile boolean running;
    private volatile Process captureProcess;
    private volatile Thread captureThread;
    private volatile ITouchDebugCallback callback;
    private volatile int displayRotation;

    private static final class TouchDevice {
        final String path;
        int minX, maxX, minY, maxY;
        boolean hasX, hasY;
        boolean multiTouchX, multiTouchY;
        TouchDevice(String path) { this.path = path; }
        boolean usable() { return hasX && hasY && maxX > minX && maxY > minY; }
        boolean multiTouch() { return multiTouchX && multiTouchY; }
    }

    @Override
    public void startCapture(ITouchDebugCallback cb, int rotation) {
        stopCaptureInternal();
        callback = cb;
        displayRotation = rotation;
        running = true;
        Thread worker = new Thread(this::captureLoop, "VtuberTouchGetevent");
        captureThread = worker;
        worker.start();
    }

    @Override
    public void stopCapture() {
        stopCaptureInternal();
        report("STOPPED", "Leitura dos toques interrompida.");
    }

    private void captureLoop() {
        try {
            report("SCANNING", "Procurando o digitalizador da tela via getevent -lp…");
            TouchDevice device = findTouchDevice();
            if (device == null) {
                report("ERROR", "Nenhum dispositivo de toque com eixos X/Y foi encontrado ou o ADB não pode ler /dev/input.");
                return;
            }
            report("DEVICE", "Digitalizador: " + device.path + " • X " + device.minX + "–" + device.maxX
                    + " • Y " + device.minY + "–" + device.maxY + ". Iniciando fluxo ao vivo…");

            Process process = new ProcessBuilder("getevent", "-lt", device.path)
                    .redirectErrorStream(true).start();
            synchronized (lock) {
                if (!running) {
                    process.destroy();
                    return;
                }
                captureProcess = process;
            }

            long rawX = 0L, rawY = 0L;
            boolean hasX = false, hasY = false;
            boolean fingerDown = false;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while (running && (line = reader.readLine()) != null) {
                    Matcher event = EVENT.matcher(line);
                    if (event.find()) {
                        String code = event.group(1);
                        String hex = event.group(2);
                        long value = parseHex(hex);
                        if ("ABS_MT_POSITION_X".equals(code) || "ABS_X".equals(code)) {
                            rawX = value; hasX = true;
                        } else if ("ABS_MT_POSITION_Y".equals(code) || "ABS_Y".equals(code)) {
                            rawY = value; hasY = true;
                        } else if ("ABS_MT_TRACKING_ID".equals(code)) {
                            fingerDown = !"ffffffff".equalsIgnoreCase(hex);
                        } else if ("BTN_TOUCH".equals(code)) {
                            fingerDown = value != 0L;
                        }
                    }

                    if (line.contains("SYN_REPORT") && hasX && hasY) {
                        float nx = normalize(rawX, device.minX, device.maxX);
                        float ny = normalize(rawY, device.minY, device.maxY);
                        float[] rotated = rotate(nx, ny, displayRotation);
                        float gazeX = clamp(rotated[0] * 2.0f - 1.0f);
                        float gazeY = clamp(1.0f - rotated[1] * 2.0f);
                        emitTouch(gazeX, gazeY, fingerDown);
                    }
                }
            }
            if (running) report("STOPPED", "O fluxo getevent foi encerrado pelo sistema.");
        } catch (SecurityException error) {
            report("ERROR", "Permissão negada ao ler eventos de entrada. Confirme que Shizuku foi iniciado como ADB (UID 2000).");
        } catch (Throwable error) {
            report("ERROR", "Falha na captura ADB: " + error.getClass().getSimpleName()
                    + (error.getMessage() == null ? "" : " — " + error.getMessage()));
            Log.e(TAG, "Touch input capture failed", error);
        } finally {
            synchronized (lock) {
                Process process = captureProcess;
                captureProcess = null;
                if (process != null) process.destroy();
                if (captureThread == Thread.currentThread()) captureThread = null;
                running = false;
            }
        }
    }

    private TouchDevice findTouchDevice() throws IOException, InterruptedException {
        Process inspect = new ProcessBuilder("getevent", "-lp").redirectErrorStream(true).start();
        Map<String, TouchDevice> devices = new LinkedHashMap<>();
        TouchDevice current = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inspect.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher header = DEVICE_HEADER.matcher(line.trim());
                if (header.find()) {
                    current = devices.get(header.group(1));
                    if (current == null) {
                        current = new TouchDevice(header.group(1));
                        devices.put(header.group(1), current);
                    }
                    continue;
                }
                if (current == null) continue;
                Matcher axis = AXIS.matcher(line);
                if (!axis.find()) continue;
                String name = axis.group(1);
                int min = Integer.parseInt(axis.group(2));
                int max = Integer.parseInt(axis.group(3));
                if ("ABS_MT_POSITION_X".equals(name)) {
                    current.minX = min; current.maxX = max;
                    current.hasX = true; current.multiTouchX = true;
                } else if ("ABS_MT_POSITION_Y".equals(name)) {
                    current.minY = min; current.maxY = max;
                    current.hasY = true; current.multiTouchY = true;
                } else if ("ABS_X".equals(name) && !current.multiTouchX) {
                    current.minX = min; current.maxX = max; current.hasX = true;
                } else if ("ABS_Y".equals(name) && !current.multiTouchY) {
                    current.minY = min; current.maxY = max; current.hasY = true;
                }
            }
        } finally {
            if (inspect.isAlive()) inspect.destroy();
        }
        inspect.waitFor();
        for (TouchDevice device : devices.values()) {
            if (device.multiTouch() && device.usable()) return device;
        }
        for (TouchDevice device : devices.values()) {
            if (device.usable()) return device;
        }
        return null;
    }

    private void stopCaptureInternal() {
        running = false;
        synchronized (lock) {
            Process process = captureProcess;
            captureProcess = null;
            if (process != null) process.destroy();
            Thread worker = captureThread;
            captureThread = null;
            if (worker != null && worker != Thread.currentThread()) worker.interrupt();
        }
    }

    private void emitTouch(float x, float y, boolean down) {
        ITouchDebugCallback cb = callback;
        if (!running || cb == null) return;
        try {
            cb.onTouch(x, y, down);
        } catch (RemoteException error) {
            Log.w(TAG, "Touch callback disconnected", error);
            stopCaptureInternal();
        }
    }

    private void report(String state, String detail) {
        ITouchDebugCallback cb = callback;
        if (cb == null) return;
        try { cb.onStatus(state, detail); }
        catch (RemoteException error) { Log.w(TAG, "Status callback disconnected", error); }
    }

    private static long parseHex(String hex) {
        try { return Long.parseLong(hex, 16); }
        catch (NumberFormatException ignored) { return 0L; }
    }

    private static float normalize(long value, int min, int max) {
        return clamp((float) (value - min) / (float) (max - min));
    }

    private static float[] rotate(float x, float y, int rotation) {
        switch (rotation) {
            case 1: return new float[]{1.0f - y, x};
            case 2: return new float[]{1.0f - x, 1.0f - y};
            case 3: return new float[]{y, 1.0f - x};
            default: return new float[]{x, y};
        }
    }

    private static float clamp(float value) {
        return Math.max(-1.0f, Math.min(1.0f, value));
    }

    @Override
    public void destroy() {
        stopCaptureInternal();
        callback = null;
        System.exit(0);
    }

    @Override
    public void exit() {
        destroy();
    }
}
