package com.manvajar.lostinthecloudalram.ble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class MemberTrackerTest {

    private static final int GROUP_ID = 0x4C430001;

    private static BlePacket packet(int memberId, int seq) {
        return new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, memberId, 0, 0, seq);
    }

    @Test
    public void coldStartAssignsNearOrFarWithoutSpuriousTransition() {
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());

        assertNull(tracker.recordPacket(packet(2, 1), -60, 1_000L));
        assertNull(tracker.recordPacket(packet(3, 1), -85, 1_000L));

        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, 1_000L).getState());
        assertEquals(MemberState.FAR, tracker.getMemberStatus(3, 1_000L).getState());
    }

    @Test
    public void singleWeakSpikeDoesNotTriggerFarBeforeDwellTime() {
        TrackerConfig cfg = new TrackerConfig("Test", -78.0, -72.0, 3_000L, 2_000L, 20_000L, 1.0, 1.0);
        MemberTracker tracker = new MemberTracker(cfg);

        tracker.recordPacket(packet(2, 1), -60, 0L);
        assertNull(tracker.recordPacket(packet(2, 2), -85, 1_000L));
        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, 1_000L).getState());

        // Bounces back strong before 3s dwell completes
        assertNull(tracker.recordPacket(packet(2, 3), -62, 2_500L));
        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, 2_500L).getState());
    }

    @Test
    public void sustainedWeakTransitionsToFarAndHysteresisPreventsFlapping() {
        TrackerConfig cfg = new TrackerConfig("Test", -78.0, -72.0, 3_000L, 2_000L, 20_000L, 10.0, 1.0);
        MemberTracker tracker = new MemberTracker(cfg);

        tracker.recordPacket(packet(2, 1), -60, 0L);
        assertNull(tracker.recordPacket(packet(2, 2), -82, 1_000L));
        assertNull(tracker.recordPacket(packet(2, 3), -82, 3_000L));

        MemberTransition toFar = tracker.recordPacket(packet(2, 4), -82, 4_000L);
        assertNotNull(toFar);
        assertEquals(MemberState.NEAR, toFar.getPreviousState());
        assertEquals(MemberState.FAR, toFar.getNewState());

        // Signal inside hysteresis band (-75) must stay FAR
        assertNull(tracker.recordPacket(packet(2, 5), -75, 5_000L));
        assertNull(tracker.recordPacket(packet(2, 6), -75, 9_000L));
        assertEquals(MemberState.FAR, tracker.getMemberStatus(2, 9_000L).getState());

        // Strong signal above -72 held for 2s moves back to NEAR
        assertNull(tracker.recordPacket(packet(2, 7), -65, 10_000L));
        MemberTransition toNear = tracker.recordPacket(packet(2, 8), -65, 12_000L);
        assertNotNull(toNear);
        assertEquals(MemberState.FAR, toNear.getPreviousState());
        assertEquals(MemberState.NEAR, toNear.getNewState());
    }

    @Test
    public void deadManTickMarksMemberLostWithoutIncomingPackets() {
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());
        tracker.recordPacket(packet(2, 1), -60, 1_000L);

        assertTrue(tracker.tick(15_000L).isEmpty());
        assertEquals(MemberState.NEAR, tracker.getMemberStatus(2, 15_000L).getState());

        List<MemberTransition> transitions = tracker.tick(21_000L);
        assertEquals(1, transitions.size());
        assertEquals(MemberState.NEAR, transitions.get(0).getPreviousState());
        assertEquals(MemberState.LOST, transitions.get(0).getNewState());
        assertEquals(MemberState.LOST, tracker.getMemberStatus(2, 21_000L).getState());

        // Second tick must not emit duplicate LOST event
        assertTrue(tracker.tick(25_000L).isEmpty());
    }

    @Test
    public void recoveryFromLostReseedsFilterImmediately() {
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());
        tracker.recordPacket(packet(2, 1), -90, 0L);
        assertEquals(MemberState.FAR, tracker.getMemberStatus(2, 0L).getState());

        tracker.tick(21_000L);
        assertEquals(MemberState.LOST, tracker.getMemberStatus(2, 21_000L).getState());

        MemberTransition recovered = tracker.recordPacket(packet(2, 2), -58, 22_000L);
        assertNotNull(recovered);
        assertEquals(MemberState.LOST, recovered.getPreviousState());
        assertEquals(MemberState.NEAR, recovered.getNewState());
        assertEquals(-58.0, tracker.getMemberStatus(2, 22_000L).getFilteredRssiDbm(), 0.001);
    }

    @Test
    public void trendReflectsApproachingAndMovingAway() {
        TrackerConfig cfg = new TrackerConfig("Test", -78.0, -72.0, 3_000L, 2_000L, 20_000L, 10.0, 1.0);
        MemberTracker tracker = new MemberTracker(cfg);

        tracker.recordPacket(packet(2, 1), -80, 1_000L);
        tracker.recordPacket(packet(2, 2), -65, 3_000L);
        assertTrue(tracker.getMemberStatus(2, 3_000L).getTrendDbm() > 5.0);

        tracker.recordPacket(packet(2, 3), -85, 7_000L);
        assertTrue(tracker.getMemberStatus(2, 7_000L).getTrendDbm() < -5.0);
    }

    @Test
    public void updateConfigAndResetWorkCleanly() {
        MemberTracker tracker = new MemberTracker(TrackerConfig.normal());
        tracker.recordPacket(packet(2, 1), -60, 1_000L);

        tracker.updateConfig(TrackerConfig.close());
        assertEquals("Close", tracker.getConfig().presetName);
        assertEquals(1, tracker.getSnapshotsSorted(1_000L).size());

        tracker.reset();
        assertTrue(tracker.getSnapshotsSorted(1_000L).isEmpty());
    }
}
