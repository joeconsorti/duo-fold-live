package org.duofold.live.wallpaperlayer;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class AppHandoffPhotoTest {
    private final AppHandoffPhoto photo = new AppHandoffPhoto();

    @Test public void opaqueAppCanWithdrawPhotoOnBothLegs() {
        photo.foreground(true, 700);
        photo.motion(1000, 1800, 1002);
        assertEquals(1800, photo.hiddenUntil(1010));
        photo.motion(1200, 2000, 1200);
        photo.motion(1000, 1800, 1220);
        assertEquals(2000, photo.hiddenUntil(1250));
        assertEquals(0, photo.hiddenUntil(2000));
    }

    @Test public void missingOrStaleForegroundLeavesPhotoVisible() {
        photo.motion(1000, 1800, 1000);
        assertEquals(0, photo.hiddenUntil(1050));
        photo.foreground(true, 1100);
        photo.motion(9000, 9800, 9000);
        assertEquals(0, photo.hiddenUntil(9001));
    }

    @Test public void foregroundArrivingDuringStartupCanConfirmTheApp() {
        photo.motion(1000, 1600, 1000);
        photo.foreground(true, 990);
        assertEquals(0, photo.hiddenUntil(1040));
        photo.foreground(true, 1040);
        assertEquals(1600, photo.hiddenUntil(1050));
    }

    @Test public void slowAppHandoffBridgesTheDisplaySwapAndFullClosure() {
        photo.foreground(true, 950);
        photo.motion(1000, 3400, 1020, false, false);
        assertEquals(0, photo.hiddenUntil(1050));
        photo.motion(1000, 3800, 1950, false, true);
        photo.unknown(2700);
        assertEquals(3800, photo.hiddenUntil(3500));
        photo.motion(1000, 4500, 3550, false, false);
        assertEquals(0, photo.hiddenUntil(3600));
        photo.motion(999, 4600, 3605, true, true);
        assertEquals(0, photo.hiddenUntil(3610));
        photo.motion(1000, 4500, 3950, false, true);
        assertEquals(4500, photo.hiddenUntil(4050));
        photo.motion(0, 0, 4120);
        assertEquals(0, photo.hiddenUntil(4121));
    }

    @Test public void transientRemapAmbiguityCannotArmTheNextLeg() {
        photo.foreground(true, 800);
        photo.motion(1000, 1800, 1000);
        photo.unknown(1100);
        photo.foreground(true, 1099);
        assertEquals(1800, photo.hiddenUntil(1200));
        photo.motion(1250, 2050, 1250);
        assertEquals(0, photo.hiddenUntil(1250));
    }

    @Test public void homeTranslucentOrLockObservationRestoresImmediately() {
        photo.foreground(false, 900);
        photo.motion(1000, 1800, 1000);
        assertEquals(0, photo.hiddenUntil(1001));
        photo.foreground(true, 1004);
        assertEquals(1800, photo.hiddenUntil(1010));
        photo.foreground(false, 1050);
        photo.foreground(true, 1049);
        photo.motion(1000, 1800, 1110);
        assertEquals(0, photo.hiddenUntil(1110));
    }

    @Test public void stopAndExpiryCannotBeRearmedByALateReply() {
        photo.foreground(true, 900);
        photo.motion(1000, 1300, 1000);
        photo.motion(0, 0, 1100);
        photo.motion(1000, 1800, 1120);
        assertEquals(0, photo.hiddenUntil(1120));
        photo.motion(2000, 2200, 2000);
        photo.motion(2000, 2400, 2180);
        assertEquals(2400, photo.hiddenUntil(2190));
        photo.motion(2000, 2800, 2401);
        assertEquals(0, photo.hiddenUntil(2401));
    }

    @Test public void futureTimestampsCannotDisplaceTheCurrentLeg() {
        photo.foreground(true, 1100);
        photo.motion(1000, 1800, 1000);
        assertEquals(0, photo.hiddenUntil(1000));
        photo.motion(8000, 8800, 1200);
        photo.motion(1200, 2000, 1201);
        assertEquals(2000, photo.hiddenUntil(1201));
    }
}
