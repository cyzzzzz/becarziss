package io.github.rakinrkz.flipctl.flip7safe;
import android.app.Activity;
import android.os.Handler;
import android.view.OrientationEventListener;
public class CoverRotationControllerTest {
 static int target=-99,checks;
 public static void main(String[] args){
  AppSettings.portraitReversed=false; // Preserve the v1.1.0 compatibility/lifecycle regression.
  Activity a=new Activity();CoverRotationController c=new CoverRotationController(a,t->target=t);
  c.resume();ok(OrientationEventListener.active==0,"no sensor while display not visible");
  c.setDisplayVisible(true);ok(OrientationEventListener.active==1,"enable exactly one foreground sensor");
  OrientationEventListener.last.emit(0);Handler.advance(349);ok(target==-1,"no early commit");
  Handler.advance(1);ok(target==0,"commit stable pose at350ms");
  OrientationEventListener.last.emit(44);Handler.advance(500);ok(target==0&&Handler.pending()==0,"diagonal no oscillation");
  OrientationEventListener.last.emit(60);Handler.advance(200);OrientationEventListener.last.emit(0);
  Handler.advance(500);ok(target==0,"return to original pose cancels pending turn");
  OrientationEventListener.last.emit(90);Handler.advance(350);ok(target==1,"landscape commits");
  OrientationEventListener.last.emit(180);Handler.advance(300);OrientationEventListener.last.emit(-1);
  Handler.advance(500);ok(target==1,"flat pose cancels pending turn");
  OrientationEventListener.last.emit(180);c.pause();Handler.advance(500);
  ok(OrientationEventListener.active==0&&Handler.pending()==0&&target==1,"pause cancels sensor and debounce");
  int instances=OrientationEventListener.instances;c.resume();
  ok(OrientationEventListener.instances==instances+1&&OrientationEventListener.active==1,"resume uses fresh sensor reading");
  OrientationEventListener.last.emit(270);c.setDisplayVisible(false);Handler.advance(500);
  ok(OrientationEventListener.active==0&&target==-1,"displayOFF or invisible stops pending rotation");
  c.setDisplayVisible(true);ok(OrientationEventListener.active==1,"displayON restores sensor while resumed");
  AppSettings.mode="system";c.applySettings();ok(a.requested==-1&&target==-1&&OrientationEventListener.active==0,"system mode has no sensor override");
  String[] modes={"portrait","landscape","reverse_portrait","reverse_landscape"};
  int[] requested={1,0,9,8};
  for(int i=0;i<4;i++){AppSettings.mode=modes[i];c.applySettings();ok(target==i&&a.requested==requested[i]&&OrientationEventListener.active==0,"manual direction independent of sensor");}
  AppSettings.mode="auto";AppSettings.offset=180;AppSettings.reversed=true;c.applySettings();
  OrientationEventListener.last.emit(90);Handler.advance(350);ok(target==1,"offset and inversion are applied before settling");
  c.pause();c.pause();c.setDisplayVisible(false);ok(OrientationEventListener.active==0&&Handler.pending()==0,"repeat teardown safe and no timer loop");
  System.out.println("PASS: "+checks+" controller lifecycle/debounce assertions using fake Android only.");
 }
 static void ok(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
}