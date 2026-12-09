package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class V2LabSettleTest {
    @Test public void parkedPanelSurvivesJitterAndReleasesAtEndpoint() {
        for (int mode : new int[]{2, HingePausePolicy.V2_LATCH}) {
            HingePausePolicy policy = new HingePausePolicy();
            long now = 100;
            for (; now < 2300; now += 32) {
                policy.update(true, now, now, 130f, 174f, 2, mode, false, true, V2Settle.holdMillis(700));
            }
            assertTrue(policy.held());
            assertEquals(1, policy.sourcePrimary());
            policy.update(true, now, now, 133f, 174f, 2, mode, false, true, V2Settle.holdMillis(700));
            assertTrue(policy.held());
            now += 32;
            policy.update(true, now, now, 171f, 174f, 2, mode, false, true, V2Settle.holdMillis(700));
            assertEquals(mode == 2, policy.held());
            now += 32;
            policy.update(true, now, now, 178f, 174f, 2, mode, false, true, V2Settle.holdMillis(700));
            assertFalse(policy.held());
        }
    }
}
