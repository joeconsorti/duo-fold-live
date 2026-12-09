package org.duofold.live.wallpaperlayer;

import org.junit.Test;
import static org.junit.Assert.*;

public class SettledPhotoPanelsTest {
    private static final String COVER = "local:4611123456";
    private static final String INNER = "local:4611456789";

    @Test public void settlingBackOnEitherPhysicalPanelParksOnlyItsPeer() {
        assertTrue(SettledPhotoPanels.from(COVER, INNER).matches(COVER, INNER));
        assertTrue(SettledPhotoPanels.from(INNER, COVER).matches(INNER, COVER));
    }

    @Test public void staleRemapsMissingPanelsAndDisplayReplacementFailOpen() {
        SettledPhotoPanels settled = SettledPhotoPanels.from(INNER, COVER);
        assertFalse(settled.matches(COVER, INNER));
        assertFalse(settled.matches(INNER, null));
        assertFalse(settled.matches(INNER, INNER));
        assertFalse(settled.matches(INNER, "local:123"));
        assertFalse(settled.matches("local:123", COVER));
    }

    @Test public void unknownVirtualDuplicateOrReleasedOwnershipCannotParkAnything() {
        assertNull(SettledPhotoPanels.from(null, null));
        assertNull(SettledPhotoPanels.from(INNER, INNER));
        for (String bad : new String[] {null, "", "unknown", "local:", "virtual:2", "local:1x"}) {
            assertNull(SettledPhotoPanels.from(bad, COVER));
            assertNull(SettledPhotoPanels.from(INNER, bad));
        }
    }
}
