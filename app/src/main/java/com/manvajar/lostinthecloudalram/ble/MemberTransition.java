package com.manvajar.lostinthecloudalram.ble;

/**
 * Immutable event emitted whenever a member changes between NEAR, FAR, and LOST.
 */
public final class MemberTransition {

    private final int memberId;
    private final MemberState previousState;
    private final MemberState newState;
    private final int rawRssiDbm;
    private final double filteredRssiDbm;
    private final long elapsedMs;

    public MemberTransition(
            int memberId,
            MemberState previousState,
            MemberState newState,
            int rawRssiDbm,
            double filteredRssiDbm,
            long elapsedMs) {
        this.memberId = memberId;
        this.previousState = previousState;
        this.newState = newState;
        this.rawRssiDbm = rawRssiDbm;
        this.filteredRssiDbm = filteredRssiDbm;
        this.elapsedMs = elapsedMs;
    }

    public int getMemberId() {
        return memberId;
    }

    public MemberState getPreviousState() {
        return previousState;
    }

    public MemberState getNewState() {
        return newState;
    }

    public int getRawRssiDbm() {
        return rawRssiDbm;
    }

    public double getFilteredRssiDbm() {
        return filteredRssiDbm;
    }

    public long getElapsedMs() {
        return elapsedMs;
    }
}
