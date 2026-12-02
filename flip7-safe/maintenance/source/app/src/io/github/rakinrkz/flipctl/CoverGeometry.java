package io.github.rakinrkz.flipctl.flip7safe;

/** Pixel-edge geometry; independent of Android so rotation and exclusion can be tested on the host. */
final class CoverGeometry {
    private CoverGeometry() {}

    static final class Bounds {
        final int left;
        final int top;
        final int right;
        final int bottom;

        Bounds(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        int width() { return Math.max(0, right - left); }
        int height() { return Math.max(0, bottom - top); }
        long area() { return (long) width() * height(); }

        @Override public String toString() {
            return "[" + left + "," + top + "," + right + "," + bottom + "]";
        }
    }

    /** Surface rotation constants: 1 maps (x,y) to (y,naturalWidth-x), 2 is 180 degrees. */
    static Bounds rotateNaturalRect(Bounds box, int naturalWidth, int naturalHeight, int rotation) {
        if (naturalWidth <= 0 || naturalHeight <= 0 || rotation < 0 || rotation > 3) {
            throw new IllegalArgumentException("Invalid display size or rotation");
        }
        switch (rotation) {
            case 0: return new Bounds(box.left, box.top, box.right, box.bottom);
            case 1: return new Bounds(box.top, naturalWidth - box.right,
                    box.bottom, naturalWidth - box.left);
            case 2: return new Bounds(naturalWidth - box.right, naturalHeight - box.bottom,
                    naturalWidth - box.left, naturalHeight - box.top);
            default: return new Bounds(naturalHeight - box.bottom, box.left,
                    naturalHeight - box.top, box.right);
        }
    }

    /** Largest edge-aligned rectangular remainder; excludes the entire cutout bounding rectangle. */
    static Bounds safeBoundsForCutout(int width, int height, Bounds cutout) {
        if (width <= 0 || height <= 0) return new Bounds(0, 0, 0, 0);
        int left = Math.max(0, Math.min(width, cutout.left));
        int top = Math.max(0, Math.min(height, cutout.top));
        int right = Math.max(0, Math.min(width, cutout.right));
        int bottom = Math.max(0, Math.min(height, cutout.bottom));
        if (left >= right || top >= bottom) return new Bounds(0, 0, width, height);
        Bounds[] choices = {
                new Bounds(0, 0, width, top), new Bounds(0, bottom, width, height),
                new Bounds(0, 0, left, height), new Bounds(right, 0, width, height)
        };
        Bounds best = choices[0];
        for (Bounds choice : choices) if (choice.area() > best.area()) best = choice;
        return best;
    }

    static Bounds flip7Fallback(int width, int height, int rotation) {
        int naturalWidth = (rotation & 1) == 0 ? width : height;
        int naturalHeight = (rotation & 1) == 0 ? height : width;
        if (naturalWidth != 948 || naturalHeight != 1048) return null;
        return rotateNaturalRect(new Bounds(428, 839, 948, 1048),
                naturalWidth, naturalHeight, rotation);
    }

    static int normalizeDegrees(int degrees) {
        return (degrees % 360 + 360) % 360;
    }

    static int angularDistance(int first, int second) {
        int distance = Math.abs(normalizeDegrees(first) - normalizeDegrees(second));
        return Math.min(distance, 360 - distance);
    }

    /**
     * The rear-facing cover reverses the primary sensor's horizontal axis. The mounting offset
     * is user-adjustable; the default zero offset is NOT a device calibration result.
     * Return -1 in the 30-degree deadband around diagonal poses, preserving the previous target.
     */
    static int stableSensorRotation(int orientation, int offsetDegrees) {
        return stableSensorRotation(orientation, offsetDegrees, false);
    }

    static int stableSensorRotation(int orientation, int offsetDegrees, boolean reverseSensor) {
        return stableSensorRotation(orientation, offsetDegrees, reverseSensor, false);
    }

    static int stableSensorRotation(int orientation, int offsetDegrees, boolean reverseSensor,
            boolean reversePortrait) {
        if (orientation < 0) return -1;
        int angle = normalizeDegrees((reverseSensor ? -orientation : orientation) + offsetDegrees);
        int quarter = ((angle + 45) / 90) % 4;
        if (angularDistance(angle, quarter * 90) > 30) return -1;
        // Apply AFTER sensor-axis/offset calibration. Swap only the two portrait targets;
        // horizontal targets 1 and 3 and the original hysteresis boundaries remain unchanged.
        return reversePortrait ? (6 - quarter) % 4 : quarter;
    }

    /** Clockwise View rotation needed in the CURRENT display coordinate system. */
    static int contentRotation(int targetSurfaceRotation, int currentSurfaceRotation) {
        return (targetSurfaceRotation - currentSurfaceRotation + 4) % 4;
    }

    /** Unrotated child size; rotating its centre puts it exactly inside the safe rectangle. */
    static Bounds contentBounds(Bounds safe, int clockwiseQuarterTurns) {
        if (safe.area() == 0) return new Bounds(0, 0, 0, 0);
        int width = (clockwiseQuarterTurns & 1) == 0 ? safe.width() : safe.height();
        int height = (clockwiseQuarterTurns & 1) == 0 ? safe.height() : safe.width();
        // Layout plus a fractional translation in the View handles odd-pixel centre differences.
        return new Bounds(0, 0, width, height);
    }
}
