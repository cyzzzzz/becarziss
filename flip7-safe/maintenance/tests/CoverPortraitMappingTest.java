package io.github.rakinrkz.flipctl.flip7safe;

/** Post-target portrait correction: retain every old offset/axis calibration and deadband. */
public final class CoverPortraitMappingTest {
    private static int checks;
    public static void main(String[] args) {
        int[] correctedTargets = {2, 1, 0, 3};
        for (int target=0; target<4; target++) {
            require(CoverGeometry.stableSensorRotation(target*90,0,false,true)==correctedTargets[target],
                    "default correction swaps portrait only");
        }
        require(CoverGeometry.stableSensorRotation(-1,0,false,true)==-1,"unknown remains unknown");
        for(int offset=0;offset<360;offset+=90) {
            for(boolean reversed:new boolean[]{false,true}) {
                for(int angle=0;angle<360;angle++) {
                    int legacy=CoverGeometry.stableSensorRotation(angle,offset,reversed);
                    int disabled=CoverGeometry.stableSensorRotation(angle,offset,reversed,false);
                    int enabled=CoverGeometry.stableSensorRotation(angle,offset,reversed,true);
                    require(disabled==legacy,"disabled is exactly v1.1.0 mapping");
                    require(enabled==(legacy<0 ? -1 : correctedTargets[legacy]),
                            "post-target correction preserves calibrated horizontal values and deadband");
                }
            }
        }
        System.out.println("PASS: "+checks+" portrait correction assertions across all integer angles, offsets and sensor-axis choices.");
    }
    private static void require(boolean valid,String label) {
        checks++;
        if(!valid)throw new AssertionError(label);
    }
}
