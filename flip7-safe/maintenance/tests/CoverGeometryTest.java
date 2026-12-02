package io.github.rakinrkz.flipctl.flip7safe;

/** Host-only regression checks of the captured Flip7 cutout and all Surface rotations. */
public final class CoverGeometryTest {
    private static int checks;

    public static void main(String[] args) {
        int[][] expectedCutouts = {
                {428, 839, 948, 1048}, {839, 0, 1048, 520},
                {0, 0, 520, 209}, {0, 428, 209, 948}
        };
        int[][] expectedSafe = {
                {0, 0, 948, 839}, {0, 0, 839, 948},
                {0, 209, 948, 1048}, {209, 0, 1048, 948}
        };
        for (int rotation = 0; rotation < 4; rotation++) {
            int width = (rotation & 1) == 0 ? 948 : 1048;
            int height = (rotation & 1) == 0 ? 1048 : 948;
            CoverGeometry.Bounds cutout = CoverGeometry.flip7Fallback(width, height, rotation);
            equal("rotation " + rotation + " cutout", cutout, expectedCutouts[rotation]);
            CoverGeometry.Bounds safe = CoverGeometry.safeBoundsForCutout(width, height, cutout);
            equal("rotation " + rotation + " safe", safe, expectedSafe[rotation]);
            require(safe.left >= 0 && safe.top >= 0 && safe.right <= width && safe.bottom <= height,
                    "safe rectangle stays within display");
            require(!intersects(safe, cutout), "safe rectangle excludes camera rectangle");
            require(safe.area() == 948L * 839, "safe area is rotation-invariant");
            CoverGeometry.Bounds roundTrip = CoverGeometry.rotateNaturalRect(cutout, width, height,
                    (4 - rotation) % 4);
            equal("inverse rotation " + rotation, roundTrip, expectedCutouts[0]);
        }
        require(CoverGeometry.flip7Fallback(1080, 2520, 0) == null, "no fallback on inner screen size");
        require(CoverGeometry.flip7Fallback(948, 1048, 1) == null, "no fallback on mismatched rotation size");
        equal("empty cutout", CoverGeometry.safeBoundsForCutout(948, 1048,
                new CoverGeometry.Bounds(0, 0, 0, 0)), new int[] {0, 0, 948, 1048});
        equal("offscreen cutout", CoverGeometry.safeBoundsForCutout(948, 1048,
                new CoverGeometry.Bounds(1000, 1100, 1200, 1300)), new int[] {0, 0, 948, 1048});
        equal("clipped bottom cutout", CoverGeometry.safeBoundsForCutout(948, 1048,
                new CoverGeometry.Bounds(428, 839, 1000, 1100)), expectedSafe[0]);
        require(CoverGeometry.safeBoundsForCutout(0, 0,
                new CoverGeometry.Bounds(0, 0, 0, 0)).area() == 0, "invalid size is empty");
        boolean rejected = false;
        try { CoverGeometry.rotateNaturalRect(new CoverGeometry.Bounds(0, 0, 1, 1), 948, 1048, 4); }
        catch (IllegalArgumentException expected) { rejected = true; }
        require(rejected, "invalid rotation is rejected");
        System.out.println("PASS: " + checks + " host geometry checks; no device commands were run.");
    }

    private static void equal(String name, CoverGeometry.Bounds actual, int[] expected) {
        require(actual != null && actual.left == expected[0] && actual.top == expected[1]
                && actual.right == expected[2] && actual.bottom == expected[3], name + ": " + actual);
    }

    private static boolean intersects(CoverGeometry.Bounds a, CoverGeometry.Bounds b) {
        return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
    }

    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
