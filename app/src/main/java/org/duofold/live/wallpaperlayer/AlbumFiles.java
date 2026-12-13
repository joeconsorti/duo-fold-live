package org.duofold.live.wallpaperlayer;

import java.io.*;
import java.nio.file.Files;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** File operations run only on import, discard, save or host image replacement. */
public final class AlbumFiles {
 private AlbumFiles(){}
 private static final Pattern OWNED=Pattern.compile("wallpaper-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.jpg");
 static boolean same(File a,File b){
  if(a.length()!=b.length()||a.length()==0)return false;
  try(InputStream first=new FileInputStream(a);InputStream second=new FileInputStream(b)){
   byte[] x=new byte[16384],y=new byte[x.length];
   for(int n;(n=first.read(x))!=-1;){
    int total=0;
    while(total<n){int k=second.read(y,total,n-total);if(k<0)return false;total+=k;}
    for(int i=0;i<n;i++)if(x[i]!=y[i])return false;
   }
   return second.read()==-1;
  }catch(IOException unreadable){return false;}
 }
 // All studio publications and retirements use the same lock. Never infer
 // the live names from a stale UI selection or an invalid manifest.
 public static synchronized void retire(File dir, Set<String> candidates,boolean published){
  try{
   File manifest=new File(dir,"wallpaper-album.json");
   String cover="",inner="";
   if(manifest.exists()){
    JSONObject j=new JSONObject(new String(Files.readAllBytes(manifest.toPath()),java.nio.charset.StandardCharsets.UTF_8));
    cover=j.getJSONObject("cover").getString("file");
    inner=j.getJSONObject("inner").getString("file");
    if(!OWNED.matcher(cover).matches()||!OWNED.matcher(inner).matches()
       ||!new File(dir,cover).isFile()||!new File(dir,inner).isFile())return;
   }else if(published)return;
   String[] names=published?dir.list():candidates.toArray(new String[0]);
   if(names==null)return;
   long cutoff=System.currentTimeMillis()-7L*86400000;
   for(String name:names){
    if(name.equals(cover)||name.equals(inner)||!OWNED.matcher(name).matches())continue;
    File file=new File(dir,name);
    if(!file.isFile()||Files.isSymbolicLink(file.toPath()))continue;
    if(candidates.contains(name)||(published&&file.lastModified()>0&&file.lastModified()<cutoff))
     Files.deleteIfExists(file.toPath());
   }
  }catch(Exception ignored){/* A cleanup failure must not invalidate a saved album. */}
 }
}
