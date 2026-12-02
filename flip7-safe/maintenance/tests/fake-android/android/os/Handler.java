package android.os;
import java.util.*;
public class Handler {
 private static long now; private static final Map<Runnable,Long> tasks=new LinkedHashMap<>();
 public Handler(Looper l){}
 public void postDelayed(Runnable r,long delay){tasks.put(r,now+delay);}
 public void removeCallbacks(Runnable r){tasks.remove(r);}
 public static void advance(long delta){now+=delta; for(Runnable r:new ArrayList<>(tasks.keySet())) if(tasks.containsKey(r)&&tasks.get(r)<=now){tasks.remove(r);r.run();}}
 public static int pending(){return tasks.size();}
}