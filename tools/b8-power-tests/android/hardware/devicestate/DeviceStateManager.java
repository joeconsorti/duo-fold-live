package android.hardware.devicestate;
import java.util.*;import java.util.concurrent.Executor;
public class DeviceStateManager {
 public static int current=3,base=3,cancels;public static DeviceStateRequest request;public static DeviceStateRequest.Callback callback;
 public static boolean rejectNextRequest,rejectNextCancel;
 public static Runnable afterRequest;
 public static class State {int id;String name;public State(int id,String name){this.id=id;this.name=name;}public int getIdentifier(){return id;}public String getName(){return name;}}
 public List<State> getSupportedDeviceStates(){return Arrays.asList(new State(4,"CONCURRENT_INNER_DEFAULT"),new State(5,"CONCURRENT_OUTER_DEFAULT"));}
 public void requestState(DeviceStateRequest r,Executor ex,DeviceStateRequest.Callback c){
  if(rejectNextRequest){rejectNextRequest=false;throw new IllegalStateException("request rejected");}
  request=r;callback=c;current=r.id;
  if(afterRequest!=null){Runnable work=afterRequest;afterRequest=null;work.run();}
 }
 public void cancelStateRequest(){
  if(rejectNextCancel){rejectNextCancel=false;throw new IllegalStateException("clear rejected");}
  cancels++;if(request!=null&&current==request.id)current=base;
 }
}
