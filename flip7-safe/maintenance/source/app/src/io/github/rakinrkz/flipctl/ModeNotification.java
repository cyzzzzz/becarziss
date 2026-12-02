package io.github.rakinrkz.flipctl.flip7safe;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The overlay owns ID 1; notification-only mode uses ID 2 and needs no service. */
final class ModeNotification {
    static final int ID = 1;
    private static final int WITHOUT_OVERLAY_ID = 2;
    private static final String CHANNEL = "mode";
    private static volatile boolean serviceRequested;
    private static volatile boolean serviceRunning;
    private static volatile String activeMode;
    private static volatile String activeLocale;
    private static String channelName;
    private static volatile boolean buttonAvailable;
    private static volatile CountDownLatch escapeSignal;

    private ModeNotification() {}

    /** Worker-only: establish the return button before a command can turn the inner screen off. */
    static boolean prepareCoverEscape(Context app) {
        CountDownLatch signal = new CountDownLatch(1);
        escapeSignal = signal;
        update(app, "cover");
        try {
            if (!buttonAvailable) signal.await(1500, TimeUnit.MILLISECONDS);
            return buttonAvailable;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt(); return false;
        } finally { if (escapeSignal == signal) escapeSignal = null; }
    }

    static void buttonAvailability(boolean available) {
        buttonAvailable = available;
        CountDownLatch signal = escapeSignal;
        if (signal != null) signal.countDown();
    }

    /** Preparation failed before any state request; cancel new UI without retrying a bad window. */
    static void cancelCoverPreparation(Context app, String previousMode) {
        try { app.stopService(new Intent(app, CoverButtonService.class)); }
        catch (RuntimeException error) { Log.e("ScreensNotification", "Cannot cancel cover preparation", error); }
        serviceRequested = false;
        if ("main".equals(previousMode)) update(app, "main");
        else showNotificationOnly(app, previousMode);
    }

    static void update(Context context, String mode) {
        Context app = context.getApplicationContext();
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        Intent service = new Intent(app, CoverButtonService.class);
        try {
            if ("main".equals(mode)) {
                app.stopService(service);
                manager.cancel(ID); manager.cancel(WITHOUT_OVERLAY_ID);
                serviceRequested = false; activeMode = null; activeLocale = null;
                return;
            }
            // Cover-only must keep its established escape control even if preferences change.
            boolean overlay = "cover".equals(mode) || AppSettings.overlayEnabled(app);
            if (!overlay) {
                app.stopService(service);
                serviceRequested = false;
                showNotificationOnly(app, mode);
                return;
            }
            manager.cancel(WITHOUT_OVERLAY_ID);
            String locale = app.getResources().getConfiguration().getLocales().toLanguageTags();
            if (serviceRunning) {
                if (!mode.equals(activeMode)) {
                    app.startForegroundService(service.putExtra(CoverButtonService.EXTRA_MODE, mode));
                } else if (!locale.equals(activeLocale)) manager.notify(ID, build(app, mode));
                activeMode = mode; activeLocale = locale;
            } else if (!serviceRequested || !mode.equals(activeMode)) {
                serviceRequested = true; activeMode = mode; activeLocale = locale;
                try {
                    app.startForegroundService(service.putExtra(CoverButtonService.EXTRA_MODE, mode));
                } catch (RuntimeException error) {
                    serviceRequested = false;
                    showNotificationOnly(app, mode);
                    feedback(app, app.getString(R.string.overlay_error_show));
                    Log.e("ScreensNotification", "Foreground service unavailable", error);
                }
            }
        } catch (RuntimeException error) {
            Log.e("ScreensNotification", "Cannot update notification", error);
            feedback(app, app.getString(R.string.status_operation_failed));
        }
    }

    static void serviceStarted(String mode) { serviceRunning = true; serviceRequested = false; activeMode = mode; }
    static void serviceStopped() { serviceRunning = false; serviceRequested = false; }

    static void showNotificationOnly(Context context, String mode) {
        Context app = context.getApplicationContext();
        try {
            // A separate ID prevents late foreground-service teardown from deleting this return action.
            app.getSystemService(NotificationManager.class).notify(WITHOUT_OVERLAY_ID, build(app, mode));
            activeMode = mode;
            activeLocale = app.getResources().getConfiguration().getLocales().toLanguageTags();
        } catch (RuntimeException error) {
            Log.e("ScreensNotification", "Cannot post return notification", error);
            feedback(app, app.getString(R.string.status_operation_failed));
        }
    }

    static Notification build(Context context, String mode) {
        String name = context.getString(R.string.notification_channel);
        if (!name.equals(channelName)) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_DEFAULT);
            channel.setSound(null, null); channel.enableVibration(false);
            context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
            channelName = name;
        }
        boolean cover = "cover".equals(mode);
        boolean overlay = cover || AppSettings.overlayEnabled(context);
        return new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_screens)
                .setContentTitle(context.getString(cover ? R.string.mode_cover : R.string.mode_dual))
                .setContentText(context.getString(overlay ? R.string.notification_button_hint : R.string.notification_return_hint))
                .setContentIntent(switchIntent(context, "main"))
                .setOngoing(true).setOnlyAlertOnce(true)
                .addAction(action(context, "main", R.string.mode_main))
                .addAction(cover ? action(context, "dual", R.string.mode_dual) : action(context, "cover", R.string.mode_cover))
                .build();
    }

    static void feedback(Context context, String text) {
        Context app = context.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(() -> {
            try { Toast.makeText(app, text, Toast.LENGTH_LONG).show(); }
            catch (RuntimeException error) { Log.e("ScreensNotification", "Cannot show feedback", error); }
        });
    }

    private static Notification.Action action(Context context, String mode, int label) {
        return new Notification.Action.Builder(null, context.getString(label), switchIntent(context, mode)).build();
    }

    private static PendingIntent switchIntent(Context context, String mode) {
        Intent intent = new Intent(context, SwitchReceiver.class).putExtra(SwitchReceiver.EXTRA_MODE, mode);
        return PendingIntent.getBroadcast(context, mode.hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
