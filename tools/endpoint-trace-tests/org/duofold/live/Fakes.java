package org.duofold.live;
final class FixedTaskRoute {
 static Runnable duringPrepare;
 String prepare(){if(duringPrepare!=null){Runnable r=duringPrepare;duringPrepare=null;r.run();}return "selected";}
 int selectedTask(){return 42;}
}
final class EndpointWindowTrace {
 static int starts,cancels;
 void start(int task,long remap,long endpoint){starts++;}
 void cancel(){cancels++;}
 String report(){return "fake window watch";}
}
