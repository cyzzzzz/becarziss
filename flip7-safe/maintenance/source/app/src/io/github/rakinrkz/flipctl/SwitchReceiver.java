package io.github.rakinrkz.flipctl.flip7safe;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.atomic.AtomicBoolean;

/** Notification actions never wait behind queued shell work or retain an Activity. */
public class SwitchReceiver extends BroadcastReceiver {
    static final String EXTRA_MODE = "mode";

    @Override
    public void onReceive(Context context, Intent intent) {
        String mode = intent.getStringExtra(EXTRA_MODE);
        if (!"main".equals(mode) && !"cover".equals(mode) && !"dual".equals(mode)) return;
        Context app = context.getApplicationContext();
        PendingResult pending = goAsync();
        Handler main = new Handler(Looper.getMainLooper());
        AtomicBoolean finished = new AtomicBoolean();
        Runnable timeout = () -> {
            if (finished.compareAndSet(false, true)) {
                pending.finish();
                ModeNotification.feedback(app, app.getString(R.string.error_shell_timeout));
            }
        };
        // Independent of potentially blocked Shizuku Binder calls: release the broadcast
        // within 8s. Never submit a second state request or retry after timing out.
        main.postDelayed(timeout, 8000);
        boolean accepted = FlipShell.executeExclusive(() -> {
            try {
                if (finished.get()) return;
                if (!FlipShell.awaitReady(750)) {
                    if (!finished.get()) ModeNotification.feedback(app, app.getString(R.string.status_shizuku_off));
                    return;
                }
                if (finished.get()) return;
                FlipShell.Result result = FlipShell.switchTo(app, mode);
                if (!result.ok() && !finished.get()) ModeNotification.feedback(app, result.output);
            } finally {
                main.removeCallbacks(timeout);
                if (finished.compareAndSet(false, true)) pending.finish();
            }
        });
        if (!accepted) {
            main.removeCallbacks(timeout);
            if (finished.compareAndSet(false, true)) pending.finish();
            ModeNotification.feedback(app, app.getString(R.string.busy_retry));
        }
    }
}
