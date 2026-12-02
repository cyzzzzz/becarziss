package io.github.rakinrkz.flipctl.flip7safe;
import android.app.Activity;
class AppSettings {static String mode="auto";static int offset;static boolean reversed;static boolean portraitReversed=true;
 static String rotation(Activity a){return mode;} static int rotationOffset(Activity a){return offset;}
 static boolean rotationSensorReversed(Activity a){return reversed;}
 static boolean rotationPortraitReversed(Activity a){return portraitReversed;}
}