package android.hardware.devicestate;
public class IDeviceStateManager {
 public static class Stub {public static IDeviceStateManager asInterface(android.os.IBinder token){return new IDeviceStateManager();}}
 public static class Info {public DeviceStateManager.State baseState=new DeviceStateManager.State(DeviceStateManager.base,""),currentState=new DeviceStateManager.State(DeviceStateManager.current,"");}
 public Info getDeviceStateInfo(){return new Info();}
}
