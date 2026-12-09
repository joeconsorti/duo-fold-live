package org.duofold.live;

import org.junit.Test;

import static org.junit.Assert.*;

public class LiveV2PrimaryRevealTest {
    @Test public void coverPlaceholderAndBufferFromOldPanelCannotReveal() {
        assertFalse(LiveV2PrimaryReveal.fits(1248, 1972, 1, 1, 1, 1, 1, 1));
        assertFalse(LiveV2PrimaryReveal.fits(1248, 1972, 1248, 1972, 1, 1, 1248, 1972));
        assertFalse(LiveV2PrimaryReveal.fits(1248, 1972, 2448, 1848, 2448, 1848, 2448, 1848));
        assertFalse(LiveV2PrimaryReveal.fits(1, 1, 1, 1, 1, 1, 1, 1));
        assertTrue(LiveV2PrimaryReveal.fits(1248, 1972, 1248, 1972, 1248, 1972, 1248, 1972));
    }

    @Test public void nativeLayoutAcceptsSelectedRasterScaleAndRotation() {
        assertTrue(LiveV2PrimaryReveal.fits(2448, 1848, 2448, 1848, 612, 462, 612, 462));
        assertTrue(LiveV2PrimaryReveal.fits(1972, 1248, 1972, 1248, 3944, 2496, 3944, 2496));
        assertFalse(LiveV2PrimaryReveal.fits(1972, 1248, 1972, 1248, 2496, 3944, 3944, 2496));
    }

}
