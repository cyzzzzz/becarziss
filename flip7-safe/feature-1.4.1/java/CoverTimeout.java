package io.github.rakinrkz.flipctl.flip7safe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.lang.ref.WeakReference;

/** Samsung's per-user cover display timeout, in seconds. Read and write only on user action. */
final class CoverTimeout {
    private static final int[] SECONDS = {5, 10, 15, 30, 60, 120, 300};
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CoverTimeout() {}

    private static String text(Context context, String chinese, String english) {
        String language = context.getResources().getConfiguration().getLocales().get(0).getLanguage();
        return "zh".equals(language) ? chinese : english;
    }

    static String title(Activity activity) {
        return text(activity, "外屏熄灭时间", "Cover screen timeout");
    }

    static void addRow(Activity activity, LinearLayout group) {
        Button row = UiStyle.row(activity, android.R.string.ok, view -> show(activity));
        row.setText(title(activity));
        // Same disclosure icon as the adjacent choice rows in the pinned 1.4 resources.
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(
                null, null, UiStyle.icon(activity, 0x7f020007), null);
        group.addView(row);
    }

    private static String duration(Context context, int seconds) {
        if (seconds > 0 && seconds % 60 == 0) {
            return seconds / 60 + text(context, " 分钟", " min");
        }
        return seconds + text(context, " 秒", " s");
    }

    static void show(Activity activity) {
        Context app = activity.getApplicationContext();
        if (!FlipShell.ready()) {
            notify(activity, text(activity, "请先启动 Shizuku 并授权。", "Start Shizuku and grant access first."));
            return;
        }
        String[] labels = new String[SECONDS.length];
        for (int index = 0; index < labels.length; index++) {
            labels[index] = duration(activity, SECONDS[index]);
        }
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(title(activity))
                .setSingleChoiceItems(labels, -1, (window, index) -> {
                    window.dismiss();
                    change(activity, SECONDS[index]);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        dialog.getListView().setEnabled(false);
        WeakReference<Activity> owner = new WeakReference<>(activity);
        WeakReference<AlertDialog> choice = new WeakReference<>(dialog);
        boolean queued = FlipShell.submit(() -> {
            int current = readSeconds(FlipShell.run(app, "cover-timeout"));
            MAIN.post(() -> {
                Activity host = owner.get();
                AlertDialog menu = choice.get();
                if (!alive(host) || menu == null || !menu.isShowing()) return;
                if (current < 0) {
                    menu.dismiss();
                    notify(host, text(host, "无法读取三星外屏熄灭时间。", "Unable to read Samsung's cover timeout."));
                    return;
                }
                for (int index = 0; index < SECONDS.length; index++) {
                    if (SECONDS[index] == current) menu.getListView().setItemChecked(index, true);
                }
                menu.setTitle(title(host) + " · " + duration(host, current));
                menu.getListView().setEnabled(true);
            });
        }, false);
        if (!queued) {
            dialog.dismiss();
            busy(activity);
        }
    }

    private static void change(Activity activity, int desired) {
        Context app = activity.getApplicationContext();
        WeakReference<Activity> owner = new WeakReference<>(activity);
        boolean queued = FlipShell.submit(() -> {
            int stored = readSeconds(FlipShell.run(app, "cover-timeout", Integer.toString(desired)));
            MAIN.post(() -> {
                Activity host = owner.get();
                if (!alive(host)) return;
                if (stored < 0) {
                    notify(host, text(host, "未能确认保存结果，请重新打开此项核对。",
                            "Could not verify the change. Reopen this setting to check."));
                } else if (stored != desired) {
                    notify(host, text(host, "系统当前保存的外屏熄灭时间为 ",
                            "The system reports a cover timeout of ") + duration(host, stored));
                } else {
                    notify(host, text(host, "已保存外屏熄灭时间：", "Cover timeout saved: ") + duration(host, stored));
                }
            });
        }, false);
        if (!queued) busy(activity);
    }

    private static int readSeconds(FlipShell.Result result) {
        if (!result.ok()) return -1;
        try {
            int value = Integer.parseInt(result.rawOutput.trim());
            return value > 0 ? value : -1;
        } catch (NumberFormatException invalidValue) {
            return -1;
        }
    }

    private static boolean alive(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    private static void busy(Activity activity) {
        notify(activity, text(activity, "操作进行中，请稍后重试。", "Another action is in progress. Try again."));
    }

    private static void notify(Activity activity, String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }
}
