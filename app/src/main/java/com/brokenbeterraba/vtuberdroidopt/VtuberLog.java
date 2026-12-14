package com.brokenbeterraba.vtuberdroidopt;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Bounded asynchronous diagnostic logger.
 *
 * Camera and inference workers must never wait for shared-storage writes.
 * Records are buffered on a low-priority writer thread and appended in batches.
 * The queue is bounded so logging cannot grow memory use without limit.
 */
public final class VtuberLog {
    private static final String TAG = "VtuberDroid";
    private static final long MAX_LOG_BYTES = 8L * 1024L * 1024L;
    private static final Object LOCK = new Object();
    private static final Object FILE_LOCK = new Object();
    private static final ArrayBlockingQueue<String> PENDING = new ArrayBlockingQueue<>(1024);
    private static final ThreadLocal<SimpleDateFormat> TIME_FORMAT =
            new ThreadLocal<SimpleDateFormat>() {
                @Override protected SimpleDateFormat initialValue() {
                    return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
                }
            };

    private static Context appContext;
    private static File logDirectory;
    private static File latestLog;
    private static File sessionLog;
    private static String sessionName;
    private static boolean handlerInstalled;
    private static Thread writerThread;
    private static long droppedRecords;

    private static boolean loggingEnabled() {
        try {
            return appContext == null || appContext.getSharedPreferences(
                    "vtuberdroid_advanced", Context.MODE_PRIVATE).getBoolean("logs_enabled", true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private VtuberLog() { }

    public static void initialize(Context context) {
        synchronized (LOCK) {
            appContext = context.getApplicationContext();

            File shared = new File(Environment.getExternalStorageDirectory(), "vtuberdroid/logs");
            if (ensureDirectory(shared)) {
                logDirectory = shared;
            } else if (logDirectory == null || !logDirectory.canWrite()) {
                File external = appContext.getExternalFilesDir("logs");
                if (ensureDirectory(external)) {
                    logDirectory = external;
                } else {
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

            startWriterLocked();
            installCrashHandlerLocked();
            enqueueLocked(formatRecord("INFO", "Logger", "Diagnostics initialized. Directory="
                    + (logDirectory == null ? "UNAVAILABLE" : logDirectory.getAbsolutePath()), null), false);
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

    private static void startWriterLocked() {
        if (writerThread != null && writerThread.isAlive()) return;
        writerThread = new Thread(VtuberLog::writerLoop, "vt-log-writer");
        writerThread.setDaemon(true);
        writerThread.setPriority(Thread.MIN_PRIORITY);
        writerThread.start();
    }

    private static void writerLoop() {
        ArrayList<String> batch = new ArrayList<>(64);
        while (!Thread.currentThread().isInterrupted()) {
            try {
                String first = PENDING.take();
                batch.clear();
                batch.add(first);
                PENDING.drainTo(batch, 63);

                StringBuilder combined = new StringBuilder(4096);
                for (String record : batch) combined.append(record);
                synchronized (FILE_LOCK) {
                    appendLocked(combined.toString());
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Throwable error) {
                Log.e(TAG, "Asynchronous log writer failed", error);
            }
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
        String record = formatRecord(level, source, message, error);
        boolean important = !"INFO".equals(level);
        synchronized (LOCK) {
            startWriterLocked();
            enqueueLocked(record, important);
        }

        String tagMessage = source + ": " + String.valueOf(message);
        if (error != null) Log.e(TAG, tagMessage, error);
        else if ("WARN".equals(level)) Log.w(TAG, tagMessage);
        else if ("ERROR".equals(level)) Log.e(TAG, tagMessage);
        else Log.i(TAG, tagMessage);
    }

    private static String formatRecord(String level, String source, String message, Throwable error) {
        StringBuilder record = new StringBuilder(256);
        record.append(TIME_FORMAT.get().format(new Date()))
                .append(" [").append(level).append("] [")
                .append(source).append("] ")
                .append(String.valueOf(message)).append('\n');
        if (error != null) {
            java.io.StringWriter stack = new java.io.StringWriter();
            error.printStackTrace(new PrintWriter(stack));
            record.append(stack).append('\n');
        }
        return record.toString();
    }

    /** Must be called while holding LOCK. */
    private static void enqueueLocked(String record, boolean important) {
        if (PENDING.offer(record)) return;
        droppedRecords++;
        if (important) {
            // Preserve warnings/errors by discarding the oldest queued INFO record.
            PENDING.poll();
            if (!PENDING.offer(record)) {
                Log.e(TAG, "Persistent log queue is full; important record could not be queued");
            }
        }
    }

    /** Must be called while holding FILE_LOCK. */
    private static void appendLocked(String text) {
        if (logDirectory == null || latestLog == null || text == null || text.isEmpty()) return;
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

    /**
     * Saves recent main/crash logcat buffers next to latest.log.
     * This operation is intentionally synchronous only for explicit exports
     * and fatal-error capture, never for normal frame or inference logging.
     */
    public static void captureLogcat(String reason) {
        if (!loggingEnabled()) return;
        String directory = getLogDirectoryPath();
        if ("unavailable".equals(directory)) return;

        Process process = null;
        File output = new File(directory, "logcat-latest.txt");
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

            synchronized (FILE_LOCK) {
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

    static long droppedRecordCountForTests() {
        synchronized (LOCK) {
            return droppedRecords;
        }
    }
}
