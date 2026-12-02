package io.github.rakinrkz.flipctl.flip7safe;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;

/** The complete control panel in its own cover task, with app-local rotation and cutout safety. */
public class CoverActivity extends MainActivity {
    private SafeRotatingHost viewport;
    private TextClock clock;
    private WindowInsets lastInsets;
    private int insetsRotation = -1;
    private int observedRotation = -1;
    private int targetRotation = -1;
    private boolean hidStatusBar;
    private DisplayManager displayManager;
    private CoverRotationController rotationController;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferencesListener =
            (preferences, key) -> {
                if (rotationController != null && ("rotation".equals(key)
                        || "rotation_offset".equals(key)
                        || "rotation_sensor_reversed".equals(key)
                        || "rotation_portrait_reversed".equals(key))) rotationController.applySettings();
                if (clock != null) clock.setVisibility(AppSettings.clockEnabled(this) ? View.VISIBLE : View.GONE);
                updateOwnStatusBar();
            };
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) { onDisplayChanged(displayId); }
        @Override public void onDisplayRemoved(int displayId) {
            if (displayId == 1) {
                invalidateGeometry();
                if (rotationController != null) rotationController.setDisplayVisible(false);
            }
        }
        @Override public void onDisplayChanged(int displayId) {
            Display display = getDisplay();
            if (display != null && display.getDisplayId() == displayId) updateRotationVisibility();
            if (display != null && display.getDisplayId() == displayId
                    && display.getRotation() != observedRotation) {
                observedRotation = display.getRotation();
                requestFreshGeometry();
            }
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true);
        Display display = getDisplay();
        observedRotation = display == null ? -1 : display.getRotation();
        displayManager = getSystemService(DisplayManager.class);
        displayManager.registerDisplayListener(displayListener, new Handler(Looper.getMainLooper()));
        if (CoverSafeArea.isCover(display)) {
            rotationController = new CoverRotationController(this, target -> {
                targetRotation = target;
                if (viewport != null) viewport.relayoutSafely();
            });
            updateRotationVisibility();
        }
    }

    @Override protected void configureWindow() {
        if (!CoverSafeArea.isCover(getDisplay())) return;
        getWindow().setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams attributes = getWindow().getAttributes();
        attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setAttributes(attributes);
    }

    @Override protected void addHeader(LinearLayout root) {
        if (CoverSafeArea.isCover(getDisplay())) {
            clock = new TextClock(this);
            clock.setFormat12Hour("h:mm a");
            clock.setFormat24Hour("HH:mm");
            clock.setTextSize(36);
            clock.setTextColor(UiStyle.text(this));
            clock.setGravity(Gravity.CENTER_HORIZONTAL);
            clock.setPadding(0, 0, 0, dp(12));
            clock.setVisibility(AppSettings.clockEnabled(this) ? View.VISIBLE : View.GONE);
            root.addView(clock, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        super.addHeader(root);
    }

    @Override protected void showContent(LinearLayout root) {
        if (!CoverSafeArea.isCover(getDisplay())) {
            super.showContent(root);
            return;
        }
        root.setPadding(0, 0, 0, 0);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(true);
        scroll.setBackgroundColor(UiStyle.background(this));
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        viewport = new SafeRotatingHost(scroll);
        viewport.setOnApplyWindowInsetsListener((view, insets) -> {
            lastInsets = insets;
            Display display = view.getDisplay();
            insetsRotation = display == null ? -1 : display.getRotation();
            viewport.relayoutSafely();
            return insets;
        });
        setContentView(viewport);
        viewport.post(() -> {
            viewport.requestApplyInsets();
            updateOwnStatusBar();
        });
    }

    @Override protected void onResume() {
        super.onResume();
        AppSettings.getPrefs(this).registerOnSharedPreferenceChangeListener(preferencesListener);
        updateRotationVisibility();
        if (rotationController != null) rotationController.resume();
        if (clock != null) clock.setVisibility(AppSettings.clockEnabled(this) ? View.VISIBLE : View.GONE);
        requestFreshGeometry();
        updateOwnStatusBar();
    }

    @Override protected void onPause() {
        if (rotationController != null) rotationController.pause();
        AppSettings.getPrefs(this).unregisterOnSharedPreferenceChangeListener(preferencesListener);
        super.onPause();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        configureWindow();
        requestFreshGeometry();
        updateOwnStatusBar();
    }

    private void invalidateGeometry() {
        lastInsets = null;
        insetsRotation = -1;
        if (viewport != null) viewport.setVisibility(View.INVISIBLE);
    }

    private void requestFreshGeometry() {
        if (viewport == null) return;
        // A 180-degree change keeps the size; old insets must never draw on the new camera edge.
        invalidateGeometry();
        viewport.requestApplyInsets();
        viewport.post(viewport::requestApplyInsets);
    }

    private boolean hasFreshGeometry() {
        Display display = viewport == null ? null : viewport.getDisplay();
        return lastInsets != null && display != null && insetsRotation == display.getRotation();
    }

    private void updateRotationVisibility() {
        if (rotationController == null) return;
        Display display = getDisplay();
        rotationController.setDisplayVisible(display != null && display.isValid()
                && display.getState() == Display.STATE_ON && viewport != null
                && viewport.getWindowVisibility() == View.VISIBLE);
    }

    @Override protected void onDestroy() {
        if (rotationController != null) rotationController.pause();
        if (displayManager != null) {
            displayManager.unregisterDisplayListener(displayListener);
            displayManager = null;
        }
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) updateOwnStatusBar();
    }

    private void updateOwnStatusBar() {
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller == null) return;
        if (CoverSafeArea.isCover(getDisplay()) && AppSettings.immersiveEnabled(this)) {
            controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsets.Type.statusBars());
            hidStatusBar = true;
        } else if (hidStatusBar) {
            controller.show(WindowInsets.Type.statusBars());
            hidStatusBar = false;
        }
    }

    @Override boolean finishAfter(String mode) { return mode.equals("main"); }

    /**
     * The host never rotates. Cutout/window coordinates therefore stay meaningful. Only the
     * child is rotated, measured with exchanged dimensions for 90/270, and clipped to safeBounds.
     * Android's View transform also maps touch coordinates back into the child's scroll axes.
     */
    private final class SafeRotatingHost extends ViewGroup {
        private final ScrollView content;
        private final Rect safeBounds = new Rect();

        SafeRotatingHost(ScrollView content) {
            super(CoverActivity.this);
            this.content = content;
            setVisibility(View.INVISIBLE);
            setClipChildren(true);
            setBackgroundColor(UiStyle.background(CoverActivity.this));
            addView(content);
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            updateRotationVisibility();
        }

        void relayoutSafely() {
            setVisibility(View.INVISIBLE);
            content.cancelPendingInputEvents();
            requestLayout();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
            // Final measurement follows the current window position in onLayout, so translated
            // or letterboxed windows cannot reuse a safe rectangle from their previous origin.
            content.measure(MeasureSpec.makeMeasureSpec(content.getWidth(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(content.getHeight(), MeasureSpec.EXACTLY));
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            if (!hasFreshGeometry()) {
                setVisibility(View.INVISIBLE);
                return;
            }
            Rect safe = CoverSafeArea.contentSafeBounds(this, lastInsets);
            if (safe.isEmpty()) {
                safeBounds.setEmpty();
                setVisibility(View.INVISIBLE);
                return;
            }
            int displayRotation = getDisplay().getRotation();
            int turns = targetRotation < 0 ? 0
                    : CoverGeometry.contentRotation(targetRotation, displayRotation);
            CoverGeometry.Bounds child = CoverGeometry.contentBounds(
                    new CoverGeometry.Bounds(safe.left, safe.top, safe.right, safe.bottom), turns);
            int width = child.width();
            int height = child.height();
            content.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            content.layout(0, 0, width, height);
            content.setPivotX(width / 2f);
            content.setPivotY(height / 2f);
            content.setTranslationX(safe.exactCenterX() - width / 2f);
            content.setTranslationY(safe.exactCenterY() - height / 2f);
            content.setRotation(turns * 90f);
            safeBounds.set(safe);
            setVisibility(View.VISIBLE);
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            // Display callbacks and drawing can race; an extra check prevents one stale frame.
            if (!hasFreshGeometry() || safeBounds.isEmpty()) return;
            int saved = canvas.save();
            canvas.clipRect(safeBounds);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(saved);
        }
    }
}
