package com.brokenbeterraba.vtuberdroidopt;

import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs with Shizuku's granted identity (ADB shell UID 2000 on non-root ADB).
 * It reads kernel touch events only; it never injects input or stores coordinates.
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
    private volatile long captureGeneration;
    private volatile Process inspectProcess;
    private volatile Process captureProcess;
    private volatile Thread captureThread;
    private volatile ITouchDebugCallback callback;
    private volatile int displayRotation;

    private static final class TouchSlot {
        long x, y;
        boolean hasX, hasY, active;
    }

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
        final long token;
        synchronized (lock) {
            callback = cb;
            displayRotation = rotation;
            running = true;
            token = ++captureGeneration;
            Thread worker = new Thread(() -> captureLoop(token), "VtuberTouchGetevent");
            captureThread = worker;
            worker.start();
        }
    }

    @Override
    public void stopCapture() {
        stopCaptureInternal();
        report("STOPPED", "Leitura dos toques interrompida.");
    }

    private boolean isCurrent(long token) {
        return running && captureGeneration == token;
    }

    private void captureLoop(long token) {
        Process process = null;
        try {
            report(token, "SCANNING", "Procurando o digitalizador da tela via getevent -lp…");
            TouchDevice device = findTouchDevice(token);
            if (!isCurrent(token)) return;
            if (device == null) {
                report(token, "ERROR", "Nenhum dispositivo de toque com eixos X/Y foi encontrado ou o ADB não pode ler /dev/input.");
                return;
            }
            report(token, "DEVICE", "Digitalizador: " + device.path + " • X " + device.minX + "–" + device.maxX
                    + " • Y " + device.minY + "–" + device.maxY + ". Iniciando fluxo ao vivo…");

            process = new ProcessBuilder("/system/bin/getevent", "-lt", device.path)
                    .redirectErrorStream(true).start();
            synchronized (lock) {
                if (!isCurrent(token)) {
                    process.destroy();
                    return;
                }
                captureProcess = process;
            }

            long rawX = 0L, rawY = 0L;
            long lastEmitAt = 0L;
            boolean hasX = false, hasY = false;
            boolean fingerDown = false, lastFingerDown = false;
            int currentSlot = 0;
            Map<Integer, TouchSlot> slots = new LinkedHashMap<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while (isCurrent(token) && (line = reader.readLine()) != null) {
                    Matcher event = EVENT.matcher(line);
                    if (event.find()) {
                        String code = event.group(1);
                        String hex = event.group(2);
                        long value = parseHex(hex);
                        if ("ABS_MT_SLOT".equals(code)) {
                            currentSlot = (int) value;
                            slots.computeIfAbsent(currentSlot, ignored -> new TouchSlot());
                        } else if ("ABS_MT_TRACKING_ID".equals(code)) {
                            TouchSlot slot = slots.computeIfAbsent(currentSlot, ignored -> new TouchSlot());
                            slot.active = !"ffffffff".equalsIgnoreCase(hex);
                            if (!slot.active) {
                                // Keep the last coordinates for a clean touch-up event.
                                if (currentSlot == 0) fingerDown = false;
                            }
                        } else if ("ABS_MT_POSITION_X".equals(code)) {
                            TouchSlot slot = slots.computeIfAbsent(currentSlot, ignored -> new TouchSlot());
                            slot.x = value; slot.hasX = true;
                        } else if ("ABS_MT_POSITION_Y".equals(code)) {
                            TouchSlot slot = slots.computeIfAbsent(currentSlot, ignored -> new TouchSlot());
                            slot.y = value; slot.hasY = true;
                        } else if ("ABS_X".equals(code)) {
                            rawX = value; hasX = true;
                        } else if ("ABS_Y".equals(code)) {
                            rawY = value; hasY = true;
                        } else if ("BTN_TOUCH".equals(code)) {
                            fingerDown = value != 0L;
                        }
                    }

                    if (line.contains("SYN_REPORT")) {
                        if (device.multiTouch()) {
                            // Track the first active contact, not whichever finger happened
                            // to emit the most recent ABS_MT_POSITION event.
                            TouchSlot primary = null;
                            for (TouchSlot slot : slots.values()) {
                                if (slot.active && slot.hasX && slot.hasY) {
                                    primary = slot;
                                    break;
                                }
                            }
                            if (primary != null) {
                                rawX = primary.x; rawY = primary.y;
                                hasX = hasY = true;
                                fingerDown = true;
                            } else {
                                fingerDown = false;
                            }
                        }
                        if (!hasX || !hasY) continue;
                        long now = SystemClock.elapsedRealtime();
                        // Preserve down/up transitions even when they occur inside the
                        // normal 30 Hz Binder update interval.
                        if (now - lastEmitAt < 33L && fingerDown == lastFingerDown) continue;
                        lastEmitAt = now;
                        lastFingerDown = fingerDown;
                        float nx = normalize(rawX, device.minX, device.maxX);
                        float ny = normalize(rawY, device.minY, device.maxY);
                        float[] rotated = rotate(nx, ny, displayRotation);
                        float gazeX = clamp(rotated[0] * 2.0f - 1.0f);
                        float gazeY = clamp(1.0f - rotated[1] * 2.0f);
                        emitTouch(token, gazeX, gazeY, fingerDown);
                    }
                }
            }
            if (isCurrent(token)) report(token, "STOPPED", "O fluxo getevent foi encerrado pelo sistema.");
        } catch (SecurityException error) {
            report(token, "ERROR", "Permissão negada ao ler eventos de entrada. Confirme que Shizuku foi iniciado como ADB (UID 2000).");
        } catch (Throwable error) {
            report(token, "ERROR", "Falha na captura ADB: " + error.getClass().getSimpleName()
                    + (error.getMessage() == null ? "" : " — " + error.getMessage()));
            Log.e(TAG, "Touch input capture failed", error);
        } finally {
            synchronized (lock) {
                if (captureProcess == process) captureProcess = null;
                if (process != null) process.destroy();
                if (captureGeneration == token) {
                    running = false;
                    if (captureThread == Thread.currentThread()) captureThread = null;
                }
            }
        }
    }

    private TouchDevice findTouchDevice(long token) throws IOException, InterruptedException {
        Process inspect = new ProcessBuilder("/system/bin/getevent", "-lp")
                .redirectErrorStream(true).start();
        synchronized (lock) {
            if (!isCurrent(token)) {
                inspect.destroy();
                return null;
            }
            inspectProcess = inspect;
        }

        Map<String, TouchDevice> devices = new LinkedHashMap<>();
        TouchDevice current = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inspect.getInputStream()))) {
            String line;
            while (isCurrent(token) && (line = reader.readLine()) != null) {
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
            synchronized (lock) {
                if (inspectProcess == inspect) inspectProcess = null;
            }
            if (inspect.isAlive()) inspect.destroy();
        }
        inspect.waitFor();
        if (!isCurrent(token)) return null;
        for (TouchDevice device : devices.values()) {
            if (device.multiTouch() && device.usable()) return device;
        }
        for (TouchDevice device : devices.values()) {
            if (device.usable()) return device;
        }
        return null;
    }

    private void stopCaptureInternal() {
        Thread worker;
        synchronized (lock) {
            running = false;
            ++captureGeneration;
            Process inspect = inspectProcess;
            inspectProcess = null;
            if (inspect != null) inspect.destroy();
            Process process = captureProcess;
            captureProcess = null;
            if (process != null) process.destroy();
            worker = captureThread;
            captureThread = null;
            if (worker != null && worker != Thread.currentThread()) worker.interrupt();
        }
        // Do not launch a replacement getevent reader while the previous reader
        // still owns the input stream. Never join the current callback thread.
        if (worker != null && worker != Thread.currentThread()) {
            try {
                worker.join(700L);
                if (worker.isAlive()) {
                    Log.w(TAG, "Previous touch reader did not stop within 700 ms");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void emitTouch(long token, float x, float y, boolean down) {
        ITouchDebugCallback cb = callback;
        if (!isCurrent(token) || cb == null) return;
        try {
            cb.onTouch(x, y, down);
        } catch (RemoteException error) {
            Log.w(TAG, "Touch callback disconnected", error);
            stopCaptureInternal();
        }
    }

    private void report(long token, String state, String detail) {
        ITouchDebugCallback cb = callback;
        if (!isCurrent(token) || cb == null) return;
        try { cb.onStatus(state, detail); }
        catch (RemoteException error) { Log.w(TAG, "Status callback disconnected", error); }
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
}
