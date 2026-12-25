package com.manvajar.lostinthecloudalram.ble;

/**
 * Immutable status snapshot combining raw packet metadata with Kalman-smoothed RSSI and state.
 */
public final class MemberStatus {

    private final int memberId;
    private final MemberState state;
    private final int rawRssiDbm;
    private final double filteredRssiDbm;
    private final double trendDbm;
    private final long packetCount;
    private final int lastSequence;
    private final boolean sos;
    private final boolean lowBattery;
    private final long lastSeenElapsedMs;
    private final long stateChangedElapsedMs;

    public MemberStatus(
            int memberId,
            MemberState state,
            int rawRssiDbm,
            double filteredRssiDbm,
            double trendDbm,
            long packetCount,
            int lastSequence,
            boolean sos,
            boolean lowBattery,
            long lastSeenElapsedMs,
            long stateChangedElapsedMs) {
        this.memberId = memberId;
        this.state = state;
        this.rawRssiDbm = rawRssiDbm;
        this.filteredRssiDbm = filteredRssiDbm;
        this.trendDbm = trendDbm;
        this.packetCount = packetCount;
        this.lastSequence = lastSequence;
        this.sos = sos;
        this.lowBattery = lowBattery;
        this.lastSeenElapsedMs = lastSeenElapsedMs;
        this.stateChangedElapsedMs = stateChangedElapsedMs;
    }

    public int getMemberId() {
        return memberId;
    }

    public MemberState getState() {
        return state;
    }

    public int getRawRssiDbm() {
        return rawRssiDbm;
    }

    public double getFilteredRssiDbm() {
        return filteredRssiDbm;
    }

    /** Positive means getting closer/warmer over the recent window; negative means moving away. */
    public double getTrendDbm() {
        return trendDbm;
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

    public long getStateChangedElapsedMs() {
        return stateChangedElapsedMs;
    }

    public double getAgeSeconds(long nowElapsedMs) {
        long deltaMs = Math.max(0L, nowElapsedMs - lastSeenElapsedMs);
        return deltaMs / 1000.0;
    }
}
