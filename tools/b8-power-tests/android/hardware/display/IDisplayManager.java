package android.hardware.display;
import android.os.IBinder;import java.util.*;
public class IDisplayManager {
 public static class Call {public IBinder token;public int state,id,timeout;Call(IBinder t,int s,int i,int m){token=t;state=s;id=i;timeout=m;}}
 public static List<Call> calls=new ArrayList<>();public static boolean rejectClear,rejectSecondOn,swap,duplicate,staleRoles;public static int primaryRotation=0,primaryCommitted=2,secondaryCommitted=2;
 public static Runnable afterFirstOn,afterNextOn,afterSecondaryRead;
 public static int primaryState=2,secondaryState=2,primaryWidthDelta;
 public void setDisplayStateOverrideWithDisplayId(IBinder token,int state,int id,int timeout){calls.add(new Call(token,state,id,timeout));if(state==2&&afterNextOn!=null){Runnable hook=afterNextOn;afterNextOn=null;hook.run();}if(id==0&&state==2&&afterFirstOn!=null){Runnable hook=afterFirstOn;afterFirstOn=null;hook.run();}if(rejectSecondOn&&id==1&&state==2)throw new IllegalStateException("second panel rejected");if(rejectClear&&state==0)throw new IllegalStateException("cleanup pending");}
 public static class Info {
  public String uniqueId;
  public int logicalWidth,logicalHeight,rotation,state=2,committedState=2;
  Info(int id){
   boolean innerGeometry=swap?id==1:id==0;
   boolean innerId=staleRoles?!innerGeometry:innerGeometry;
   uniqueId=innerId||duplicate?"local:101":"local:202";
   logicalWidth=innerGeometry?2448:1248;logicalHeight=innerGeometry?1848:1972;
   if(id==0)logicalWidth+=primaryWidthDelta;
   rotation=id==0?primaryRotation:0;state=id==0?primaryState:secondaryState;committedState=id==0?primaryCommitted:secondaryCommitted;
  }
 }
 public Info getDisplayInfo(int id){
  Info snapshot=new Info(id);
  if(id==1&&afterSecondaryRead!=null){Runnable hook=afterSecondaryRead;afterSecondaryRead=null;hook.run();}
  return snapshot;
 }
}
