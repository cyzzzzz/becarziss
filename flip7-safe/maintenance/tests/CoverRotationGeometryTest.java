package io.github.rakinrkz.flipctl.flip7safe;

public final class CoverRotationGeometryTest {
    private static int checks;
    public static void main(String[] args) {
        int[] sensor = {0, 90, 180, 270};
        for (int offset = 0; offset < 360; offset += 90) {
            for (int i = 0; i < sensor.length; i++) {
                require(CoverGeometry.stableSensorRotation(sensor[i], offset) == (i + offset / 90) % 4,
                        "cardinal sensor / calibration mapping");
                require(CoverGeometry.stableSensorRotation(sensor[i], offset, true) == (4 - i + offset / 90) % 4,
                        "reversed sensor / calibration mapping");
            }
            require(CoverGeometry.stableSensorRotation(0, offset, true)
                    == CoverGeometry.stableSensorRotation(0, offset, false), "inversion preserves first portrait");
            require(CoverGeometry.stableSensorRotation(180, offset, true)
                    == CoverGeometry.stableSensorRotation(180, offset, false), "inversion preserves opposite portrait");
            require(CoverGeometry.stableSensorRotation(90, offset, true)
                    == CoverGeometry.stableSensorRotation(270, offset, false), "inversion swaps first landscape");
            require(CoverGeometry.stableSensorRotation(270, offset, true)
                    == CoverGeometry.stableSensorRotation(90, offset, false), "inversion swaps opposite landscape");
        }
        require(CoverGeometry.stableSensorRotation(-1, 0) == -1, "flat/unknown retains previous direction");
        require(CoverGeometry.stableSensorRotation(30, 0) == 0, "30 degree acquisition edge");
        require(CoverGeometry.stableSensorRotation(31, 0) == -1, "diagonal deadband starts");
        require(CoverGeometry.stableSensorRotation(59, 0) == -1, "deadband keeps previous target");
        require(CoverGeometry.stableSensorRotation(60, 0) == 1, "next cardinal requires 60 degrees");
        require(CoverGeometry.stableSensorRotation(359, 0) == 0, "wraparound is continuous");
        for (int display = 0; display < 4; display++) {
            int width = (display & 1) == 0 ? 948 : 1048;
            int height = (display & 1) == 0 ? 1048 : 948;
            CoverGeometry.Bounds cutout = CoverGeometry.flip7Fallback(width, height, display);
            CoverGeometry.Bounds fullSafe = CoverGeometry.safeBoundsForCutout(width, height, cutout);
            // Odd dp-rounded margins exercise half-pixel centres as well as all cutout sides.
            CoverGeometry.Bounds safe = new CoverGeometry.Bounds(fullSafe.left + 57, fullSafe.top + 38,
                    fullSafe.right - 58, fullSafe.bottom - 39);
            for (int target = 0; target < 4; target++) {
                int turn = CoverGeometry.contentRotation(target, display);
                require((display + turn) % 4 == target, "system rotation is not applied twice");
                CoverGeometry.Bounds child = CoverGeometry.contentBounds(safe, turn);
                require(child.area() == safe.area(), "landscape uses the whole safe rectangle without scaling");
                double radians = turn * Math.PI / 2;
                double cx = (safe.left + safe.right) / 2.0;
                double cy = (safe.top + safe.bottom) / 2.0;
                double minX=Double.POSITIVE_INFINITY, minY=Double.POSITIVE_INFINITY;
                double maxX=Double.NEGATIVE_INFINITY, maxY=Double.NEGATIVE_INFINITY;
                for (int corner = 0; corner < 4; corner++) {
                    double x = ((corner & 1) == 0 ? -1 : 1) * child.width() / 2.0;
                    double y = ((corner & 2) == 0 ? -1 : 1) * child.height() / 2.0;
                    double px = cx + x * Math.cos(radians) - y * Math.sin(radians);
                    double py = cy + x * Math.sin(radians) + y * Math.cos(radians);
                    minX=Math.min(minX,px); maxX=Math.max(maxX,px);
                    minY=Math.min(minY,py); maxY=Math.max(maxY,py);
                    require(px >= safe.left - 0.001 && px <= safe.right + 0.001
                            && py >= safe.top - 0.001 && py <= safe.bottom + 0.001,
                            "rotated content corner is in camera-safe area");
                }
                require(Math.abs(minX-safe.left)<0.001 && Math.abs(maxX-safe.right)<0.001
                        && Math.abs(minY-safe.top)<0.001 && Math.abs(maxY-safe.bottom)<0.001,
                        "rotation keeps exact safe boundary, including odd sizes");
                require(maxX <= cutout.left || minX >= cutout.right || maxY <= cutout.top || minY >= cutout.bottom,
                        "content never crosses captured camera rectangle");
            }
        }
        System.out.println("PASS: " + checks + " rotation/cutout geometry assertions. Host only; sensor pose not calibrated.");
    }
    private static void require(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }
}
