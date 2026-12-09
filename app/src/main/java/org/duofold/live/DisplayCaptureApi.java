package org.duofold.live;
import java.lang.reflect.*;
import java.util.function.*;
/** Capture the real display through WindowManager, preserving explicit layer exclusions. */
final class DisplayCaptureApi {
 final String name;final Class<?> builder;final Constructor<?> constructor,listenerConstructor;final Method capture,build;
 private final Method crop,scale,exclusions;
 final boolean statusCallback;
 Object argsBuilder(Object sourceCrop,float frameScale,Object[] excluded)throws ReflectiveOperationException{
  Object args=constructor.newInstance();
  crop.invoke(args,sourceCrop);
  scale.invoke(args,frameScale);
  exclusions.invoke(args,(Object)excluded);
  return args;
 }
 void restrictOwner(Object argsBuilder,long uid)throws ReflectiveOperationException{
  if(uid<0)throw new IllegalArgumentException("A verified app owner is required");
  // Fail closed if firmware lacks filtering. Never silently return wallpaper
  // from an unfiltered display as a selected-app image.
  builder.getMethod("setUid",long.class).invoke(argsBuilder,uid);
 }
 private DisplayCaptureApi(String n,Class<?> b,Constructor<?> c,Constructor<?> l,Method m,boolean status,Class<?> rect,Class<?> surfaces)throws NoSuchMethodException{
  crop=b.getMethod("setSourceCrop",rect);scale=b.getMethod("setFrameScale",float.class);
  exclusions=b.getMethod("setExcludeLayers",surfaces);build=b.getMethod("build");
  name=n;builder=b;constructor=c;listenerConstructor=l;capture=m;statusCallback=status;}
 static DisplayCaptureApi resolve(CaptureApi.Lookup lookup,Class<?> wm,Class<?> rect,Class<?> surfaces)throws ReflectiveOperationException{
  StringBuilder errors=new StringBuilder();
  for(String name:CaptureApi.FAMILIES){
   try{
    Class<?> args=lookup.load(name+"$CaptureArgs"),b=lookup.load(name+"$CaptureArgs$Builder"),listener=lookup.load(name+"$ScreenCaptureListener");
    Constructor<?> c=b.getConstructor();
    Constructor<?> l;boolean status;
    try{l=listener.getConstructor(ObjIntConsumer.class);status=true;}catch(NoSuchMethodException e){l=listener.getConstructor(Consumer.class);status=false;}
    return new DisplayCaptureApi(name,b,c,l,wm.getMethod("captureDisplay",int.class,args,listener),status,rect,surfaces);
   }catch(ClassNotFoundException|NoSuchMethodException e){errors.append(name).append(": ").append(e).append("; ");}
  }
  throw new ClassNotFoundException("No compatible WindowManager capture API: "+errors);
 }
}
