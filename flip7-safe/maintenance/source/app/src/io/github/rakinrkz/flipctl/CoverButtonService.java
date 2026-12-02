package io.github.rakinrkz.flipctl.flip7safe;

import android.app.ActivityOptions;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.Toast;

/**
 * While cover or dual mode is on: a small floating button on the cover screen that opens the
 * Screens panel there. Unlike the panel or a notification, closing things on the cover can't
 * remove it. Runs in the foreground so Samsung doesn't freeze the app and drop the button.
 */
public class CoverButtonService extends Service {
    static final String EXTRA_MODE = "mode";
    static final int COVER_DISPLAY = 1;
    private static final String TAG = "ScreensCoverButton";

    private DisplayManager displayManager;
    private WindowManager windowManager;
    private Context overlayContext;
    private String currentMode = "dual";
    private WindowManager.LayoutParams windowParams;
    private View button;
    private Rect buttonSafeBounds;
    private int displayRotation = -1;
    private boolean listenerRegistered;
    private boolean failed;

    private final DisplayManager.DisplayListener displayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {
                    if (displayId == COVER_DISPLAY) refreshSafely();
                }

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId == COVER_DISPLAY) refreshSafely();
                }

                @Override
                public void onDisplayRemoved(int displayId) {
                    if (displayId != COVER_DISPLAY) return;
                    // A window attached to a removed display must not remain a touch target.
                    failed = true;
                    removeButton();
                    Log.i(TAG, "Cover display removed; stopping overlay");
                    ModeNotification.showNotificationOnly(CoverButtonService.this, currentMode);
                    stopSelf();
                }
            };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String mode = intent != null && intent.getStringExtra(EXTRA_MODE) != null
                ? intent.getStringExtra(EXTRA_MODE) : "cover";
        if (failed) return START_NOT_STICKY;
        currentMode = mode;
        if (!"cover".equals(mode) && !AppSettings.overlayEnabled(this)) {
            ModeNotification.showNotificationOnly(this, mode);
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            startForeground(ModeNotification.ID, ModeNotification.build(this, mode),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            ModeNotification.serviceStarted(mode);
            if (!listenerRegistered) {
                displayManager = getSystemService(DisplayManager.class);
                if (displayManager == null) throw new IllegalStateException("Display service unavailable");
                displayManager.registerDisplayListener(displayListener, new Handler(Looper.getMainLooper()));
                listenerRegistered = true;
            }
            showButton();
        } catch (RuntimeException error) {
            failAndStop(R.string.overlay_error_show, error);
        }
        // Display/permission failures require a deliberate new start, not a restart loop.
        return START_NOT_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        refreshSafely();
    }

    @Override
    public void onDestroy() {
        failed = true;
        if (listenerRegistered) {
            try {
                displayManager.unregisterDisplayListener(displayListener);
            } catch (RuntimeException error) {
                reportFailure(R.string.overlay_error_listener, error);
            }
            listenerRegistered = false;
        }
        removeButton();
        overlayContext = null;
        ModeNotification.serviceStopped();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void showButton() {
        Display cover = displayManager.getDisplay(COVER_DISPLAY);
        if (cover == null || !cover.isValid()) throw new IllegalStateException("Cover display unavailable");
        if (!Settings.canDrawOverlays(this)) throw new SecurityException("Display over other apps is not allowed");
        // A window context follows its display configuration. Reuse it across status,
        // refresh-rate, density and rotation callbacks instead of allocating window tokens.
        if (overlayContext == null) overlayContext = createDisplayContext(cover)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        Context context = overlayContext;
        WindowManager nextWindowManager = context.getSystemService(WindowManager.class);
        if (nextWindowManager == null) throw new IllegalStateException("Cover window service unavailable");

        int size = dp(context, 52);
        // The helper returns display coordinates in the CURRENT rotation, already excluding
        // cutouts and system bars. Inset once more so the entire 52dp hitbox has an 8dp gap.
        Rect safe = new Rect(CoverSafeArea.displaySafeBounds(context, cover));
        safe.inset(dp(context, 8), dp(context, 8));
        if (safe.width() < size || safe.height() < size) {
            throw new IllegalStateException("No safe space for the cover button");
        }
        if (button != null && safe.equals(buttonSafeBounds) && windowParams.width == size
                && displayRotation == cover.getRotation()) return;

        int x = windowParams != null ? windowParams.x : safe.right - size;
        int y = windowParams != null ? windowParams.y : safe.top + dp(context, 120);
        // Remove the old window before changing display/configuration contexts.
        if (!removeButton()) throw new IllegalStateException("Previous cover button could not be removed");

        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0xCC2563EB);
        ImageView view = new ImageView(context);
        view.setImageResource(R.drawable.ic_screens);
        view.setBackground(circle);
        view.setPadding(size / 4, size / 4, size / 4, size / 4);
        view.setContentDescription(getString(R.string.app_name));
        view.setOnClickListener(clicked -> openPanel());

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        // Absolute full-display coordinates, independent of RTL or automatic inset fitting.
        // Permission to lay out in cutouts does NOT place the button there: safe clamps its
        // full rectangular touch area to the conservative cutout/system-bar-free region.
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.setFitInsetsTypes(0);
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        params.x = clamp(x, safe.left, safe.right - size);
        params.y = clamp(y, safe.top, safe.bottom - size);
        view.setOnTouchListener(new DragOrTap(params, ViewConfiguration.get(context).getScaledTouchSlop()));

        nextWindowManager.addView(view, params);
        windowManager = nextWindowManager;
        windowParams = params;
        buttonSafeBounds = safe;
        displayRotation = cover.getRotation();
        button = view;
        ModeNotification.buttonAvailability(true);
    }

    private void refreshSafely() {
        if (failed || !listenerRegistered) return;
        try {
            showButton();
        } catch (RuntimeException error) {
            failAndStop(R.string.overlay_error_update, error);
        }
    }

    private boolean removeButton() {
        View previous = button;
        WindowManager previousManager = windowManager;
        button = null;
        windowManager = null;
        windowParams = null;
        buttonSafeBounds = null;
        if (previous != null) ModeNotification.buttonAvailability(false);
        if (previous == null || previousManager == null) return true;
        try {
            previousManager.removeViewImmediate(previous);
            return true;
        } catch (RuntimeException error) {
            reportFailure(R.string.overlay_error_remove, error);
            return false;
        }
    }

    private void failAndStop(int message, RuntimeException error) {
        if (!failed) reportFailure(message, error);
        failed = true;
        removeButton();
        ModeNotification.showNotificationOnly(this, currentMode);
        stopSelf();
    }

    private void reportFailure(int message, RuntimeException error) {
        String text = getString(message);
        Log.e(TAG, text, error);
        try {
            Toast.makeText(this, text + "\n" + getString(R.string.overlay_error_suffix), Toast.LENGTH_LONG).show();
        } catch (RuntimeException toastError) {
            Log.e(TAG, "Cannot show error message", toastError);
        }
    }

    private void openPanel() {
        if (failed) return;
        try {
            Display cover = displayManager.getDisplay(COVER_DISPLAY);
            if (cover == null || !cover.isValid()) throw new IllegalStateException("Cover display unavailable");
            Intent intent = new Intent(this, CoverActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(COVER_DISPLAY);
            startActivity(intent, options.toBundle());
        } catch (RuntimeException error) {
            // Includes SecurityException and InvalidDisplayException; never launch on display 0
            // as a fallback, and do not automatically change device state or retry.
            failAndStop(R.string.overlay_error_open, error);
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Drag within the safe rectangle; a tap or accessibility click opens the panel. */
    private final class DragOrTap implements View.OnTouchListener {
        private final WindowManager.LayoutParams params;
        private final int touchSlop;
        private float downX;
        private float downY;
        private int startX;
        private int startY;
        private boolean dragging;

        DragOrTap(WindowManager.LayoutParams params, int touchSlop) {
            this.params = params;
            this.touchSlop = touchSlop;
        }

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            if (failed || view != button || params != windowParams || buttonSafeBounds == null) return true;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = params.x;
                    startY = params.y;
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downX;
                    float dy = event.getRawY() - downY;
                    if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) dragging = true;
                    if (dragging) {
                        params.x = clamp(startX + Math.round(dx), buttonSafeBounds.left,
                                buttonSafeBounds.right - params.width);
                        params.y = clamp(startY + Math.round(dy), buttonSafeBounds.top,
                                buttonSafeBounds.bottom - params.height);
                        try {
                            windowManager.updateViewLayout(view, params);
                        } catch (RuntimeException error) {
                            failAndStop(R.string.overlay_error_move, error);
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!dragging) view.performClick();
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
                default:
                    return true;
            }
        }
    }
}

