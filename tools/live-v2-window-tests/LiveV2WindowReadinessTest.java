package org.duofold.live;

import android.app.ActivityTaskManager;
import android.app.IActivityTaskManager;
import android.content.ComponentName;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Use the production selection, native layout, window guards and asynchronous observer. */
public class LiveV2WindowReadinessTest {
 private static int checks;
 private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
 private static String window(int task,int display){
  return "Window #"+task+" application\n mDisplayId="+display+" taskId="+task+
    " mHasSurface=true isOnScreen=true isReadyForDisplay()=true mDrawState=HAS_DRAWN\n";
 }
 private static IActivityTaskManager foreground(int type){
  IActivityTaskManager m=ActivityTaskManager.manager=new IActivityTaskManager();
  m.focused=new IActivityTaskManager.Info(10,0,"foreground",type);m.roots.add(m.focused);
  EndpointWindowTrace.windows=window(10,0);EndpointWindowTrace.duringDump=null;
  return m;
 }
 private static boolean ready(String display)throws Exception{
  CompletableFuture<Boolean> reply=new CompletableFuture<>();
  if(!LiveV2WindowReadiness.request(display,()->true,reply::complete))throw new AssertionError("observer busy");
  return reply.get(2,TimeUnit.SECONDS);
 }
 public static void main(String[] args)throws Exception{
  IActivityTaskManager app=foreground(1);
  check(ready("cover"),"drawn application in its physical cover layout");
  check(!ready("inner"),"wrong physical destination");
  app.focused.layout(2448,1848);check(!ready("cover"),"centered inner layout cannot release the cover");
  app.focused.layout(1248,1972);app.focused.configuration.windowConfiguration.rotation=1;
  check(!ready("cover"),"rotation mismatch");app.focused.configuration.windowConfiguration.rotation=0;
  EndpointWindowTrace.windows=window(10,0)+window(20,0);
  check(!ready("cover"),"competing task");EndpointWindowTrace.windows=window(10,1);
  check(!ready("cover"),"draw on D1");
  EndpointWindowTrace.windows=window(10,0).replace("HAS_DRAWN","DRAW_PENDING");
  check(!ready("cover"),"app still drawing");
  EndpointWindowTrace.windows=window(10,0)+" mAttrs=type=APPLICATION_STARTING\n";
  check(!ready("cover"),"starting surface");
  EndpointWindowTrace.windows=window(10,0);
  EndpointWindowTrace.duringDump=()->app.focused.topActivity=new ComponentName("foreground","Replacement");
  check(!ready("cover"),"foreground activity changed across the window dump");
  check(app.moves==0&&app.focuses==0,"native app kept its placement and focus");

  IActivityTaskManager home=foreground(2);home.omitHomeFromTasks=true;
  check(ready("cover"),"focused Home with native cover bounds");
  EndpointWindowTrace.windows=window(10,0)+" mShownAlpha=0.1\n";
  check(!ready("cover"),"faded Home window");
  EndpointWindowTrace.windows=window(10,0)+" mAnimatingExit=true\n";
  check(!ready("cover"),"launcher exiting");

  IActivityTaskManager split=foreground(0);
  split.focused.childTaskIds=new int[]{11,12};
  for(int id:split.focused.childTaskIds){
   IActivityTaskManager.Info pane=new IActivityTaskManager.Info(id,0,"pane."+id,1);
   pane.parentTaskId=10;pane.configuration.windowConfiguration.mode=6;pane.layout(600,900);split.roots.add(pane);
  }
  EndpointWindowTrace.windows=window(11,0)+window(12,0);
  check(ready("cover"),"both visible panes drawn");
  EndpointWindowTrace.windows=window(11,0);check(!ready("cover"),"missing second pane");
  check(split.moves==0&&split.focuses==0,"workspace remains native");

  foreground(1);CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);
  EndpointWindowTrace.duringDump=()->{
   started.countDown();
   try{if(!release.await(2,TimeUnit.SECONDS))throw new AssertionError("observer never released");}
   catch(InterruptedException e){throw new AssertionError(e);}
  };
  AtomicBoolean current=new AtomicBoolean(true);
  CompletableFuture<Boolean> completion=new CompletableFuture<>();
  check(LiveV2WindowReadiness.request("cover",current::get,completion::complete),"launch slow observer");
  check(started.await(2,TimeUnit.SECONDS),"dump runs off caller thread");
  check(!LiveV2WindowReadiness.request("cover",()->true,x->{}),"blocked observer cannot accumulate queued inspections");
  current.set(false);release.countDown();
  check(!completion.get(2,TimeUnit.SECONDS),"owner expired during inspection");
  check(!LiveV2WindowReadiness.request("cover",()->false,x->{}),"expired return does no work");
  System.out.println("LiveV2WindowReadinessTest: "+checks+" native layout, window and ownership checks passed");
 }
}

final class EndpointWindowTrace {
 static String windows;
 static Runnable duringDump;
 static String dump(){if(duringDump!=null)duringDump.run();return windows;}
}
