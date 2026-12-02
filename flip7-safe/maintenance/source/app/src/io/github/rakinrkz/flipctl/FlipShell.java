package io.github.rakinrkz.flipctl.flip7safe;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import rikka.shizuku.Shizuku;

/** Bounded, serialized shell work. Callers retain application contexts, not Activities. */
final class FlipShell {
    private static final String SCRIPT = "/data/local/tmp/flip7safe.sh";
    private static final String MISSING = "__FLIP7_SAFE_SCRIPT_MISSING__";
    private static final Object QUEUE_LOCK = new Object();
    private static final ThreadLocal<Long> TASK_DEADLINE = new ThreadLocal<>();
    private static int outstanding;
    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(1, 1, 20,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(2), runnable -> {
                Thread thread = new Thread(runnable, "Screens-shell");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    private static final ScheduledThreadPoolExecutor DEADLINES = new ScheduledThreadPoolExecutor(1,
            runnable -> {
                Thread thread = new Thread(runnable, "Screens-command-deadline");
                thread.setDaemon(true);
                return thread;
            });
    // Remote destruction must not block the deadline scheduler or a UI callback.
    private static final ThreadPoolExecutor CLEANUP = new ThreadPoolExecutor(0, 1, 20,
            TimeUnit.SECONDS, new SynchronousQueue<>(), runnable -> {
                Thread thread = new Thread(runnable, "Screens-process-cleanup");
                thread.setDaemon(true); return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    private static byte[] scriptBytes;
    private static String scriptHash;
    private static Method processMethod;
    private static volatile long statusAt;
    private static volatile Result statusCache;

    static {
        WORK.allowCoreThreadTimeOut(true);
        DEADLINES.setKeepAliveTime(20, TimeUnit.SECONDS);
        DEADLINES.allowCoreThreadTimeOut(true);
        DEADLINES.setRemoveOnCancelPolicy(true);
        Shizuku.addBinderDeadListener(FlipShell::invalidateStatus);
    }

    static final class Result {
        final int exitCode;
        final String output;
        final String rawOutput;
        Result(int exitCode, String output) { this(exitCode, output, output); }
        Result(int exitCode, String output, String rawOutput) {
            this.exitCode = exitCode; this.output = output; this.rawOutput = rawOutput;
        }
        boolean ok() { return exitCode == 0; }
    }

    private FlipShell() {}

    /** False means busy; callers must surface that instead of silently losing an action. */
    static boolean execute(Runnable task) { return submit(task, false); }
    /** Broadcast work is accepted only when idle, never behind a potentially slow request. */
    static boolean executeExclusive(Runnable task) { return submit(task, true); }

    private static boolean submit(Runnable task, boolean exclusive) {
        synchronized (QUEUE_LOCK) {
            if ((exclusive && outstanding != 0) || outstanding >= 3) return false;
            outstanding++;
            try {
                WORK.execute(() -> {
                    TASK_DEADLINE.set(SystemClock.elapsedRealtime() + 7500);
                    try { task.run(); }
                    finally {
                        TASK_DEADLINE.remove();
                        synchronized (QUEUE_LOCK) { outstanding--; }
                    }
                });
                return true;
            } catch (RejectedExecutionException busy) { outstanding--; return false; }
        }
    }

    static boolean ready() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException unavailable) { return false; }
    }

    static boolean awaitReady(long timeoutMs) {
        if (ready()) return true;
        CountDownLatch received = new CountDownLatch(1);
        Shizuku.OnBinderReceivedListener listener = received::countDown;
        Shizuku.addBinderReceivedListenerSticky(listener, new Handler(Looper.getMainLooper()));
        try { received.await(timeoutMs, TimeUnit.MILLISECONDS); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        finally { Shizuku.removeBinderReceivedListener(listener); }
        return ready();
    }

    static Result switchTo(Context context, String mode) {
        Context app = context.getApplicationContext();
        if (!"main".equals(mode) && !"cover".equals(mode) && !"dual".equals(mode)) {
            return new Result(1, app.getString(R.string.error_invalid_mode));
        }
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(1, app.getString(R.string.busy_retry));
        boolean overlay = AppSettings.overlayEnabled(app);
        if ("cover".equals(mode) && !overlay) return new Result(1, app.getString(R.string.error_cover_overlay_disabled));
        if (!"main".equals(mode) && overlay && !Settings.canDrawOverlays(app)) {
            // Only on an explicit mode action. Status refresh never grants permissions.
            call(new String[] {"sh", "-c", "exec appops set \"$1\" SYSTEM_ALERT_WINDOW allow 2>&1",
                    "flip7safe", app.getPackageName()}, null);
        }
        if ("cover".equals(mode) && !Settings.canDrawOverlays(app)) {
            return new Result(1, app.getString(R.string.error_cover_overlay_permission));
        }
        if ("cover".equals(mode)) {
            Result guard = run(app, "mode"); // includes the original-controller guard
            if (!guard.ok()) return guard;
            String previousMode = guard.rawOutput.trim();
            if (!"main".equals(previousMode) && !"cover".equals(previousMode) && !"dual".equals(previousMode)) {
                return new Result(1, app.getString(R.string.status_unknown));
            }
            if (!ModeNotification.prepareCoverEscape(app)) {
                ModeNotification.cancelCoverPreparation(app, previousMode);
                return new Result(1, app.getString(R.string.overlay_error_show)
                        + "\n" + app.getString(R.string.overlay_error_suffix));
            }
        }
        String panel = app.getPackageName() + "/" + CoverActivity.class.getName();
        String[] args = "dual".equals(mode)
                ? (AppSettings.keepDual(app) ? new String[] {"dual", "--keep", panel} : new String[] {"dual", panel})
                : "cover".equals(mode) ? new String[] {"cover", panel} : new String[] {"main"};
        invalidateStatus();
        Result result = run(app, args);
        if (result.ok()) ModeNotification.update(app, mode);
        return result;
    }

    /** Apply app preferences without requesting or resetting a device state. */
    static Result applySettings(Context context) {
        Context app = context.getApplicationContext();
        if (!AppSettings.keepDual(app)) {
            Result stopped = run(app, "stop-keep");
            if (!stopped.ok()) return stopped;
        }
        invalidateStatus();
        Result current = queryStatus(app);
        if (!current.ok()) return current;
        String mode = current.rawOutput.split("\n", 2)[0].trim();
        if ("cover".equals(mode) && !AppSettings.overlayEnabled(app)) {
            return new Result(1, app.getString(R.string.error_cover_overlay_disabled));
        }
        if ("main".equals(mode) || "dual".equals(mode) || "cover".equals(mode)) ModeNotification.update(app, mode);
        return new Result(0, "");
    }

    /** Synchronous worker-only call. Verify installed bytes before every execution. */
    static Result run(Context context, String... args) {
        Context app = context.getApplicationContext();
        if (Looper.myLooper() == Looper.getMainLooper()) return new Result(1, app.getString(R.string.busy_retry));
        try {
            loadScript(app);
            String check = "exec 2>&1; hash=$(sha256sum " + SCRIPT + " 2>/dev/null); "
                    + "if [ \"${hash%% *}\" != '" + scriptHash + "' ]; then printf '"
                    + MISSING + "\\n'; exit 75; fi; exec sh " + SCRIPT + " \"$@\"";
            Result result = call(command(check, args), null);
            if (result.exitCode == 75 && MISSING.equals(result.output.trim())) {
                String install = "exec 2>&1; umask 077; tmp=" + SCRIPT + ".$$; "
                        + "trap 'rm -f \"$tmp\"' EXIT HUP INT TERM; "
                        + "cat > \"$tmp\" || exit 76; hash=$(sha256sum \"$tmp\") || exit 76; "
                        + "[ \"${hash%% *}\" = '" + scriptHash + "' ] || exit 76; "
                        + "mv -f \"$tmp\" " + SCRIPT + " || exit 76; "
                        + "trap - EXIT HUP INT TERM; exec sh " + SCRIPT + " \"$@\"";
                result = call(command(install, args), scriptBytes);
            }
            return localized(app, result);
        } catch (Exception error) { return localized(app, new Result(76, error.toString())); }
    }

    private static String[] command(String script, String[] args) {
        String[] command = new String[args.length + 4];
        command[0] = "sh"; command[1] = "-c"; command[2] = script; command[3] = "flip7safe";
        System.arraycopy(args, 0, command, 4, args.length);
        return command;
    }

    private static void loadScript(Context app) throws Exception {
        if (scriptBytes != null) return;
        try (InputStream input = app.getAssets().open("flipctl.sh")) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = input.read(buffer)) != -1;) bytes.write(buffer, 0, n);
            byte[] loaded = bytes.toByteArray();
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(loaded)) {
                hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            }
            scriptHash = hex.toString();
            scriptBytes = loaded;
        }
    }

    /** Stdout/stderr are merged by callers, so pipes cannot deadlock each other. */
    private static Result call(String[] command, byte[] input) {
        Long taskDeadline = TASK_DEADLINE.get();
        long timeout = taskDeadline == null ? 6000 : Math.min(6000, taskDeadline - SystemClock.elapsedRealtime());
        if (timeout <= 0) return new Result(124, "Task deadline reached before command start");
        Process process = null;
        InputStream stdout = null;
        InputStream stderr = null;
        OutputStream stdin = null;
        ScheduledFuture<?> deadline = null;
        AtomicBoolean timedOut = new AtomicBoolean();
        try {
            process = newProcess(command);
            final Process running = process;
            // Shizuku getters may transact with a remote Binder. Cache each once on WORK;
            // never call them from the deadline task or while handling a dead Binder.
            stdout = process.getInputStream();
            stderr = process.getErrorStream();
            stdin = process.getOutputStream();
            final InputStream outputPipe = stdout;
            final InputStream errorPipe = stderr;
            final OutputStream inputPipe = stdin;
            deadline = DEADLINES.schedule(() -> {
                timedOut.set(true);
                close(outputPipe); close(errorPipe); close(inputPipe);
                try { CLEANUP.execute(() -> { try { running.destroy(); } catch (RuntimeException ignored) {} }); }
                catch (RejectedExecutionException cleanupBusy) { /* bounded: no extra cleanup thread */ }
            }, timeout, TimeUnit.MILLISECONDS);
            if (input != null) stdin.write(input);
            close(stdin);
            String output = readLimited(stdout);
            if (timedOut.get()) return new Result(124, output);
            return new Result(process.waitFor(), output.trim());
        } catch (Exception error) {
            Throwable cause = error.getCause() != null ? error.getCause() : error;
            return new Result(timedOut.get() ? 124 : -1, cause.toString());
        } finally {
            if (deadline != null) deadline.cancel(false);
            close(stdout); close(stderr); close(stdin);
        }
    }

    private static void close(java.io.Closeable stream) { try { stream.close(); } catch (Exception ignored) {} }

    private static String readLimited(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        boolean truncated = false;
        for (int n; (n = input.read(buffer)) != -1;) {
            int keep = Math.min(n, Math.max(0, 65536 - bytes.size()));
            bytes.write(buffer, 0, keep);
            if (keep != n) truncated = true;
        }
        return bytes.toString("UTF-8") + (truncated ? "\n[output truncated at 64 KiB]" : "");
    }

    private static void invalidateStatus() { statusCache = null; statusAt = 0; }

    private static Result queryStatus(Context app) {
        long now = SystemClock.elapsedRealtime();
        Result cached = statusCache;
        if (cached != null && now - statusAt < 750) return localized(app, cached);
        Result result = run(app, "mode", "--doctor");
        statusCache = new Result(result.exitCode, result.rawOutput);
        statusAt = SystemClock.elapsedRealtime();
        return result;
    }

    static String mode(Context context) {
        if (Looper.myLooper() == Looper.getMainLooper()) return null;
        if (!ready()) return null;
        Result result = queryStatus(context.getApplicationContext());
        return result.ok() ? result.rawOutput.split("\n", 2)[0].trim() : null;
    }

    static String[] modeAndWarnings(Context context) {
        Context app = context.getApplicationContext();
        if (Looper.myLooper() == Looper.getMainLooper()) return new String[] {null, app.getString(R.string.busy_retry)};
        if (!ready()) return new String[] {null, ""};
        Result result = queryStatus(app);
        if (!result.ok()) {
            // A transient query/binder error must not remove an existing return control.
            if (result.rawOutput.contains("official Screens has an active controller")) {
                ModeNotification.update(app, "main"); // own UI only; no device-state reset
            }
            return new String[] {null, result.output};
        }
        String[] lines = result.rawOutput.split("\n", 2);
        return new String[] {lines[0].trim(), lines.length > 1 ? warnings(app, lines[1].trim()) : ""};
    }

    private static Result localized(Context app, Result result) {
        if (result.ok()) return result;
        int message = result.exitCode == 124 ? R.string.error_shell_timeout
                : result.exitCode == 76 ? R.string.error_script_install
                : result.exitCode == -1 ? R.string.error_shizuku_call : R.string.status_operation_failed;
        String raw = result.rawOutput;
        if (raw.contains("official Screens has an active controller")) message = R.string.error_controller_conflict;
        else if (raw.contains("cannot check the official") || raw.contains("cannot inspect the official")) message = R.string.error_controller_check;
        return new Result(result.exitCode, app.getString(message)
                + (raw.isEmpty() ? "" : "\n" + app.getString(R.string.error_details_format, raw)), raw);
    }

    private static String warnings(Context app, String raw) {
        if (raw.isEmpty()) return "";
        StringBuilder result = new StringBuilder();
        for (String line : raw.split("\n")) {
            int message = line.contains("no folded state") ? R.string.warning_no_cover_state
                    : line.contains("no dual-screen state") ? R.string.warning_no_dual_state
                    : line.contains("Default USB configuration") ? R.string.warning_usb_configuration : 0;
            if (result.length() > 0) result.append('\n');
            result.append(message == 0 ? line : app.getString(message));
        }
        return result.toString();
    }

    private static Process newProcess(String[] command) throws Exception {
        if (processMethod == null) {
            processMethod = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            processMethod.setAccessible(true);
        }
        return (Process) processMethod.invoke(null, command, null, null);
    }
}
