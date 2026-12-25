package com.manvajar.lostinthecloudalram.ble;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java thread-safe store of raw BLE sightings for the active group.
 * Rejects invalid RSSI sentinels (127) and flags duplicate self member IDs.
 */
public final class RawSightingStore {

    public static final int INVALID_RSSI_SENTINEL = 127;
    public static final int MIN_VALID_RSSI_DBM = -127;
    public static final int MAX_VALID_RSSI_DBM = 20;

    private final Map<Integer, RawSighting> sightingsByMember = new HashMap<>();
    private int activeGroupId;
    private int selfMemberId;
    private boolean duplicateSelfIdDetected;
    private long totalValidPackets;
    private long rejectedRssiPackets;

    public synchronized void reset(int groupId, int selfMemberId) {
        this.activeGroupId = groupId;
        this.selfMemberId = selfMemberId;
        this.sightingsByMember.clear();
        this.duplicateSelfIdDetected = false;
        this.totalValidPackets = 0L;
        this.rejectedRssiPackets = 0L;
    }

    /**
     * Records a decoded BLE packet if it belongs to the active group and has a plausible RSSI.
     *
     * @return {@code true} if the packet updated a remote member sighting.
     */
    public synchronized boolean recordPacket(BlePacket packet, int rssiDbm, long nowElapsedMs) {
        if (packet == null || packet.getGroupId() != activeGroupId) {
            return false;
        }
        if (rssiDbm == INVALID_RSSI_SENTINEL
                || rssiDbm < MIN_VALID_RSSI_DBM
                || rssiDbm > MAX_VALID_RSSI_DBM) {
            rejectedRssiPackets++;
            return false;
        }
        if (packet.getMemberId() == selfMemberId) {
            duplicateSelfIdDetected = true;
            return false;
        }

        totalValidPackets++;
        RawSighting previous = sightingsByMember.get(packet.getMemberId());
        long count = previous != null ? previous.getPacketCount() + 1L : 1L;
        RawSighting updated = new RawSighting(
                packet.getMemberId(),
                rssiDbm,
                count,
                packet.getSequence(),
                packet.isSos(),
                packet.isLowBattery(),
                nowElapsedMs);
        sightingsByMember.put(packet.getMemberId(), updated);
        return true;
    }

    public synchronized List<RawSighting> getSnapshotSorted() {
        List<RawSighting> list = new ArrayList<>(sightingsByMember.values());
        list.sort(Comparator.comparingInt(RawSighting::getMemberId));
        return list;
    }

    public synchronized int getMemberCount() {
        return sightingsByMember.size();
    }

    public synchronized long getTotalValidPackets() {
        return totalValidPackets;
    }

    public synchronized long getRejectedRssiPackets() {
        return rejectedRssiPackets;
    }

    public synchronized boolean isDuplicateSelfIdDetected() {
        return duplicateSelfIdDetected;
    }
}
