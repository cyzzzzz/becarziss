package android.app;
public class Activity { public int requested=-1; public int requests;
 public int getRequestedOrientation(){return requested;}
 public void setRequestedOrientation(int value){requested=value;requests++;}
}