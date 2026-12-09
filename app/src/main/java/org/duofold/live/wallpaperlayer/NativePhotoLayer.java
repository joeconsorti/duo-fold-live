package org.duofold.live.wallpaperlayer;
import android.hardware.display.DisplayManager;import android.window.*;import android.view.*;import android.graphics.*;import android.hardware.HardwareBuffer;import android.os.*;import java.util.*;import java.util.function.Consumer;
/** Own child surfaces only; never transforms, hides or reparents Samsung's parent surfaces. */
public final class NativePhotoLayer extends DisplayAreaOrganizer {
 final HashMap<IBinder,Entry> layers=new HashMap<>();final Consumer<String> note;final Consumer<Throwable> failed;
 final android.content.Context context;final boolean independent;int independentCount;
 PanelPhotos album;
 boolean registered,closed;Bitmap hardware;HardwareBuffer buffer;
 private boolean backdropVisible=true,secondaryParked;
 private boolean parked(Entry e){return secondaryParked && e.info.displayId==1;}
 private void visibility(SurfaceControl.Transaction tx,Entry e){
  setVisible(tx,e,backdropVisible&&!parked(e)&&!e.restorePending);
 }
 private static void setVisible(SurfaceControl.Transaction tx,Entry e,boolean show){
  tx.setVisibility(e.child,show);
  if(e.wake!=null)tx.setVisibility(e.wake,show);
 }
 void setBackdropVisible(boolean visible){
  if(visible==backdropVisible)return;
  backdropVisible=visible;
  if(layers.isEmpty())return;
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
   for(Entry e:layers.values())if(!parked(e))visibility(tx,e);
   tx.apply();
  }catch(RuntimeException error){failed.accept(error);}
 }
 void setSecondaryParked(boolean park){
  if(secondaryParked==park)return;
  secondaryParked=park;
  if(layers.isEmpty())return;
  if(!park){refreshDisplays();return;}
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
   for(Entry e:layers.values())if(parked(e)){
    e.restorePending=true;
    visibility(tx,e);
   }
   tx.apply();
  }catch(RuntimeException error){failed.accept(error);}
 }
 public NativePhotoLayer(android.content.Context context,Handler main,Consumer<String> note,Consumer<Throwable> failed){super(r->main.post(r));this.context=context;this.independent=!new java.io.File(context.getFilesDir(),"disable-wake-layer").exists();this.note=note;this.failed=failed;}
 public void start(Bitmap photo)throws Exception{
  setPhoto(photo);registered=true;
  List<DisplayAreaAppearedInfo> infos=registerOrganizer(2);
  for(DisplayAreaAppearedInfo item:infos)attach(item.getDisplayAreaInfo(),item.getLeash());
  if(layers.isEmpty())throw new IllegalStateException("Organizer returned no verified below-app photo parent");
  note.accept("Native compositor photo active: "+layers.size()+" display area(s)");
 }
 public void setPhoto(Bitmap photo){
  Bitmap next=photo.copy(Bitmap.Config.HARDWARE,false);if(next==null)throw new IllegalStateException("Hardware photo conversion failed");
  HardwareBuffer nextBuffer=next.getHardwareBuffer();HardwareBuffer old=buffer;
  hardware=next;buffer=nextBuffer;
  try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
   for(Entry e:layers.values())if(!parked(e)&&!e.restorePending)geometry(t,e);t.apply();
  }
  if(old!=null)old.close();
 }
 void attach(DisplayAreaInfo info,SurfaceControl parent)throws Exception{
  if(closed){parent.release();return;}
  String name=parent.toString();
  if(info.featureId!=2||info.displayId<0||info.displayId>1||!DisplayAreaGuard.belowApps(name)){note.accept("Native parent skipped: "+name);parent.release();return;}
  IBinder key=info.token.asBinder();Entry prior=layers.get(key);
  SurfaceControl child=new SurfaceControl.Builder().setName("Duo native wallpaper photo").setParent(parent).setBufferSize(hardware.getWidth(),hardware.getHeight()).setOpaque(true).setHidden(true).build();
  Entry e=new Entry(info,parent,child);e.restorePending=parked(e);
  try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
   t.setLayer(child,Integer.MAX_VALUE).setAlpha(child,1f);if(!parked(e))geometry(t,e);visibility(t,e);
   if(prior!=null){t.setVisibility(prior.child,false).reparent(prior.child,null);if(prior.wake!=null)t.setVisibility(prior.wake,false).reparent(prior.wake,null);}
   t.apply();
  }catch(Exception error){e.remove();throw error;}
  layers.put(key,e);
  if(prior!=null){if(prior.wake!=null)independentCount--;prior.releaseHandles();}
  if(independent)attachIndependent(e);
  note.accept("Native photo attached below apps on display "+info.displayId+"; parent="+name);
 }
 void attachIndependent(Entry e){
  SurfaceControl root=null;
  try{
   if(context.checkSelfPermission("android.permission.ACCESS_SURFACE_FLINGER")!=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new SecurityException("No compositor permission");
   android.hardware.display.DisplayManager dm=(android.hardware.display.DisplayManager)context.getSystemService(android.content.Context.DISPLAY_SERVICE);
   Display display=dm.getDisplay(e.info.displayId);if(display==null)throw new IllegalStateException("Display unavailable");
   int stack=PhotoDisplay.stack(display);
   root=new SurfaceControl.Builder().setName("Duo independent wake photo").setBufferSize(hardware.getWidth(),hardware.getHeight()).setOpaque(true).setHidden(true).build();
   e.wake=root;
   try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
    SurfaceControl.Transaction.class.getMethod("setLayerStack",SurfaceControl.class,int.class).invoke(t,root,stack);
    // Relative Z follows the verified below-app area; there is no parent transform/alpha inheritance.
    SurfaceControl.Transaction.class.getMethod("setRelativeLayer",SurfaceControl.class,SurfaceControl.class,int.class).invoke(t,root,e.parent,1);
    t.setAlpha(root,1f);if(!parked(e))geometry(t,e);visibility(t,e);t.apply();
   }
   independentCount++;note.accept("Independent wake surface submitted on display "+e.info.displayId+"; layer stack="+stack+" (visibility needs phone verification)");
  }catch(Throwable error){
   e.wake=null;
   if(root!=null){try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){t.setVisibility(root,false).reparent(root,null).apply();}catch(Exception ignored){}root.release();}
   note.accept("Independent wake surface unavailable; native photo retained: "+error);
  }
 }
 SurfaceControl photoParent(int display){for(Entry e:layers.values())if(e.info.displayId==display&&e.parent.isValid())return e.parent;return null;}
 String rendererDescription() {
        return "Geometry updates=" + this.geometryUpdates + "; unchanged skipped=" + this.geometrySkips + "; native compositor surface; independent wake surfaces=" + this.independentCount + (this.independent ? " (submitted, not a visibility guarantee)" : " (disabled)");
    }
 long geometrySkips,geometryUpdates;
void invalidateGeometry() {
        for (Entry e : this.layers.values()) {
            e.lastGeometry = null;
        }
    }
void geometry(SurfaceControl.Transaction t,Entry e){e.lastGeometry=null;
  try{
   android.hardware.display.DisplayManager dm=context.getSystemService(android.hardware.display.DisplayManager.class);
   Display display=dm.getDisplay(e.info.displayId);
   if(display==null||!display.isValid())throw new IllegalStateException("Display unavailable: "+e.info.displayId);
   Point dimensions=new Point();display.getRealSize(dimensions);
   Rect bounds=new Rect(0,0,dimensions.x,dimensions.y);
   if(e.wake!=null){int stack=PhotoDisplay.stack(display);SurfaceControl.Transaction.class.getMethod("setLayerStack",SurfaceControl.class,int.class).invoke(t,e.wake,stack);}
   if(bounds.width()<=0||bounds.height()<=0)throw new IllegalStateException("Empty display-area bounds");
   String size=bounds.width()+"x"+bounds.height();if(!size.equals(e.lastSize)){e.lastSize=size;note.accept("Native photo geometry display "+e.info.displayId+": "+size);}
   int w=hardware.getWidth(),h=hardware.getHeight();float target=(float)bounds.width()/bounds.height();
   Rect src=new Rect(0,0,w,h);
   if((float)w/h>target){int crop=Math.max(1,Math.round(h*target));src.left=(w-crop)/2;src.right=src.left+crop;}
   else{int crop=Math.max(1,Math.round(w/target));src.top=(h-crop)/2;src.bottom=src.top+crop;}
   PanelPhotos.Photo selected=album==null?null:album.forDisplay(display,bounds.width(),bounds.height());
   if(selected!=null){src=selected.crop(bounds.width(),bounds.height());t.setBuffer(e.child,selected.buffer());if(e.wake!=null)t.setBuffer(e.wake,selected.buffer());}
   else{t.setBuffer(e.child,buffer);if(e.wake!=null)t.setBuffer(e.wake,buffer);}
   t.setGeometry(e.child,src,new Rect(0,0,bounds.width(),bounds.height()),Surface.ROTATION_0);
   if(e.wake!=null)t.setGeometry(e.wake,src,new Rect(bounds),Surface.ROTATION_0);
  }catch(Exception error){throw new IllegalStateException("Native photo geometry",error);}
 }
 public void refreshDisplays() {
  if(closed||layers.isEmpty())return;
  SurfaceControl.Transaction tx=null;
  HashMap<Entry,PhotoGeometryKey> changed=null;
  ArrayList<Entry> restored=null;
  try{
   DisplayManager dm=context.getSystemService(DisplayManager.class);
   for(Entry e:layers.values()){
    if(parked(e))continue;
    Display d=dm.getDisplay(e.info.displayId);
    if(d==null||!d.isValid())continue;
    Point size=new Point();d.getRealSize(size);
    if(size.x<=0||size.y<=0)continue;
    String physical;int stack;
    try{physical=PhotoDisplay.physical(d);stack=PhotoDisplay.stack(d);}
    catch(ReflectiveOperationException | RuntimeException unavailable){if(e.restorePending)continue;throw unavailable;}
    int rotation=d.getRotation();
    Object photo=album==null?null:album.forDisplay(d,size.x,size.y);
    if(photo==null)photo=hardware;
    boolean same=e.lastGeometry!=null&&e.lastGeometry.matches(e.parent,photo,physical,size.x,size.y,rotation,stack);
    if(same){
     geometrySkips++;
     if(!e.restorePending)continue;
    }
    if(tx==null)tx=new SurfaceControl.Transaction();
    if(!same){
     try{geometry(tx,e);}
     catch(IllegalStateException disappeared){if(e.restorePending)continue;throw disappeared;}
     if(changed==null)changed=new HashMap<>();
     changed.put(e,new PhotoGeometryKey(e.parent,photo,physical,size.x,size.y,rotation,stack));
    }
    if(e.restorePending){
     if(restored==null)restored=new ArrayList<>();
     setVisible(tx,e,backdropVisible);
     restored.add(e);
    }
   }
   if(tx!=null)tx.apply();
   if(changed!=null){
    geometryUpdates+=changed.size();
    for(Map.Entry<Entry,PhotoGeometryKey> update:changed.entrySet())update.getKey().lastGeometry=update.getValue();
   }
   if(restored!=null)for(Entry e:restored)e.restorePending=false;
  }catch(Exception error){failed.accept(error);}
  finally{if(tx!=null)tx.close();}
 }
 public void onDisplayAreaAppeared(DisplayAreaInfo info,SurfaceControl leash){try{attach(info,leash);}catch(Throwable e){failed.accept(e);}}
 public void onDisplayAreaInfoChanged(DisplayAreaInfo info){if(closed)return;Entry e=layers.get(info.token.asBinder());if(e==null)return;boolean wasParked=parked(e);e.info=info;e.lastGeometry=null;if(wasParked&&parked(e))return;if(!parked(e)){refreshDisplays();return;}e.restorePending=true;try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){visibility(tx,e);tx.apply();}catch(RuntimeException error){failed.accept(error);}}
 public void onDisplayAreaVanished(DisplayAreaInfo info){Entry e=layers.remove(info.token.asBinder());if(e!=null){if(e.wake!=null)independentCount--;e.remove();}}
 public void close(){if(closed)return;closed=true;for(Entry e:layers.values())try{e.remove();}catch(Exception error){note.accept("Native child cleanup: "+error);}layers.clear();if(registered){registered=false;try{unregisterOrganizer();}catch(Exception e){note.accept("Native organizer cleanup: "+e);}}if(buffer!=null){buffer.close();buffer=null;}hardware=null;}
 static class Entry{boolean restorePending;String lastSize="";PhotoGeometryKey lastGeometry;DisplayAreaInfo info;SurfaceControl wake;final SurfaceControl parent,child;Entry(DisplayAreaInfo i,SurfaceControl p,SurfaceControl c){info=i;parent=p;child=c;}void remove(){try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){t.setVisibility(child,false).reparent(child,null);if(wake!=null)t.setVisibility(wake,false).reparent(wake,null);t.apply();}finally{releaseHandles();}}void releaseHandles(){if(wake!=null){wake.release();wake=null;}child.release();parent.release();}}
}
