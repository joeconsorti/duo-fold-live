package org.duofold.live;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Deterministic delivery from WindowManager for the real power owner's host tests. */
public final class LiveV2WindowReadiness {
 static boolean drawn,defer;
 static String lastPhysical;
 static Runnable pending;
 static void reset(){drawn=true;defer=false;lastPhysical="";pending=null;}
 public static boolean request(String physical,BooleanSupplier current,Consumer<Boolean> done){
  if(!current.getAsBoolean()||pending!=null)return false;
  lastPhysical=physical;
  Runnable result=()->done.accept(drawn&&current.getAsBoolean());
  if(defer)pending=result;
  else result.run();
  return true;
 }
 static void deliver(){Runnable result=pending;pending=null;if(result!=null)result.run();}
}
