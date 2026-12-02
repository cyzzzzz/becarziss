package io.github.rakinrkz.flipctl.flip7safe;

/**
 * Independent orientation oracle. Distinguishes labelled corners, not only an unchanged bounding box.
 *
 * Display.getRotation describes CLOCKWISE rendering compensation:
 * https://developer.android.com/reference/android/view/Display#getRotation()
 * View.setRotation positive angles are CLOCKWISE:
 * https://developer.android.com/reference/android/view/View#setRotation(float)
 * AOSP's logical-to-physical matrix provides the oracle below (no production rotate helper):
 * https://android.googlesource.com/platform/prebuilts/fullsdk/sources/android-30/+/refs/heads/androidx-main-release/com/android/server/wm/utils/CoordinateTransforms.java
 *
 * This checks display/content conventions, not the handset's sensor-to-cover mounting offset.
 */
public final class CoverDirectionOracleTest {
    private static final int PHYSICAL_WIDTH = 948, PHYSICAL_HEIGHT = 1048;
    // Asymmetric physical safe rectangle and odd width exercise translations/half-pixel pivots.
    private static final double[][] PHYSICAL_CORNERS = {
        {57,38}, {890,38}, {890,800}, {57,800}
    };
    // In each target rendering orientation: the physical locations of child TL, TR, BR, BL.
    // These are literal clockwise corner permutations, independent of contentRotation's formula.
    private static final double[][][] EXPECTED = {
        {{57,38}, {890,38}, {890,800}, {57,800}},
        {{890,38}, {890,800}, {57,800}, {57,38}},
        {{890,800}, {57,800}, {57,38}, {890,38}},
        {{57,800}, {57,38}, {890,38}, {890,800}}
    };
    private static int checks;

    public static void main(String[] args) {
        int wrongSignFailures = 0;
        for (int display = 0; display < 4; display++) {
            double minX=Double.POSITIVE_INFINITY, minY=Double.POSITIVE_INFINITY;
            double maxX=Double.NEGATIVE_INFINITY, maxY=Double.NEGATIVE_INFINITY;
            for (double[] p : PHYSICAL_CORNERS) {
                double[] logical = physicalToLogical(display, p[0], p[1]);
                minX=Math.min(minX,logical[0]); maxX=Math.max(maxX,logical[0]);
                minY=Math.min(minY,logical[1]); maxY=Math.max(maxY,logical[1]);
            }
            CoverGeometry.Bounds safe = new CoverGeometry.Bounds((int)minX,(int)minY,(int)maxX,(int)maxY);
            for (int target = 0; target < 4; target++) {
                int turns = CoverGeometry.contentRotation(target, display);
                for (int corner = 0; corner < 4; corner++) {
                    double[] actual = hostCornerOnPhysicalDisplay(safe, turns, display, corner);
                    close(actual[0], EXPECTED[target][corner][0], "x", display, target, corner);
                    close(actual[1], EXPECTED[target][corner][1], "y", display, target, corner);
                    // Mutation check: this oracle must reject the tempting opposite-sign formula.
                    double[] wrong = hostCornerOnPhysicalDisplay(safe, (display-target+4)%4, display, corner);
                    if (Math.abs(wrong[0]-EXPECTED[target][corner][0])>0.001
                            || Math.abs(wrong[1]-EXPECTED[target][corner][1])>0.001) wrongSignFailures++;
                }
            }
        }
        checks++;
        if (wrongSignFailures != 32) throw new AssertionError("Oracle did not detect the wrong-sign mutation: " + wrongSignFailures);
        System.out.println("PASS: " + checks + " independent labelled-corner orientation assertions; opposite-sign mutation rejected at 32 corners.");
    }

    private static double[] hostCornerOnPhysicalDisplay(CoverGeometry.Bounds safe, int turns, int display, int corner) {
        CoverGeometry.Bounds child = CoverGeometry.contentBounds(safe, turns);
        double x = (corner == 0 || corner == 3 ? -1 : 1) * child.width()/2.0;
        double y = (corner < 2 ? -1 : 1) * child.height()/2.0;
        // View's documented clockwise rotation in x-right/y-down coordinates.
        double radians = turns * Math.PI / 2;
        double logicalX = (safe.left+safe.right)/2.0 + x*Math.cos(radians)-y*Math.sin(radians);
        double logicalY = (safe.top+safe.bottom)/2.0 + x*Math.sin(radians)+y*Math.cos(radians);
        return logicalToPhysical(display, logicalX, logicalY);
    }

    // AOSP CoordinateTransforms matrices, written as explicit point transforms.
    private static double[] logicalToPhysical(int rotation, double x, double y) {
        switch(rotation) {
            case 0: return new double[]{x,y};
            case 1: return new double[]{PHYSICAL_WIDTH-y,x};
            case 2: return new double[]{PHYSICAL_WIDTH-x,PHYSICAL_HEIGHT-y};
            case 3: return new double[]{y,PHYSICAL_HEIGHT-x};
            default: throw new AssertionError("rotation");
        }
    }
    private static double[] physicalToLogical(int rotation, double x, double y) {
        switch(rotation) {
            case 0: return new double[]{x,y};
            case 1: return new double[]{y,PHYSICAL_WIDTH-x};
            case 2: return new double[]{PHYSICAL_WIDTH-x,PHYSICAL_HEIGHT-y};
            case 3: return new double[]{PHYSICAL_HEIGHT-y,x};
            default: throw new AssertionError("rotation");
        }
    }
    private static void close(double actual,double expected,String axis,int display,int target,int corner) {
        checks++;
        if(Math.abs(actual-expected)>0.001) throw new AssertionError(axis+" at display="+display+", target="+target+", corner="+corner+": "+actual+" != "+expected);
    }
}
