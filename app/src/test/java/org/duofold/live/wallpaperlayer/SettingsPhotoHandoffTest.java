package org.duofold.live.wallpaperlayer;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class SettingsPhotoHandoffTest {
    @Test public void localWindowProofSurvivesAmbiguousExternalSamplesOnlyForItsOwnLeg() {
        AppHandoffPhoto photo = new AppHandoffPhoto();
        photo.unknown(99);
        photo.motion(100, 600, 101, true);
        photo.foreground(false, 115); // generic observer could not establish opacity
        photo.unknown(125);
        assertEquals(600, photo.hiddenUntil(130));
        photo.motion(100, 800, 135);
        assertEquals(800, photo.hiddenUntil(140));
        photo.motion(150, 850, 151, false);
        assertEquals(0, photo.hiddenUntil(152));
        photo.motion(100, 900, 155, true);
        assertEquals(0, photo.hiddenUntil(156));
    }
    @Test public void settingsDepartureExpiryAndCancellationReleaseOwnClaim() {
        AppHandoffPhoto photo = new AppHandoffPhoto();
        photo.motion(100, 400, 101, true);
        photo.leftSettingsWindow();
        photo.motion(100, 400, 110, true);
        assertEquals(0, photo.hiddenUntil(110));
        photo.motion(200, 420, 200, true);
        assertEquals(0, photo.hiddenUntil(420));
        photo.motion(200, 900, 430, true);
        assertEquals(0, photo.hiddenUntil(430));
        photo.motion(500, 900, 501, true);
        photo.motion(0, 0, 510);
        assertEquals(0, photo.hiddenUntil(512));
    }
}
