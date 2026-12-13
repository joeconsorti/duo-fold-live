package org.duofold.live.wallpaperlayer;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.KeyguardManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.os.PowerManager;
import android.os.Looper;
import android.os.SystemClock;
import java.time.Duration;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.view.View;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadows.ShadowDisplay;
import org.robolectric.shadows.ShadowDisplayManager;

/** Drive the app's real photo-window registry and rasterize its retained view on an SDK 35 host. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, shadows = SettledPhotoHostTest.FoldDisplay.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SettledPhotoHostTest {
    private static final String COVER = "local:4619827124789512192";
    private static final String INNER = "local:4619827124789512193";

    @Implements(Display.class)
    public static class FoldDisplay extends ShadowDisplay {
        @RealObject Display display;
        static String primary;
        @Implementation protected String getUniqueId() {
            return display.getDisplayId() == 0 ? primary : (COVER.equals(primary) ? INNER : COVER);
        }
        @Implementation protected int getType() { return 1; }
    }

    // Robolectric's native Bitmap renderer returns null for this Android
    // hardware API. Model only the handle while retaining native raster draws.
    @Implements(value=Bitmap.class, callNativeMethodsByDefault=true)
    public static class BufferBitmap extends org.robolectric.shadows.ShadowNativeBitmap {
        @Implementation protected android.hardware.HardwareBuffer getHardwareBuffer() {
            return android.hardware.HardwareBuffer.create(8,8,android.hardware.HardwareBuffer.RGBA_8888,
                    1,android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
        }
    }

    @Config(shadows={FoldDisplay.class,BufferBitmap.class})
    @Test public void sharedPhotoRemainsOpenUntilAllLayersRelease() {
        PhotoBuffer first=PhotoBuffer.acquire(host.bitmap);
        PhotoBuffer second=PhotoBuffer.acquire(host.bitmap);
        assertSame(first.buffer,second.buffer);
        first.close();
        assertFalse(second.buffer.isClosed());
        second.close();
        assertTrue(second.buffer.isClosed());
    }

    private LayerHost host;
    private KeyguardManager keyguard;
    private int peer;

    @Before public void attach() {
        Application app = RuntimeEnvironment.getApplication();
        park(null, null);
        FoldDisplay.primary = COVER;
        keyguard = app.getSystemService(KeyguardManager.class);
        shadowOf(keyguard).setKeyguardLocked(false);
        shadowOf(app.getSystemService(PowerManager.class)).setIsInteractive(true);
        peer = ShadowDisplayManager.addDisplay("w320dp-h480dp-mdpi");
        assertEquals("fold peer logical slot", 1, peer);
        DisplayManager dm = app.getSystemService(DisplayManager.class);
        for (int id : new int[] {0, 1}) shadowOf(dm.getDisplay(id)).setState(Display.STATE_ON);
        host = new LayerHost(app);
        host.displayManager = dm;
        host.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        host.running = true;
        host.updatePhoto(swatch(Color.MAGENTA));
        host.refresh();
        assertPhoto(0, Color.MAGENTA);
        assertPhoto(1, Color.MAGENTA);
    }

    @After public void detach() {
        if (host != null) {
            park(null, null);
            host.stop("test end");
            WallpaperProbeSurfaces.host = null;
        }
        if (peer > 0) ShadowDisplayManager.removeDisplay(peer);
    }

    private static Bitmap swatch(int color) {
        Bitmap image = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        image.eraseColor(color);
        return image;
    }

    private void assertPhoto(int slot, int color) {
        LayerHost.Panel panel = host.panels.get(slot);
        assertNotNull("attached photo on D" + slot, panel);
        assertEquals(1f, ((WindowManager.LayoutParams) panel.view.getLayoutParams()).alpha, 0f);
        panel.view.layout(0, 0, 16, 16);
        Bitmap frame = swatch(Color.BLACK);
        panel.view.draw(new Canvas(frame));
        assertEquals("photo pixel on D" + slot, color, frame.getPixel(8, 8));
    }

    private void assertParked(String reason) {
        LayerHost.Panel peer = host.panels.get(1);
        if (peer == null) return;
        assertEquals(reason + " window alpha", 0f, ((WindowManager.LayoutParams) peer.view.getLayoutParams()).alpha, 0f);
        assertFalse(reason + " view still visible", peer.view.getVisibility() == View.VISIBLE);
    }

    private void park(String active, String parked) {
        WallpaperProbeSurfaces.settledPanels(active, parked);
    }

    @Test public void bothPhysicalRolesKeepOnlyTheVisiblePhotoAcrossPeriodicRefreshAndPhotoReplacement() {
        for (String active : new String[] {COVER, INNER}) {
            FoldDisplay.primary = active;
            host.displayChanged();
            park(active, active.equals(COVER) ? INNER : COVER);
            assertParked("partial settle onto " + active);
            assertPhoto(0, Color.MAGENTA);
            int adds = host.windowAdds;
            host.updatePhoto(swatch(Color.CYAN));
            host.displayChanged();
            host.tick.run();
            assertEquals("no reattaches while parked", adds, host.windowAdds);
            assertParked("refresh while parked");
            assertPhoto(0, Color.CYAN);
            park(null, null);
            assertPhoto(1, Color.CYAN);
            host.updatePhoto(swatch(Color.MAGENTA));
        }
    }

    @Test public void photoDeadlineAndLateAttachDuringHoldKeepThePeerParked() {
        park(COVER, INNER);
        assertParked("hold before handoff photo expiry");
        long now = SystemClock.elapsedRealtime();
        host.appForeground(true, now);
        host.appHandoff(now, now + 100, true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(180));
        assertPhoto(0, Color.MAGENTA);
        assertParked("expired app photo timer");
        // Simulate the secondary renderer attaching after the settle announcement.
        LayerHost.Panel removed = host.panels.remove(1);
        if (removed != null) removed.remove();
        int adds = host.windowAdds;
        host.displayChanged();
        assertEquals("parked peer allocates no late window", adds, host.windowAdds);
        assertParked("late attach while held");
        park(null, null);
        assertPhoto(1, Color.MAGENTA);
    }

    @Config(shadows={FoldDisplay.class,BufferBitmap.class})
    @Test public void lateHomeAndWakeCallbacksCannotRecreateTheParkedPeer() throws Exception {
        HomePhotoLayer home = new HomePhotoLayer(host.context, null, host.main, ignored -> {},
                host.bitmap, id -> null);
        host.homePhoto = home;
        // Stand in for the background window query already in flight. Its callbacks
        // arrive on main after the physical settlement below.
        home.querying.set(true);
        HomePhotoLayer.Target peerHome = new HomePhotoLayer.Target(21, 1, "launcher", INNER);
        HomePhotoLayer.Entry pending = entry(peerHome);
        HomePhotoLayer.Entry wake = entry(new HomePhotoLayer.Target(42, 1, "systemui", INNER));
        HomePhotoLayer.Target activeHome = new HomePhotoLayer.Target(20, 0, "launcher", COVER);
        HomePhotoLayer.Entry active = entry(activeHome);
        home.pending.put(1, pending);
        home.bridges.put(1, wake);
        home.entries.put(0, active);
        home.activeHomeWindows.put(1, peerHome);
        home.activeHomeWindows.put(0, activeHome);
        park(COVER, INNER);
        assertTrue("unfinished Home anchor released", pending.released);
        assertTrue("parked wake anchor released", wake.released);
        home.complete(pending, AttachmentRequest.Result.SUCCESS, 0);
        home.bridgeReply(wake, home.bridgeEpoch, AttachmentRequest.Result.SUCCESS);
        assertFalse(home.entries.containsKey(1));
        assertFalse(home.bridges.containsKey(1));
        assertFalse(home.canAttachHome(peerHome));
        assertSame("active launcher attachment survives", active, home.entries.get(0));
        assertFalse(active.released);
        assertTrue(home.canAttachHome(activeHome));
    }

    @Config(shadows={FoldDisplay.class,BufferBitmap.class})
    @Test public void unlockRetiresOnlyUnfinishedLockedWork() throws Exception {
        HomePhotoLayer home = new HomePhotoLayer(host.context, null, host.main, ignored -> {},
                host.bitmap, id -> null);
        host.homePhoto = home;
        home.querying.set(true);
        shadowOf(keyguard).setKeyguardLocked(true);
        home.screenEvent(android.content.Intent.ACTION_SCREEN_OFF);
        assertTrue(home.recoverLockedHome);
        assertTrue(home.preparingWake());
        assertTrue(home.bridgeDisplays.isEmpty());
        HomePhotoLayer.Entry retained = entry(new HomePhotoLayer.Target(20,0,"launcher",COVER));
        HomePhotoLayer.Entry flight = entry(new HomePhotoLayer.Target(21,1,"launcher",INNER));
        retained.requestedLocked = flight.requestedLocked = true;
        AttachmentRequest stale = new AttachmentRequest(SystemClock.elapsedRealtime());
        retained.rebind = stale;
        home.entries.put(0, retained);
        home.pending.put(1, flight);
        home.screenEvent(android.content.Intent.ACTION_SCREEN_ON);
        assertSame(stale, retained.rebind);
        assertFalse(flight.released);
        shadowOf(keyguard).setKeyguardLocked(false);
        home.screenEvent(android.content.Intent.ACTION_USER_PRESENT);
        assertNull(retained.rebind);
        assertSame(retained, home.entries.get(0));
        assertFalse(retained.released);
        assertTrue(flight.released);
        assertTrue(home.pending.isEmpty());
        assertEquals(AttachmentRequest.Result.IGNORED, stale.reply(SystemClock.elapsedRealtime(),0));
        assertEquals(AttachmentRequest.Result.IGNORED, flight.request.reply(SystemClock.elapsedRealtime(),0));
    }

    private static HomePhotoLayer.Entry entry(HomePhotoLayer.Target target) {
        SurfaceControl anchor = new SurfaceControl.Builder().setName("test anchor")
                .setBufferSize(1, 1).build();
        return new HomePhotoLayer.Entry(target, anchor);
    }

    @Config(shadows={FoldDisplay.class,BufferBitmap.class})
    @Test public void nativePeerAttachedWhileParkedGetsFreshGeometryOnRelease() throws Exception {
        Class<?> organizer = Class.forName("org.duofold.live.wallpaperlayer.NativePhotoLayer");
        java.util.function.Consumer<String> note = ignored -> {};
        java.util.function.Consumer<Throwable> fail = problem -> { throw new AssertionError(problem); };
        Object layer = organizer.getConstructors()[0].newInstance(host.context, host.main, note, fail);
        LayerHost.class.getDeclaredField("nativePhoto").set(host, layer);
        organizer.getMethod("setPhoto", Bitmap.class).invoke(layer, host.bitmap);
        park(COVER, INNER);
        // The framework normally supplies these hidden DisplayAreaOrganizer callback arguments.
        Class<?> binderInterface = Class.forName("android.window.IWindowContainerToken");
        android.os.Binder binder = new android.os.Binder();
        Object binderProxy = java.lang.reflect.Proxy.newProxyInstance(binderInterface.getClassLoader(),
                new Class<?>[] {binderInterface}, (self, method, args) -> binder);
        Class<?> tokenClass = Class.forName("android.window.WindowContainerToken");
        Object token = tokenClass.getConstructor(binderInterface).newInstance(binderProxy);
        Class<?> infoClass = Class.forName("android.window.DisplayAreaInfo");
        Object info = infoClass.getConstructor(tokenClass, int.class, int.class).newInstance(token, 1, 2);
        SurfaceControl parent = new SurfaceControl.Builder().setName("Leaf:1:1 wallpaper")
                .setBufferSize(1, 1).build();
        organizer.getMethod("onDisplayAreaAppeared", infoClass, SurfaceControl.class).invoke(layer, info, parent);
        java.util.Map<?, ?> layers = (java.util.Map<?, ?>) organizer.getDeclaredField("layers").get(layer);
        Object peer = layers.get(binder);
        assertNotNull("native peer entered while parked", peer);
        assertTrue(peer.getClass().getDeclaredField("restorePending").getBoolean(peer));
        assertNull(peer.getClass().getDeclaredField("lastGeometry").get(peer));
        host.updatePhoto(swatch(Color.CYAN));
        host.refresh();
        assertNull("parked native leaf still has no geometry", peer.getClass().getDeclaredField("lastGeometry").get(peer));
        park(null, null);
        assertFalse(peer.getClass().getDeclaredField("restorePending").getBoolean(peer));
        assertNotNull("native release bound current photo geometry", peer.getClass().getDeclaredField("lastGeometry").get(peer));
    }

    @Test public void remapAndKeyguardRestoreThePeerBeforeAnotherPhotoIsNeeded() {
        park(COVER, INNER);
        assertParked("verified settle");
        FoldDisplay.primary = INNER;
        host.displayChanged();
        assertPhoto(0, Color.MAGENTA);
        assertPhoto(1, Color.MAGENTA);
        FoldDisplay.primary = COVER;
        host.displayChanged();
        assertParked("same shell evidence after a transient logical remap");
        FoldDisplay.primary = INNER;
        host.displayChanged();
        park(INNER, COVER);
        assertParked("reversed settle");
        shadowOf(keyguard).setKeyguardLocked(true);
        host.displayChanged();
        assertPhoto(0, Color.MAGENTA);
        assertPhoto(1, Color.MAGENTA);
        park(null, null);
        shadowOf(keyguard).setKeyguardLocked(false);
        assertPhoto(0, Color.MAGENTA);
        assertPhoto(1, Color.MAGENTA);
    }

    @Test public void sleepReducesMaintenanceAndWakeImmediatelyRestoresIt() {
        PowerManager pm=RuntimeEnvironment.getApplication().getSystemService(PowerManager.class);
        shadowOf(pm).setIsInteractive(false);
        host.screenEvent(android.content.Intent.ACTION_SCREEN_OFF);
        assertFalse(host.sleeping());
        android.os.SystemClock.sleep(3100);
        assertTrue(host.sleeping());
        shadowOf(pm).setIsInteractive(true);
        host.screenEvent(android.content.Intent.ACTION_SCREEN_ON);
        assertFalse(host.sleeping());
    }
}
