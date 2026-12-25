package com.manvajar.lostinthecloudalram.ble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class RawSightingStoreTest {

    private static final int GROUP_ID = 0x4C430001;
    private static final int OTHER_GROUP_ID = 0x4C430002;

    @Test
    public void recordsValidPacketsSortedByMemberIdAndTracksCount() {
        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 1);

        assertTrue(store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 3, 0, -70, 10), -70, 1_000L));
        assertTrue(store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 2, 0, -60, 5), -60, 1_500L));
        assertTrue(store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 2, BlePacket.FLAG_SOS, -55, 6), -55, 2_000L));

        List<RawSighting> list = store.getSnapshotSorted();
        assertEquals(2, list.size());
        assertEquals(2, list.get(0).getMemberId());
        assertEquals(-55, list.get(0).getLastRssiDbm());
        assertEquals(2L, list.get(0).getPacketCount());
        assertEquals(6, list.get(0).getLastSequence());
        assertTrue(list.get(0).isSos());
        assertEquals(1.5, list.get(0).getAgeSeconds(3_500L), 0.001);

        assertEquals(3, list.get(1).getMemberId());
        assertEquals(1L, list.get(1).getPacketCount());
        assertEquals(3L, store.getTotalValidPackets());
        assertFalse(store.isDuplicateSelfIdDetected());
    }

    @Test
    public void rejectsOtherGroupAndInvalidRssiSentinel() {
        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 1);

        assertFalse(store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, OTHER_GROUP_ID, 2, 0, -60, 1), -60, 1_000L));
        assertFalse(store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 2, 0, 0, 1), 127, 1_000L));
        assertFalse(store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 2, 0, 0, 2), -128, 1_000L));
        assertFalse(store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 2, 0, 0, 3), 21, 1_000L));

        assertEquals(0, store.getMemberCount());
        assertEquals(0L, store.getTotalValidPackets());
        assertEquals(3L, store.getRejectedRssiPackets());
    }

    @Test
    public void flagsDuplicateSelfMemberIdWithoutAddingToList() {
        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 2);

        assertFalse(store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 2, 0, -50, 9), -50, 1_000L));
        assertTrue(store.isDuplicateSelfIdDetected());
        assertEquals(0, store.getMemberCount());
    }

    @Test
    public void resetClearsPreviousSession() {
        RawSightingStore store = new RawSightingStore();
        store.reset(GROUP_ID, 1);
        store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 2, 0, -62, 1), -62, 1_000L);
        store.recordPacket(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, GROUP_ID, 1, 0, -50, 2), -50, 1_000L);

        store.reset(OTHER_GROUP_ID, 3);
        assertEquals(0, store.getMemberCount());
        assertEquals(0L, store.getTotalValidPackets());
        assertFalse(store.isDuplicateSelfIdDetected());
    }
}
