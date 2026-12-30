package com.siproxygo.bisat;

import android.content.Context;
import android.util.Log;
import androidx.preference.PreferenceManager;
import com.siproxygo.BuildConfig;
import com.siproxygo.R;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class BisatLog {

    private static final String TAG = "bisat";
    private static final int MAX_ROTATIONS = 3;

    static long maxFileSizeBytes = 2L * 1024 * 1024;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private static volatile File dir;
    private static volatile File logFile;
    private static volatile boolean debugEnabled;

    private BisatLog() {}

    public static void init(final Context context) {
        final Context app = context.getApplicationContext();
        dir =
                new File(
                        BuildConfig.DEBUG ? app.getExternalFilesDir(null) : app.getFilesDir(),
                        "logs");
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "could not create log directory " + dir);
        }
        logFile = new File(dir, "bisat.log");
        debugEnabled = readDefaultDebugSetting(app);
    }

    private static boolean readDefaultDebugSetting(final Context context) {
        final var prefs = PreferenceManager.getDefaultSharedPreferences(context);
        final boolean defaultValue = context.getResources().getBoolean(R.bool.bisat_debug_logs);
        return prefs.getBoolean("bisat_debug_logs", defaultValue);
    }

    public static boolean debug() {
        return debugEnabled;
    }

    public static void setDebug(final boolean enabled) {
        debugEnabled = enabled;
    }

    public static void line(final String rawLine) {
        Log.d(TAG, rawLine);
        EXECUTOR.execute(() -> write(rawLine));
    }

    public static void d(final String event, final Object... kv) {
        if (!debug()) {
            return;
        }
        emit("DEBUG", event, kv);
    }

    public static void i(final String event, final Object... kv) {
        emit("INFO", event, kv);
    }

    public static void w(final String event, final Object... kv) {
        emit("WARN", event, kv);
    }

    private static void emit(final String level, final String event, final Object... kv) {
        final String line = format(level, event, kv);
        switch (level) {
            case "WARN" -> Log.w(TAG, line);
            case "INFO" -> Log.i(TAG, line);
            default -> Log.d(TAG, line);
        }
        EXECUTOR.execute(() -> write(line));
    }

    static String format(final String level, final String event, final Object... kv) {
        final StringBuilder sb = new StringBuilder();
        sb.append("time=").append(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        sb.append(" level=").append(level);
        sb.append(" src=java");
        sb.append(" event=").append(event);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            sb.append(' ').append(kv[i]).append('=').append(quote(String.valueOf(kv[i + 1])));
        }
        return sb.toString();
    }

    private static String quote(final String value) {
        if (value.indexOf(' ') < 0) {
            return value;
        }
        return "\"" + value.replace("\"", "\\\"") + "\"";
    }

    private static void write(final String line) {
        final File file = logFile;
        if (file == null) {
            return;
        }
        rotateIfNeeded(file, line.length() + 1);
        try (final FileWriter writer = new FileWriter(file, true)) {
            writer.write(line);
            writer.write("\n");
        } catch (final IOException e) {
            Log.w(TAG, "could not write log line", e);
        }
    }

    private static void rotateIfNeeded(final File file, final int extraBytes) {
        if (file.length() + extraBytes <= maxFileSizeBytes) {
            return;
        }
        final File last = new File(dir, "bisat.log." + MAX_ROTATIONS);
        if (last.exists()) {
            last.delete();
        }
        for (int i = MAX_ROTATIONS - 1; i >= 1; i--) {
            final File src = new File(dir, "bisat.log." + i);
            if (src.exists()) {
                src.renameTo(new File(dir, "bisat.log." + (i + 1)));
            }
        }
        if (file.exists()) {
            file.renameTo(new File(dir, "bisat.log.1"));
        }
    }

    public static File dir() {
        return dir;
    }

    public static File[] files() {
        final File d = dir;
        if (d == null) {
            return new File[0];
        }
        final var found = new java.util.ArrayList<File>();
        final File main = new File(d, "bisat.log");
        if (main.exists()) {
            found.add(main);
        }
        for (int i = 1; i <= MAX_ROTATIONS; i++) {
            final File f = new File(d, "bisat.log." + i);
            if (f.exists()) {
                found.add(f);
            }
        }
        return found.toArray(new File[0]);
    }

    public static void crash(final String trace) {
        emit("WARN", "app_crash", "trace", trace.replace("\n", "\\n"));
        try {
            flush();
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static void flush() throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        EXECUTOR.execute(latch::countDown);
        latch.await(5, TimeUnit.SECONDS);
    }
}
