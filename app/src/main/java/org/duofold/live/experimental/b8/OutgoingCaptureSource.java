package org.duofold.live.experimental.b8;

import java.util.Arrays;

/** Read-only source discovery for one speculative screenshot; no power or task writes. */
public final class OutgoingCaptureSource {
 private static Object field(Object o,String name)throws Exception{return o.getClass().getField(name).get(o);}
 public static String key(Object root)throws Exception{
  if(root==null)throw new IllegalStateException("No focused source");
  Object config=field(root,"configuration"),window=field(config,"windowConfiguration");
  return field(root,"taskId")+":"+field(root,"userId")+":"+field(root,"displayId")+":"+field(root,"topActivity")
   +":"+Arrays.toString((int[])field(root,"childTaskIds"))+":"+window.getClass().getMethod("getActivityType").invoke(window)
   +":"+window.getClass().getMethod("getWindowingMode").invoke(window)+":"+field(config,"orientation")
   +":"+field(config,"densityDpi")+":"+field(config,"screenWidthDp")+":"+field(config,"screenHeightDp");
 }
 public static String currentKey()throws Exception{
  Class<?> api=Class.forName("android.app.IActivityTaskManager");
  Object manager=Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
  return key(api.getMethod("getFocusedRootTaskInfo").invoke(manager));
 }
 public final int task;public final boolean home,workspace;public final int[] tasks;public final String key;
 private OutgoingCaptureSource(LiveB8Task selected){task=selected.taskId();home=selected.isHome();workspace=selected.isWorkspace();tasks=selected.workspaceTasks();key=selected.sourceKey();}
 public static OutgoingCaptureSource read()throws Exception{return read(null);}
 /** As above, optionally require the focused task to fit this native physical primary. */
 public static OutgoingCaptureSource read(String nativePhysical)throws Exception{
  String pkg=LiveB8Task.focusedPackage();if(pkg==null)throw new IllegalStateException("No focused source");
  LiveB8Task selected=new LiveB8Task(null,pkg);selected.selectNativePrimary();
  if(nativePhysical!=null&&!selected.endpointLayout(nativePhysical).isEmpty())throw new IllegalStateException("Destination layout pending");
  OutgoingCaptureSource result=new OutgoingCaptureSource(selected);
  if(!result.key.equals(currentKey()))throw new IllegalStateException("Source changed during discovery");
  return result;
 }
}
