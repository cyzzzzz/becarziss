package io.github.rakinrkz.flipctl.flip7safe;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;

/** Apply an explicit 1.4 direction to the physical cover through the existing shell worker. */
final class CoverDesktopRotation {
    private static final int NONE = -1;
    private static int pending = NONE;
    private static boolean scheduled;

    private CoverDesktopRotation() {}

    static void enter(Context context, String mode) {
        if ("cover".equals(mode) || "dual".equals(mode)) {
            int target = UiStyle.coverQuarterTurns(context);
            String stored = UiStyle.getPrefs(context).getString("rotation", null);
            if (UiStyle.DIRECTIONS[target].equals(stored)) {
                apply(context, target);
            }
        } else {
            synchronized (CoverDesktopRotation.class) {
                pending = NONE;
            }
        }
    }

    static void applyIfActive(Context context, int target) {
        DisplayManager manager = context.getSystemService(DisplayManager.class);
        Display cover = manager == null ? null : manager.getDisplay(1);
        if (cover != null && cover.getState() == Display.STATE_ON) apply(context, target);
    }

    static synchronized void apply(Context context, int target) {
        if (target < 0 || target > 3) return;
        Context app = context.getApplicationContext();
        pending = target;
        if (scheduled) return;
        scheduled = true;
        if (!FlipShell.submit(() -> drain(app), false)) {
            scheduled = false;
            pending = NONE;
            feedback(app, "操作队列已满，请稍后重试外屏旋转。",
                    "Another action is in progress. Try rotating the cover again.");
        }
    }

    private static void drain(Context app) {
        for (;;) {
            int target;
            synchronized (CoverDesktopRotation.class) {
                target = pending;
                if (target == NONE) {
                    scheduled = false;
                    return;
                }
                pending = NONE;
            }
            try {
                if (!FlipShell.run(app, "rotate-cover", Integer.toString(target)).ok()) {
                    feedback(app, "未能确认外屏系统方向。可点「主屏」恢复原方向策略。",
                            "Could not confirm cover display rotation. Use Main screen to restore its previous policy.");
                }
            } catch (RuntimeException unavailable) {
                feedback(app, "无法连接屏幕控制服务，请检查 Shizuku。",
                        "Could not reach the display controls. Check Shizuku.");
            }
        }
    }

    private static void feedback(Context app, String chinese, String english) {
        boolean zh = "zh".equals(app.getResources().getConfiguration().getLocales().get(0).getLanguage());
        UiStyle.feedback(app, zh ? chinese : english);
    }
}
