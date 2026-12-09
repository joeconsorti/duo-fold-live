package android.content;
public class Context {public java.util.concurrent.Executor getMainExecutor(){android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());return handler::post;}}
