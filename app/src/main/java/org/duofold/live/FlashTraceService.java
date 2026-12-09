package org.duofold.live;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.SystemClock;
import android.system.Os;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Dedicated, opt-in shell worker. Only fixed observation commands are accepted. */
public final class FlashTraceService extends Binder {
    static final String TOKEN = "org.duofold.live.flash.trace";
    static final int START = 1, STATUS = 2, LAYERS = 3, DISPLAY = 4, START_PACING = 5;
    static final int TRACE_LIMIT = 96 * 1024 * 1024;
    static final String CONFIG =
        "duration_ms: 30000\nwrite_into_file: true\nfile_write_period_ms: 250\n" +
        "max_file_size_bytes: " + TRACE_LIMIT + "\n" +
        "buffers { size_kb: 24576 fill_policy: RING_BUFFER }\n" +
        "buffers { size_kb: 8192 fill_policy: RING_BUFFER }\n" +
        "data_sources { config { name: \"android.surfaceflinger.layers\" target_buffer: 0 " +
        "surfaceflinger_layers_config { mode: MODE_ACTIVE trace_flags: TRACE_FLAG_COMPOSITION " +
        "trace_flags: TRACE_FLAG_EXTRA trace_flags: TRACE_FLAG_BUFFERS } } }\n" +
        "data_sources { config { name: \"android.surfaceflinger.transactions\" target_buffer: 1 " +
        "surfaceflinger_transactions_config { mode: MODE_ACTIVE } } }\n" +
        "data_sources { config { name: \"android.surfaceflinger.frametimeline\" target_buffer: 1 } }\n";

    // Keep buffer and output routing evidence for both rendering paths. Omit transaction history.
    static final String PACING_CONFIG =
        "duration_ms: 30000\nwrite_into_file: true\nfile_write_period_ms: 250\n" +
        "max_file_size_bytes: " + TRACE_LIMIT + "\n" +
        "buffers { size_kb: 16384 fill_policy: RING_BUFFER }\n" +
        "data_sources { config { name: \"android.surfaceflinger.frame\" } }\n" +
        "data_sources { config { name: \"android.surfaceflinger.layers\" " +
        "surfaceflinger_layers_config { mode: MODE_ACTIVE trace_flags: TRACE_FLAG_COMPOSITION " +
        "trace_flags: TRACE_FLAG_BUFFERS } } }\n";

    private int owner = -1;
    private String session;
    private java.lang.Process perfetto;
    private File data;
    private long began, ended, bytes;
    private boolean done;
    private String result = "idle";
    public FlashTraceService() {}
    public FlashTraceService(android.content.Context unused) {}

    @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
        if (code == INTERFACE_TRANSACTION) { out.writeString(TOKEN); return true; }
        if (code == 16777115) { close(); System.exit(0); return true; }
        in.enforceInterface(TOKEN);
        synchronized (this) {
            int uid = Binder.getCallingUid();
            if (owner == -1) owner = uid;
            if (owner != uid) throw new SecurityException("Wrong caller");
        }
        String id = in.readString();
        if (id == null || !id.matches("[a-z0-9-]{1,64}")) throw new IllegalArgumentException("Invalid capture ID");
        if (code < START || code > START_PACING) return super.onTransact(code, in, out, flags);
        long identity = Binder.clearCallingIdentity();
        try {
            Bundle reply;
            if (code == STATUS) {
                synchronized (this) { requireSession(id); reply = state(); }
            } else {
                ParcelFileDescriptor fd = in.readTypedObject(ParcelFileDescriptor.CREATOR);
                if (fd == null) throw new IllegalArgumentException("Missing output descriptor");
                if (code == START || code == START_PACING) {
                    try { reply = start(id, fd, code == START_PACING ? PACING_CONFIG : CONFIG); }
                    catch (Exception e) { fd.close(); throw e; }
                } else {
                    try (OutputStream dest = new ParcelFileDescriptor.AutoCloseOutputStream(fd)) {
                        synchronized (this) { requireSession(id); }
                        reply = snapshot(code, dest);
                    }
                }
            }
            out.writeNoException(); out.writeBundle(reply);
        } catch (Exception e) {
            out.writeException(new IllegalStateException(e.getClass().getSimpleName() + ": " + e.getMessage()));
        } finally { Binder.restoreCallingIdentity(identity); }
        return true;
    }

    private void requireSession(String id) {
        if (!id.equals(session)) throw new IllegalStateException("Capture session expired");
    }
    private static File directory() throws Exception {
        File dir = new File("/data/local/tmp", "duo-flash-" + UUID.randomUUID());
        Os.mkdir(dir.getPath(), 0700);
        return dir;
    }
    private static String brief(File log) throws IOException {
        if (!log.isFile()) return "";
        try (InputStream in = Files.newInputStream(log.toPath())) {
            byte[] b = new byte[3072]; int n = in.read(b);
            return n > 0 ? new String(b, 0, n, StandardCharsets.UTF_8).trim() : "";
        }
    }
    private synchronized Bundle start(String id, ParcelFileDescriptor output, String configText) {
        if (session != null && !done) throw new IllegalStateException("Recording in progress");
        session = id; began = SystemClock.elapsedRealtime(); ended = 0; bytes = 0; done = false;
        File work = null;
        try {
            work = directory();
            data = new File(work, "trace"); File log = new File(work, "stderr");
            // A regular file allows traced to flush while the foreground CLI is running.
            perfetto = new ProcessBuilder("perfetto", "--txt", "-c", "-", "-o", "-")
                .redirectOutput(data).redirectError(log).start();
            try (OutputStream config = perfetto.getOutputStream()) {
                config.write(configText.getBytes(StandardCharsets.UTF_8));
            }
            result = "Perfetto requested";
            File dir = work;
            new Thread(() -> finish(output, dir, log), "flash-trace-writer").start();
        } catch (Exception e) {
            if (perfetto != null) perfetto.destroyForcibly();
            try { output.close(); } catch (IOException ignored) {}
            remove(work); data = null; perfetto = null; done = true; ended = SystemClock.elapsedRealtime();
            result = "Perfetto unavailable: " + e;
            // Keep the session ID valid so timed display and layer dumps can still run.
        }
        return state();
    }
    private void finish(ParcelFileDescriptor output, File work, File log) {
        String message;
        try (OutputStream dest = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
            boolean timely = perfetto.waitFor(37, TimeUnit.SECONDS);
            if (!timely) { perfetto.destroyForcibly(); perfetto.waitFor(1, TimeUnit.SECONDS); }
            String exit = timely ? "exit=" + perfetto.exitValue() : "timeout";
            long copied = copy(data, dest, TRACE_LIMIT);
            message = "Perfetto " + exit + ", " + copied + " bytes. " + brief(log);
            synchronized (this) { bytes = copied; }
        } catch (Exception e) { message = "Perfetto output incomplete: " + e; }
        synchronized (this) {
            ended = SystemClock.elapsedRealtime(); done = true; result = message;
            perfetto = null; data = null; remove(work);
        }
    }
    private static long copy(File source, OutputStream out, long limit) throws IOException {
        long saved = 0;
        try (InputStream in = Files.newInputStream(source.toPath())) {
            byte[] b = new byte[32768];
            while (saved < limit) {
                int n = in.read(b, 0, (int)Math.min(b.length, limit - saved));
                if (n < 0) break;
                out.write(b, 0, n); saved += n;
            }
        }
        return saved;
    }
    private synchronized Bundle state() {
        Bundle b = new Bundle();
        b.putLong("began", began); b.putLong("ended", ended);
        b.putBoolean("done", done); b.putLong("bytes", data == null ? bytes : data.length());
        b.putString("detail", result); return b;
    }
    private static Bundle snapshot(int code, OutputStream dest) throws Exception {
        File dir = directory(); java.lang.Process child = null;
        long start = SystemClock.elapsedRealtime();
        try {
            File raw = new File(dir, "dump"), err = new File(dir, "stderr");
            String[] args = code == LAYERS ? new String[]{"dumpsys","-t","1","SurfaceFlinger","--proto"}
                                            : new String[]{"dumpsys","-t","1","display"};
            child = new ProcessBuilder(args).redirectOutput(raw).redirectError(err).start();
            if (!child.waitFor(2, TimeUnit.SECONDS)) throw new IOException("Dump timed out");
            long limit = code == LAYERS ? 3 * 1024 * 1024 : 1024 * 1024;
            long n = copy(raw, dest, limit);
            Bundle b = new Bundle(); b.putLong("began", start); b.putLong("ended", SystemClock.elapsedRealtime());
            b.putString("detail", "exit=" + child.exitValue() + " bytes=" + n +
                (raw.length() > limit ? " TRUNCATED" : "") + " " + brief(err));
            return b;
        } finally { if (child != null && child.isAlive()) child.destroyForcibly(); remove(dir); }
    }
    private static void remove(File dir) {
        if (dir == null) return;
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
        dir.delete();
    }
    public synchronized void close() { if (perfetto != null) perfetto.destroyForcibly(); }
}
