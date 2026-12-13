package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Small persistent diagnostics logger.
 *
 * Primary destination: /storage/emulated/0/vtuberdroid/logs/
 * A private app-files fallback is used if shared storage is not writable.
 */
public final class VtuberLog {
    private static final String TAG = "VtuberDroid";
    private static final long MAX_LOG_BYTES = 8L * 1024L * 1024L;
    private static final Object LOCK = new Object();

    private static Context appContext;
    private static File logDirectory;
    private static File latestLog;
    private static File sessionLog;
    private static String sessionName;
    private static boolean handlerInstalled;

    private static boolean loggingEnabled() {
        try { return appContext == null || appContext.getSharedPreferences("vtuberdroid_advanced", Context.MODE_PRIVATE)
                .getBoolean("logs_enabled", true); }
        catch (Throwable ignored) { return true; }
    }

    private VtuberLog() { }

    public static void initialize(Context context) {
        synchronized (LOCK) {
            appContext = context.getApplicationContext();

            // Always retry the requested shared folder. The first initialize()
            // may happen before Android grants storage permission.
            File shared = new File(Environment.getExternalStorageDirectory(),
                    "vtuberdroid/logs");
            if (ensureDirectory(shared)) {
                logDirectory = shared;
            } else if (logDirectory == null || !logDirectory.canWrite()) {
                File external = appContext.getExternalFilesDir("logs");
                if (ensureDirectory(external)) logDirectory = external;
                else {
                    File internal = new File(appContext.getFilesDir(), "logs");
                    if (ensureDirectory(internal)) logDirectory = internal;
                }
            }

            if (logDirectory != null) {
                latestLog = new File(logDirectory, "latest.log");
                if (sessionName == null) {
                    sessionName = "session-" + new SimpleDateFormat(
                            "yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".log";
                }
                sessionLog = new File(logDirectory, sessionName);
            }

            installCrashHandlerLocked();
            writeLocked("INFO", "Logger", "Diagnostics initialized. Directory="
                    + (logDirectory == null ? "UNAVAILABLE" : logDirectory.getAbsolutePath()));
        }
    }

    private static boolean ensureDirectory(File directory) {
        try {
            return directory != null
                    && (directory.isDirectory() || directory.mkdirs())
                    && directory.canWrite();
        } catch (SecurityException error) {
            return false;
        }
    }

    private static void installCrashHandlerLocked() {
        if (handlerInstalled) return;
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            e("FATAL", "Uncaught exception on " + thread.getName(), error);
            captureLogcat("uncaught-exception");
            if (previous != null) previous.uncaughtException(thread, error);
        });
        handlerInstalled = true;
    }

    public static void i(String source, String message) {
        write("INFO", source, message, null);
    }

    public static void w(String source, String message) {
        write("WARN", source, message, null);
    }

    public static void e(String source, String message, Throwable error) {
        write("ERROR", source, message, error);
    }

    public static String getLogDirectoryPath() {
        synchronized (LOCK) {
            return logDirectory == null ? "unavailable" : logDirectory.getAbsolutePath();
        }
    }

    private static void write(String level, String source, String message, Throwable error) {
        if (!loggingEnabled()) return;
        synchronized (LOCK) {
            writeLocked(level, source, message);
            if (error != null) {
                String stack = stackTrace(error);
                appendLocked(stack);
                Log.e(TAG, source + ": " + message, error);
            }
        }
        if (error == null) {
            if ("WARN".equals(level)) Log.w(TAG, source + ": " + message);
            else if ("ERROR".equals(level)) Log.e(TAG, source + ": " + message);
            else Log.i(TAG, source + ": " + message);
        }
    }

    private static void writeLocked(String level, String source, String message) {
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date());
        appendLocked(time + " [" + level + "] [" + source + "] "
                + String.valueOf(message) + "\n");
    }

    private static void appendLocked(String text) {
        if (logDirectory == null || latestLog == null) return;
        try {
            rotateIfNeeded(latestLog);
            if (sessionLog != null) rotateIfNeeded(sessionLog);
            appendFile(latestLog, text);
            if (sessionLog != null && !sessionLog.equals(latestLog)) appendFile(sessionLog, text);
        } catch (Throwable error) {
            Log.e(TAG, "Could not write diagnostic file", error);
        }
    }

    private static void rotateIfNeeded(File file) {
        if (file.exists() && file.length() > MAX_LOG_BYTES) {
            File backup = new File(file.getParentFile(), file.getName() + ".1");
            if (backup.exists()) backup.delete();
            if (!file.renameTo(backup)) {
                try (FileOutputStream output = new FileOutputStream(file, false)) {
                    output.write("Log rotated after size limit.\n".getBytes("UTF-8"));
                } catch (Exception ignored) { }
            }
        }
    }

    private static void appendFile(File file, String text) throws Exception {
        try (FileWriter writer = new FileWriter(file, true)) {
            writer.write(text);
            writer.flush();
        }
    }

    private static String stackTrace(Throwable error) {
        java.io.StringWriter buffer = new java.io.StringWriter();
        error.printStackTrace(new PrintWriter(buffer));
        return buffer.toString() + "\n";
    }

    /**
     * Saves recent main/crash logcat buffers next to latest.log.
     * This also provides a useful trace after native SIGSEGV, which Java's
     * UncaughtExceptionHandler cannot intercept.
     */
    public static void captureLogcat(String reason) {
        if (!loggingEnabled()) return;
        synchronized (LOCK) {
            if (logDirectory == null) return;
        }

        Process process = null;
        File output = new File(getLogDirectoryPath(), "logcat-latest.txt");
        try {
            process = new ProcessBuilder("logcat", "-d", "-b", "main", "-b", "crash",
                    "-v", "threadtime", "-t", "800").redirectErrorStream(true).start();

            StringBuilder result = new StringBuilder(32 * 1024);
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    result.append(line).append('\n');
                    if (result.length() > 700 * 1024) break;
                }
            }

            boolean finished = process.waitFor(3, TimeUnit.SECONDS);
            if (!finished) process.destroyForcibly();

            synchronized (LOCK) {
                appendLocked("\n--- LOGCAT CAPTURE: " + reason + " ---\n");
                appendLocked(result.toString());
                appendLocked("--- END LOGCAT ---\n");
                if (output.getParentFile() != null) ensureDirectory(output.getParentFile());
                try (FileWriter writer = new FileWriter(output, false)) {
                    writer.write("Capture reason: " + reason + "\n");
                    writer.write(result.toString());
                }
            }
            i("Logger", "Logcat captured (" + reason + ")");
        } catch (Throwable error) {
            e("Logger", "Could not capture logcat (" + reason + ")", error);
            if (process != null) process.destroy();
        }
    }

    public static void captureLogcatAsync(String reason) {
        Thread thread = new Thread(() -> captureLogcat(reason), "vt-logcat-export");
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }
}
