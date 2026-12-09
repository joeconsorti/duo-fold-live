package org.duofold.live.experimental.b8;

/** Reject partial or duplicate observations without detaching retained coverage. */
public final class SceneMapping {
 private static boolean known(String id){return id!=null&&!id.isEmpty()&&!id.equals("unknown")&&!id.equals("null");}
 public static boolean initial(String a,int sa,String b,int sb,int w0,int h0,int r0,int w1,int h1,int r1){
  return known(a)&&known(b)&&complete(a,sa,b,sb,a,b)&&w0>0&&h0>0&&w1>0&&h1>0&&r0>=0&&r0<=3&&r1>=0&&r1<=3;
 }
 public static boolean complete(String a,int sa,String b,int sb,String first,String second){
  return a!=null&&b!=null&&!a.equals(b)&&sa>=0&&sb>=0&&sa!=sb
   &&((a.equals(first)&&b.equals(second))||(a.equals(second)&&b.equals(first)));
 }
 private SceneMapping(){}
}
