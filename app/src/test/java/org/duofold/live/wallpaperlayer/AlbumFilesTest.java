package org.duofold.live.wallpaperlayer;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class AlbumFilesTest {
 @Rule public TemporaryFolder dir=new TemporaryFolder();
 private File generated() throws Exception {return dir.newFile("wallpaper-"+UUID.randomUUID()+".jpg");}
 @Test public void compareEveryByteBeforeSharing()throws Exception{
  File a=generated(),b=generated();
  assertFalse(AlbumFiles.same(a,b));
  byte[] data=new byte[49154];new Random(7).nextBytes(data);
  Files.write(a.toPath(),data);Files.write(b.toPath(),data);
  assertTrue(AlbumFiles.same(a,b));
  data[data.length-1]^=1;Files.write(b.toPath(),data);
  assertFalse(AlbumFiles.same(a,b));
 }
 @Test public void cleanupProtectsBothPanelsLegacyAndOtherEdits()throws Exception{
  File cover=generated(),inner=generated(),discard=generated(),recent=generated(),orphan=generated();
  File legacy=dir.newFile("photo.jpg"),other=dir.newFile("wallpaper-family.jpg");
  File manifest=dir.newFile("wallpaper-album.json");
  assertTrue(orphan.setLastModified(1000));
  Set<String> candidates=new HashSet<>(Arrays.asList(cover.getName(),inner.getName(),discard.getName(),legacy.getName(),other.getName()));
  Files.write(manifest.toPath(),"{".getBytes());
  AlbumFiles.retire(dir.getRoot(),candidates,true);
  assertTrue(discard.exists());assertTrue(orphan.exists());
  JSONObject album=new JSONObject().put("cover",new JSONObject().put("file",cover.getName()))
     .put("inner",new JSONObject().put("file",inner.getName()));
  Files.write(manifest.toPath(),album.toString().getBytes());
  AlbumFiles.retire(dir.getRoot(),candidates,false);
  assertFalse(discard.exists());assertTrue(orphan.exists());
  AlbumFiles.retire(dir.getRoot(),candidates,true);
  assertFalse(orphan.exists());
  for(File file:new File[]{cover,inner,recent,legacy,other,manifest})assertTrue(file.exists());
 }
}
