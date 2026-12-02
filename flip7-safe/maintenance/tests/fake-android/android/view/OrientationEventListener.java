package android.view;
import android.app.Activity;
public abstract class OrientationEventListener {
 public static OrientationEventListener last; public static int active; public static int instances;
 private boolean enabled;
 public OrientationEventListener(Activity a,int delay){last=this;instances++;}
 public boolean canDetectOrientation(){return true;}
 public void enable(){if(!enabled){enabled=true;active++;}}
 public void disable(){if(enabled){enabled=false;active--;}}
 public void emit(int angle){if(enabled)onOrientationChanged(angle);}
 public abstract void onOrientationChanged(int orientation);
}