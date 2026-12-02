package io.github.rakinrkz.flipctl.flip7safe;

import android.content.Context;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.util.Log;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

/** Safe rectangles in the current display coordinate system. Never changes device settings. */
final class CoverSafeArea {
    private static final String TAG = "Flip7SafeArea";
    private CoverSafeArea() {}

    static boolean isCover(Display display) {
        return display != null && display.getDisplayId() == 1;
    }

    /**
     * Full-display pixels, already in the current rotation; no content margins are included.
     * An empty result means the geometry could not be obtained safely. The caller must not draw.
     */
    static Rect displaySafeBounds(Context context, Display display) {
        return displaySafeBounds(context, display, true);
    }

    private static Rect displaySafeBounds(Context context, Display display, boolean allowFallback) {
        Point size = new Point();
        int rotation;
        try {
            if (display == null || !display.isValid()) return new Rect();
            display.getRealSize(size);
            rotation = display.getRotation();
        } catch (RuntimeException e) {
            Log.w(TAG, "Display geometry is unavailable; do not draw", e);
            return new Rect();
        }
        if (size.x <= 0 || size.y <= 0) return new Rect();
        Rect safe = new Rect(0, 0, size.x, size.y);
        boolean hasCutout = false;
        // Display.getCutout() and WindowInsets already use display/window rotation. Do not rotate them.
        DisplayCutout displayCutout = null;
        try {
            displayCutout = display.getCutout();
        } catch (RuntimeException e) {
            Log.w(TAG, "Display cutout unavailable; checking window metrics and known device fallback", e);
        }
        hasCutout |= mergeCutout(safe, displayCutout, size.x, size.y);
        try {
            Context metricsContext = context;
            Display contextDisplay = context.getDisplay();
            if (contextDisplay == null || contextDisplay.getDisplayId() != display.getDisplayId()) {
                metricsContext = context.createDisplayContext(display)
                        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
            }
            WindowManager manager = metricsContext.getSystemService(WindowManager.class);
            WindowMetrics metrics = manager.getMaximumWindowMetrics();
            Rect bounds = metrics.getBounds();
            // Never apply small overlay-window dimensions or geometry from a different rotation.
            if (bounds.left == 0 && bounds.top == 0 && bounds.right == size.x && bounds.bottom == size.y) {
                WindowInsets insets = metrics.getWindowInsets();
                mergeInsets(safe, insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()),
                        size.x, size.y);
                hasCutout |= mergeCutout(safe, insets.getDisplayCutout(), size.x, size.y);
            }
        } catch (RuntimeException ignored) {
            // Some secondary-display contexts cannot supply maximum metrics; Display is still usable.
        }
        if (allowFallback && !hasCutout) {
            CoverGeometry.Bounds fallback = "SM-F7660".equals(Build.MODEL) && isCover(display)
                    ? CoverGeometry.flip7Fallback(size.x, size.y, rotation) : null;
            if (fallback == null) {
                Log.w(TAG, "No system cutout and no verified device fallback; do not draw");
                return new Rect();
            }
            mergeBoundingRect(safe, new Rect(fallback.left, fallback.top,
                    fallback.right, fallback.bottom), size.x, size.y);
        }
        return safe;
    }

    /**
     * Apply safe edges plus 24dp horizontal / 16dp vertical margins to a full-window scroll viewport.
     * The viewport remains fixed; its child content scrolls only inside this safe area.
     */
    static void applyToContent(View root, WindowInsets insets) {
        Rect safe = contentSafeBounds(root, insets);
        if (safe.isEmpty()) {
            root.setVisibility(View.INVISIBLE);
            return;
        }
        root.setPadding(safe.left, safe.top, root.getWidth() - safe.right,
                root.getHeight() - safe.bottom);
        root.setVisibility(View.VISIBLE);
    }

    /** Safe content rectangle in the UNROTATED host View, including dp margins. */
    static Rect contentSafeBounds(View root, WindowInsets insets) {
        try {
            return availableContentBounds(root, insets);
        } catch (RuntimeException e) {
            Log.w(TAG, "Safe content geometry failed; cover content remains hidden", e);
            return new Rect();
        }
    }

    private static Rect availableContentBounds(View root, WindowInsets insets) {
        Display display = root.getDisplay();
        if (!isCover(display)) return new Rect();
        if (root.getWidth() <= 0 || root.getHeight() <= 0) {
            return new Rect();
        }
        int[] windowLocation = new int[2];
        root.getLocationInWindow(windowLocation);
        boolean atWindowOrigin = windowLocation[0] == 0 && windowLocation[1] == 0;
        // Window cutout coordinates cannot be treated as local view coordinates away from (0,0).
        // For a moved viewport, use only the full-display safe rectangle translated below.
        DisplayCutout windowCutout = insets != null && atWindowOrigin ? insets.getDisplayCutout() : null;
        // A valid window cutout takes precedence over the device-specific fallback too.
        Rect safe = displaySafeBounds(root.getContext(), display, !hasCutout(windowCutout));
        if (safe.isEmpty()) {
            Log.w(TAG, "No usable safe rectangle; cover content remains hidden");
            return new Rect();
        }
        int[] location = new int[2];
        root.getLocationOnScreen(location);
        int left = Math.max(0, safe.left - location[0]);
        int top = Math.max(0, safe.top - location[1]);
        int right = Math.max(0, location[0] + root.getWidth() - safe.right);
        int bottom = Math.max(0, location[1] + root.getHeight() - safe.bottom);
        if (insets != null && atWindowOrigin) {
            Rect windowSafe = new Rect(0, 0, root.getWidth(), root.getHeight());
            mergeCutout(windowSafe, windowCutout, root.getWidth(), root.getHeight());
            Insets windowEdges = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            left = Math.max(left, Math.max(windowEdges.left, windowSafe.left));
            top = Math.max(top, Math.max(windowEdges.top, windowSafe.top));
            right = Math.max(right, Math.max(windowEdges.right, root.getWidth() - windowSafe.right));
            bottom = Math.max(bottom, Math.max(windowEdges.bottom, root.getHeight() - windowSafe.bottom));
        }
        float density = root.getResources().getDisplayMetrics().density;
        int horizontal = Math.round(24 * density);
        int vertical = Math.round(16 * density);
        left += horizontal;
        top += vertical;
        right += horizontal;
        bottom += vertical;
        int minimum = Math.round(48 * density);
        if (root.getWidth() - left - right < minimum || root.getHeight() - top - bottom < minimum) {
            Log.w(TAG, "Safe content area is smaller than a 48dp control; cover content remains hidden");
            return new Rect();
        }
        return new Rect(left, top, root.getWidth() - right, root.getHeight() - bottom);
    }

    private static void mergeInsets(Rect safe, Insets insets, int width, int height) {
        intersect(safe, new Rect(Math.min(width, insets.left), Math.min(height, insets.top),
                Math.max(0, width - insets.right), Math.max(0, height - insets.bottom)));
    }

    private static boolean mergeCutout(Rect safe, DisplayCutout cutout, int width, int height) {
        if (cutout == null) return false;
        mergeInsets(safe, cutout.getWaterfallInsets(), width, height);
        Insets edges = Insets.of(cutout.getSafeInsetLeft(), cutout.getSafeInsetTop(),
                cutout.getSafeInsetRight(), cutout.getSafeInsetBottom());
        boolean edgePresent = edges.left > 0 || edges.top > 0 || edges.right > 0 || edges.bottom > 0;
        if (edgePresent) mergeInsets(safe, edges, width, height);
        boolean boxPresent = false;
        // A real cutout may expose its rectangle but no safe-inset values on a vendor display.
        for (Rect box : cutout.getBoundingRects()) {
            if (!box.isEmpty()) {
                boxPresent = true;
                if (!edgePresent) mergeBoundingRect(safe, box, width, height);
            }
        }
        return edgePresent || boxPresent;
    }

    private static boolean hasCutout(DisplayCutout cutout) {
        if (cutout == null) return false;
        if (cutout.getSafeInsetLeft() > 0 || cutout.getSafeInsetTop() > 0
                || cutout.getSafeInsetRight() > 0 || cutout.getSafeInsetBottom() > 0) return true;
        for (Rect box : cutout.getBoundingRects()) if (!box.isEmpty()) return true;
        return false;
    }

    private static void mergeBoundingRect(Rect safe, Rect cutout, int width, int height) {
        CoverGeometry.Bounds remainder = CoverGeometry.safeBoundsForCutout(width, height,
                new CoverGeometry.Bounds(cutout.left, cutout.top, cutout.right, cutout.bottom));
        intersect(safe, new Rect(remainder.left, remainder.top, remainder.right, remainder.bottom));
    }

    private static void intersect(Rect safe, Rect candidate) {
        if (!safe.intersect(candidate)) safe.setEmpty();
    }
}
