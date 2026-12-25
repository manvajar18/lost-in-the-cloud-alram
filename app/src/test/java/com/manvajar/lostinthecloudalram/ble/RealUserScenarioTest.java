package com.manvajar.lostinthecloudalram.ble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * End-to-end JVM simulation of realistic crowd, pocket, family, and user-mistake scenarios
 * through the exact PacketCodec -> Filter -> RawSightingStore -> MemberTracker -> ScanStartGuard
 * pipeline used by TetherService.
 */
public class RealUserScenarioTest {

    private static final int GROUP_ID = 0x4C430001;
    private static final int STRANGER_GROUP_ID = 0x99887766;

    private static byte[] overTheAirBytes(int groupId, int memberId, int flags, int seq) {
        return PacketCodec.encode(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, groupId, memberId, flags, 0, seq));
    }

    private static MemberTransition receiveAirPacket(
            byte[] airBytes,
            int rssiDbm,
            long nowMs,
            RawSightingStore store,
            MemberTracker tracker) {
        byte[] filterData = PacketCodec.buildGroupFilterData(GROUP_ID);
        byte[] filterMask = PacketCodec.buildGroupFilterMask();
        if (!PacketCodec.matchesFilter(airBytes, filterData, filterMask)) {
            return null;
        }
        BlePacket decoded = PacketCodec.decode(airBytes);
        if (decoded == null) {
            return null;
        }
        if (!store.recordPacket(decoded, rssiDbm, nowMs)) {
            return null;
        }
        return tracker.recordPacket(decoded, rssiDbm, nowMs);
    }

    @Test
    public void scenario1_childWalksAwayInFairAndReturns() {
        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 1);
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());

        long t = 0L;
        int seq = 0;

        // Walking close together: noisy -60 to -66 dBm -> stays NEAR with no false alarm
        int[] closeReadings = {-61, -65, -62, -67, -60, -64, -63, -66, -61, -64};
        for (int rssi : closeReadings) {
            assertNull(receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, seq++), rssi, t, store, tracker));
            assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, t).getState());
            t += 1_000L;
        }

        // Brief body-block / pocket dip (1 single packet at -86 dBm) -> Kalman + dwell blocks false FAR
        assertNull(receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, seq++), -86, t, store, tracker));
        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, t).getState());
        t += 1_000L;

        // Back to walking beside parent -> still NEAR
        assertNull(receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, seq++), -63, t, store, tracker));
        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, t).getState());
        t += 1_000L;

        // Child genuinely drifts away (~-84 to -91 dBm) -> must transition NEAR -> FAR
        MemberTransition farEvent = null;
        for (int i = 0; i < 20 && farEvent == null; i++) {
            farEvent = receiveAirPacket(
                    overTheAirBytes(GROUP_ID, 2, 0, seq++),
                    i % 2 == 0 ? -85 : -90,
                    t,
                    store,
                    tracker);
            t += 1_000L;
        }
        assertNotNull("Expected NEAR -> FAR transition as child drifts away", farEvent);
        assertEquals(MemberState.NEAR, farEvent.getPreviousState());
        assertEquals(MemberState.FAR, farEvent.getNewState());
        assertTrue(tracker.getMemberStatus(2, t).getTrendDbm() < 0.0);

        // Child disappears behind crowd / out of BLE range for 21s -> LOST fires
        long dropoutStart = t;
        assertTrue(tracker.tick(dropoutStart + 10_000L).isEmpty());
        assertTrue(tracker.tick(dropoutStart + 18_000L).isEmpty());
        List<MemberTransition> lostEvents = tracker.tick(dropoutStart + 21_000L);
        assertEquals(1, lostEvents.size());
        assertEquals(MemberState.FAR, lostEvents.get(0).getPreviousState());
        assertEquals(MemberState.LOST, lostEvents.get(0).getNewState());

        // Parent walks back and finds child right next to them (-57 dBm) -> immediate recovery to NEAR
        t = dropoutStart + 23_000L;
        MemberTransition recovered = receiveAirPacket(
                overTheAirBytes(GROUP_ID, 2, 0, seq++), -57, t, store, tracker);
        assertNotNull(recovered);
        assertEquals(MemberState.LOST, recovered.getPreviousState());
        assertEquals(MemberState.NEAR, recovered.getNewState());
        assertEquals(-57.0, tracker.getMemberStatus(2, t).getFilteredRssiDbm(), 0.001);
    }

    @Test
    public void scenario2_familyOfFourWithStrangersNoiseAndOneDriftingAway() {
        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 1);
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());

        // Inject stranger beacons, random earbud garbage, and corrupted payload
        byte[] stranger = overTheAirBytes(STRANGER_GROUP_ID, 2, 0, 1);
        byte[] garbage = new byte[] {0x01, 0x02, 0x03, 0x04};
        assertNull(receiveAirPacket(stranger, -45, 0L, store, tracker));
        assertNull(receiveAirPacket(garbage, -50, 0L, store, tracker));
        assertEquals(0, store.getMemberCount());

        // Members #2, #3, #4 stay near parent at t=0..5s
        for (long t = 0L; t <= 5_000L; t += 1_000L) {
            receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, 1), -60, t, store, tracker);
            receiveAirPacket(overTheAirBytes(GROUP_ID, 3, 0, 1), -64, t, store, tracker);
            receiveAirPacket(overTheAirBytes(GROUP_ID, 4, 0, 1), -62, t, store, tracker);
        }

        // Only Member #3 goes silent while #2 and #4 keep broadcasting
        for (long t = 6_000L; t <= 26_000L; t += 1_000L) {
            receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, 2), -61, t, store, tracker);
            receiveAirPacket(overTheAirBytes(GROUP_ID, 4, 0, 2), -63, t, store, tracker);
            List<MemberTransition> tickEvents = tracker.tick(t);
            if (t < 25_000L) {
                assertTrue("No one should be LOST before 20s silence", tickEvents.isEmpty());
            } else if (t == 25_000L) {
                assertEquals(1, tickEvents.size());
                assertEquals(3, tickEvents.get(0).getMemberId());
                assertEquals(MemberState.LOST, tickEvents.get(0).getNewState());
            }
        }

        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, 26_000L).getState());
        assertEquals(MemberState.LOST, tracker.getMemberStatus(3, 26_000L).getState());
        assertEquals(MemberState.NEAR, tracker.getMemberStatus(4, 26_000L).getState());
    }

    @Test
    public void scenario3_userMistakes_duplicateIdAndInvalidRssiAndRapidTaps() {
        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 1);
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());

        // Mistake A: Both phones accidentally set to #1
        assertNull(receiveAirPacket(overTheAirBytes(GROUP_ID, 1, 0, 5), -52, 1_000L, store, tracker));
        assertTrue(store.isDuplicateSelfIdDetected());
        assertEquals(0, store.getMemberCount());

        // Mistake B: Valid phone #2 sends readings mixed with Android RSSI=127 unavailable sentinels
        receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, 1), -63, 2_000L, store, tracker);
        assertNull(receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, 2), 127, 2_500L, store, tracker));
        assertEquals(1L, store.getRejectedRssiPackets());
        assertEquals(-63.0, tracker.getMemberStatus(2, 2_500L).getFilteredRssiDbm(), 0.001);

        // Mistake C: Impatient user rapidly taps Start/Stop repeatedly
        ScanStartGuard guard = new ScanStartGuard();
        assertTrue(guard.canStart(0L));
        guard.recordStart(0L);
        assertFalse(guard.canStart(500L)); // blocked by 2s min spacing
        assertTrue(guard.canStart(2_000L));
        guard.recordStart(2_000L);
        assertTrue(guard.canStart(4_000L));
        guard.recordStart(4_000L);
        assertTrue(guard.canStart(6_000L));
        guard.recordStart(6_000L);
        assertFalse(guard.canStart(8_000L)); // blocked by 4-in-30s cap
        assertTrue(guard.remainingCooldownMs(8_000L) > 20_000L);
    }

    @Test
    public void scenario4_bagAttenuationPresetSwitchAndMessyManualGroupCode() {
        assertEquals(Integer.valueOf(GROUP_ID), PacketCodec.parseGroupCode("  4c43 0001 "));
        assertEquals(Integer.valueOf(GROUP_ID), PacketCodec.parseGroupCode("4C43-0001"));

        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 1);
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());

        // Phone goes inside a thick backpack (-82 dBm steady) -> Normal marks FAR
        long t = 0L;
        for (int i = 0; i < 15; i++) {
            receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, i), -82, t, store, tracker);
            t += 1_000L;
        }
        assertEquals(MemberState.FAR, tracker.getMemberStatus(2, t).getState());

        // Parent switches preset to Wide (-85 / -79) -> -78 dBm held 2s returns to NEAR
        tracker.updateConfig(TrackerConfig.wide());
        for (int i = 0; i < 10; i++) {
            receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, 20 + i), -77, t, store, tracker);
            t += 1_000L;
        }
        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, t).getState());
    }

    @Test
    public void scenario5_standingOnExactThresholdDoesNotOscillate() {
        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 1);
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());

        int transitions = 0;
        long t = 0L;
        // Oscillate tightly around -74 / -77 dBm (between -78 NEAR->FAR and -72 FAR->NEAR)
        for (int i = 0; i < 60; i++) {
            int rssi = (i % 2 == 0) ? -74 : -77;
            if (receiveAirPacket(overTheAirBytes(GROUP_ID, 2, 0, i % 255), rssi, t, store, tracker) != null) {
                transitions++;
            }
            t += 1_000L;
        }
        assertEquals("Kalman + hysteresis must prevent flapping on boundary", 0, transitions);
        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, t).getState());
    }
}
