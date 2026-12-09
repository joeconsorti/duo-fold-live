package org.duofold.live.experimental.b8;

import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.duofold.live.DiagnosticWindow;

/** Bounded, local recovery evidence. No screenshots, uploads, or repeated dumpsys loop. */
final class LiveB8Evidence {
 private static final ThreadPoolExecutor writer=new ThreadPoolExecutor(0,1,5,TimeUnit.SECONDS,
     new ArrayBlockingQueue<>(128),r->{Thread t=new Thread(r,"duo-b8-evidence");t.setDaemon(true);return t;},
     new ThreadPoolExecutor.DiscardPolicy());
 private volatile String recovered="No recovery capture in this process";
 private String boot;
 private final File root;
 private final boolean collect;
 LiveB8Evidence(File root,boolean collect){this.root=root;this.collect=collect;}
 private void recover(File current){
  boot=read(new File("/proc/sys/kernel/random/boot_id"),256).trim();
  File[] dirs=root.listFiles(f->!f.equals(current)&&f.isDirectory()&&f.getName().startsWith("duo-live-b8-"+android.os.Process.myUid()+"-"));
  if(dirs!=null)Arrays.sort(dirs,Comparator.comparingLong((File f)->{
   File journal=new File(f,"live-journal.txt");return journal.isFile()?journal.lastModified():f.lastModified();
  }));
  final File previous=dirs!=null&&dirs.length>0?dirs[dirs.length-1]:null;
   StringBuilder out=new StringBuilder("Recovery evidence: build="+org.duofold.live.BuildConfig.VERSION_NAME+" bootId="+boot+" shellPid="+android.os.Process.myPid()+" elapsed="+SystemClock.elapsedRealtime()+" wallMs="+System.currentTimeMillis()+"\n");
   if(previous!=null)out.append("Previous session ").append(previous.getName()).append(" (may precede this version):\n").append(read(new File(previous,"live-journal.txt"),16000));
   if(previous!=null&&new File(previous,"recovery-after-restart.txt").isFile())out.append("\nPreviously saved recovery for that session (historical):\n").append(read(new File(previous,"recovery-after-restart.txt"),32*1024));
   out.append("\nLast kernel boot reason (not proof of the cause of this process restart): ").append(command(root,"getprop","sys.boot.reason"));
   String crash=command(root,"logcat","-b","crash","-d","-v","epoch","-t","1200");
   out.append("\nRecent crash buffer (last 5 minutes; may include unrelated processes):\n").append(RecentCrashEvidence.select(crash,System.currentTimeMillis(),300000));
   if(crash.startsWith("Unavailable:")||crash.startsWith("Timed out:"))out.append(crash.substring(0,Math.min(256,crash.length()))).append('\n');
   // Pin this recovery result inside the failed session before new folds can prune it.
   // The app also copies it to its private process journal when the reader reconnects.
   if(previous!=null){long modified=previous.lastModified();try{
     File saved=new File(previous,"recovery-after-restart.txt");
     if(saved.createNewFile())try(FileOutputStream f=new FileOutputStream(saved)){f.write(out.toString().getBytes(StandardCharsets.UTF_8));f.getFD().sync();}
    }catch(IOException ignored){}finally{
     // Adding recovery must not make an older session look newer to retention.
     previous.setLastModified(modified);
    }
   }
   recovered=out.toString();

 }
 String report(){return recovered;}
 void record(File dir,String message){
  if(!collect||dir==null||!DiagnosticWindow.active())return;
  long stamp=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis(),until=DiagnosticWindow.deadline();
  writer.execute(()->{
   if(until!=DiagnosticWindow.deadline()||!DiagnosticWindow.active())return;
   if(boot==null)recover(dir);
   append(dir,message,stamp,wall);
  });
 }
 private void append(File dir,String message,long stamp,long wall){
  File journal=new File(dir,"live-journal.txt");
  try{
   if(journal.length()>128*1024){File old=new File(dir,"live-journal.previous.txt");if(old.exists())old.delete();if(!journal.renameTo(old))return;}
   String[] fds=new File("/proc/self/fd").list(),threads=new File("/proc/self/task").list();
   Runtime rt=Runtime.getRuntime();
   try(FileWriter w=new FileWriter(journal,true)){w.write("wall="+wall+" elapsed="+stamp+" boot="+boot+" build="+org.duofold.live.BuildConfig.VERSION_NAME+" pid="+android.os.Process.myPid()+" fds="+(fds==null?-1:fds.length)+" threads="+(threads==null?-1:threads.length)+" javaUsed="+(rt.totalMemory()-rt.freeMemory())+" "+message+"\n");}
  }catch(IOException ignored){}
 }
 private static String read(File f,int cap){
  try(RandomAccessFile in=new RandomAccessFile(f,"r")){long size=in.length();if(size>cap)in.seek(size-cap);byte[] bytes=new byte[cap];int n=in.read(bytes);return n<0?"":new String(bytes,0,n,StandardCharsets.UTF_8);}
  catch(Exception e){return "unavailable: "+e.getClass().getSimpleName();}
 }
 private static String command(File root,String...args){
  File temp=null;java.lang.Process process=null;
  try{
   temp=File.createTempFile("duo-b8-evidence-",".tmp",root);android.system.Os.chmod(temp.getPath(),0600);
   process=new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(temp).start();
   if(!process.waitFor(800,TimeUnit.MILLISECONDS)){process.destroyForcibly();process.waitFor(200,TimeUnit.MILLISECONDS);return "Timed out: "+args[0]+"; partial output follows:\n"+read(temp,256*1024);}
   return read(temp,256*1024);
  }catch(Exception e){return "Unavailable: "+e;}
  finally{if(process!=null&&process.isAlive())process.destroyForcibly();if(temp!=null)temp.delete();}
 }
}
