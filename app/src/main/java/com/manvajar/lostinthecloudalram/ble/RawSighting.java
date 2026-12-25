package com.manvajar.lostinthecloudalram.ble;

/**
 * Immutable snapshot of the most recent valid BLE packet received from a group member.
 */
public final class RawSighting {

    private final int memberId;
    private final int lastRssiDbm;
    private final long packetCount;
    private final int lastSequence;
    private final boolean sos;
    private final boolean lowBattery;
    private final long lastSeenElapsedMs;

    public RawSighting(
            int memberId,
            int lastRssiDbm,
            long packetCount,
            int lastSequence,
            boolean sos,
            boolean lowBattery,
            long lastSeenElapsedMs) {
        this.memberId = memberId;
        this.lastRssiDbm = lastRssiDbm;
        this.packetCount = packetCount;
        this.lastSequence = lastSequence;
        this.sos = sos;
        this.lowBattery = lowBattery;
        this.lastSeenElapsedMs = lastSeenElapsedMs;
    }

    public int getMemberId() {
        return memberId;
    }

    public int getLastRssiDbm() {
        return lastRssiDbm;
    }

    public long getPacketCount() {
        return packetCount;
    }

    public int getLastSequence() {
        return lastSequence;
    }

    public boolean isSos() {
        return sos;
    }

    public boolean isLowBattery() {
        return lowBattery;
    }

    public long getLastSeenElapsedMs() {
        return lastSeenElapsedMs;
    }

    public double getAgeSeconds(long nowElapsedMs) {
        long deltaMs = Math.max(0L, nowElapsedMs - lastSeenElapsedMs);
        return deltaMs / 1000.0;
    }
}
