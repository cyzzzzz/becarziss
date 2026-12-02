package io.github.rakinrkz.flipctl.flip7safe;
import android.app.Activity;
import android.os.Handler;
import android.view.OrientationEventListener;
public final class CoverPortraitControllerTest {
 private static int target=-99,checks;
 public static void main(String[] args) {
  Activity activity=new Activity();
  CoverRotationController controller=new CoverRotationController(activity,value->target=value);
  controller.setDisplayVisible(true);
  controller.resume();
  int[] expected={2,1,0,3};
  for(int angle=0;angle<360;angle+=90) {
   OrientationEventListener.last.emit(angle);Handler.advance(350);
   check(target==expected[angle/90],"auto defaults to portrait correction");
  }
  AppSettings.portraitReversed=false;controller.applySettings();
  for(int angle=0;angle<360;angle+=90) {
   OrientationEventListener.last.emit(angle);Handler.advance(350);
   check(target==angle/90,"turning correction off restores v1.1.0 auto mapping");
  }
  String[] manual={"portrait","landscape","reverse_portrait","reverse_landscape"};
  for(boolean correction:new boolean[]{false,true}) {
   AppSettings.portraitReversed=correction;
   for(int index=0;index<manual.length;index++) {
    AppSettings.mode=manual[index];controller.applySettings();
    check(target==index&&OrientationEventListener.active==0,"manual target ignores automatic portrait correction");
   }
   AppSettings.mode="system";controller.applySettings();
   check(target==-1&&OrientationEventListener.active==0,"system mode ignores automatic portrait correction");
  }
  AppSettings.mode="auto";AppSettings.offset=90;AppSettings.reversed=true;controller.applySettings();
  OrientationEventListener.last.emit(90);Handler.advance(350);
  check(target==2,"axis and offset calibration happen before portrait correction");
  OrientationEventListener.last.emit(45);Handler.advance(1000);
  check(target==2,"diagonal does not trigger a corrected direction");
  controller.pause();
  check(OrientationEventListener.active==0&&Handler.pending()==0,"corrected mode retains lifecycle cleanup");
  System.out.println("PASS: "+checks+" portrait controller assertions; manual/system settings remain unchanged.");
 }
 private static void check(boolean valid,String label){checks++;if(!valid)throw new AssertionError(label);}
}
