package com.manvajar.lostinthecloudalram.ble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ScanStartGuardTest {

    @Test
    public void enforcesMinIntervalBetweenRestarts() {
        ScanStartGuard guard = new ScanStartGuard(30_000L, 4, 2_000L);

        assertTrue(guard.canStart(1_000L));
        guard.recordStart(1_000L);

        assertFalse(guard.canStart(2_500L));
        assertEquals(500L, guard.remainingCooldownMs(2_500L));
        assertTrue(guard.canStart(3_000L));
    }

    @Test
    public void enforcesMaxStartsPerWindow() {
        ScanStartGuard guard = new ScanStartGuard(30_000L, 4, 2_000L);

        guard.recordStart(0L);
        guard.recordStart(3_000L);
        guard.recordStart(6_000L);
        guard.recordStart(9_000L);

        assertFalse(guard.canStart(15_000L));
        assertEquals(15_000L, guard.remainingCooldownMs(15_000L));

        assertTrue(guard.canStart(30_000L));
        assertEquals(0L, guard.remainingCooldownMs(30_000L));
    }
}
