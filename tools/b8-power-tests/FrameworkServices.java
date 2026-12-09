package org.duofold.live.experimental.b8;
final class FrameworkServices {static Object service(String name,String type){if(name.equals("power"))return new android.os.IPowerManager();if(name.equals("window"))return new android.view.IWindowManager();return name.equals("display")?new android.hardware.display.IDisplayManager():new android.hardware.devicestate.IDeviceStateManager();}}
