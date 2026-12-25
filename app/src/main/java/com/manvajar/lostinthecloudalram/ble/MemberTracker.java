package com.manvajar.lostinthecloudalram.ble;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java thread-safe proximity state machine assigning NEAR, FAR, or LOST per group member.
 *
 * <p>Uses {@link SignalFilter} for RSSI smoothing, hysteresis + dwell time to avoid boundary
 * flapping, and an independent {@link #tick(long)} dead-man check so silent dropouts always move
 * to {@link MemberState#LOST} even when no packets arrive.
 */
public final class MemberTracker {

    private static final long TREND_WINDOW_MS = 5_000L;

    private static final class TrendSample {
        final long elapsedMs;
        final double filteredRssiDbm;

        TrendSample(long elapsedMs, double filteredRssiDbm) {
            this.elapsedMs = elapsedMs;
            this.filteredRssiDbm = filteredRssiDbm;
        }
    }

    private static final class TrackedMember {
        final int memberId;
        SignalFilter filter;
        final Deque<TrendSample> trendSamples = new ArrayDeque<>();
        MemberState state;
        int lastRawRssiDbm;
        double lastFilteredRssiDbm;
        long packetCount;
        int lastSequence;
        boolean sos;
        boolean lowBattery;
        long lastSeenElapsedMs;
        long stateChangedElapsedMs;
        long pendingWeakSinceMs = -1L;
        long pendingStrongSinceMs = -1L;

        TrackedMember(int memberId, TrackerConfig config) {
            this.memberId = memberId;
            this.filter = new SignalFilter(config.processNoiseQ, config.measurementNoiseR);
        }

        void rebuildFilterKeepingEstimate(TrackerConfig config) {
            this.filter = new SignalFilter(config.processNoiseQ, config.measurementNoiseR);
            if (packetCount > 0L) {
                this.filter.update((int) Math.round(lastFilteredRssiDbm));
            }
        }
    }

    private final Map<Integer, TrackedMember> members = new HashMap<>();
    private TrackerConfig config;

    public MemberTracker(TrackerConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
        this.config = config;
    }

    public synchronized void reset() {
        members.clear();
    }

    public synchronized TrackerConfig getConfig() {
        return config;
    }

    public synchronized void updateConfig(TrackerConfig newConfig) {
        if (newConfig == null) {
            throw new IllegalArgumentException("newConfig must not be null");
        }
        boolean noiseChanged = newConfig.processNoiseQ != config.processNoiseQ
                || newConfig.measurementNoiseR != config.measurementNoiseR;
        this.config = newConfig;
        for (TrackedMember member : members.values()) {
            member.pendingWeakSinceMs = -1L;
            member.pendingStrongSinceMs = -1L;
            if (noiseChanged) {
                member.rebuildFilterKeepingEstimate(newConfig);
            }
        }
    }

    /**
     * Feeds one already-validated packet (from {@link RawSightingStore}) into the state machine.
     *
     * @return transition event if the member changed state, or {@code null} otherwise.
     */
    public synchronized MemberTransition recordPacket(
            BlePacket packet,
            int rawRssiDbm,
            long nowElapsedMs) {
        if (packet == null || !SignalFilter.isValidRssi(rawRssiDbm)) {
            return null;
        }

        TrackedMember member = members.get(packet.getMemberId());
        boolean isFirstSighting = member == null;
        if (isFirstSighting) {
            member = new TrackedMember(packet.getMemberId(), config);
            members.put(packet.getMemberId(), member);
        }

        boolean wasLost = !isFirstSighting && member.state == MemberState.LOST;
        if (wasLost) {
            // Re-seed filter on return from LOST so old pre-dropout RSSI doesn't drag recovery.
            member.filter.reset();
            member.trendSamples.clear();
            member.pendingWeakSinceMs = -1L;
            member.pendingStrongSinceMs = -1L;
        }

        double filtered = member.filter.update(rawRssiDbm);
        member.lastRawRssiDbm = rawRssiDbm;
        member.lastFilteredRssiDbm = filtered;
        member.packetCount++;
        member.lastSequence = packet.getSequence();
        member.sos = packet.isSos();
        member.lowBattery = packet.isLowBattery();
        member.lastSeenElapsedMs = nowElapsedMs;
        pushTrendSample(member, nowElapsedMs, filtered);

        if (isFirstSighting) {
            member.state = filtered >= config.nearToFarRssiDbm ? MemberState.NEAR : MemberState.FAR;
            member.stateChangedElapsedMs = nowElapsedMs;
            return null;
        }

        if (wasLost) {
            MemberState next = filtered >= config.farToNearRssiDbm
                    ? MemberState.NEAR
                    : MemberState.FAR;
            member.state = next;
            member.stateChangedElapsedMs = nowElapsedMs;
            return new MemberTransition(
                    member.memberId,
                    MemberState.LOST,
                    next,
                    rawRssiDbm,
                    filtered,
                    nowElapsedMs);
        }

        return evaluateRssiState(member, filtered, rawRssiDbm, nowElapsedMs);
    }

    /**
     * Evaluates dead-man LOST timeouts independently of incoming packets.
     * Should be called periodically (e.g., once per second) even while the screen is off.
     */
    public synchronized List<MemberTransition> tick(long nowElapsedMs) {
        List<MemberTransition> transitions = new ArrayList<>();
        for (TrackedMember member : members.values()) {
            if (member.state == MemberState.LOST) {
                continue;
            }
            long silentMs = nowElapsedMs - member.lastSeenElapsedMs;
            if (silentMs >= config.lostTimeoutMs) {
                MemberState previous = member.state;
                member.state = MemberState.LOST;
                member.pendingWeakSinceMs = -1L;
                member.pendingStrongSinceMs = -1L;
                member.stateChangedElapsedMs = nowElapsedMs;
                transitions.add(new MemberTransition(
                        member.memberId,
                        previous,
                        MemberState.LOST,
                        member.lastRawRssiDbm,
                        member.lastFilteredRssiDbm,
                        nowElapsedMs));
            }
        }
        return transitions;
    }

    public synchronized List<MemberStatus> getSnapshotsSorted(long nowElapsedMs) {
        List<MemberStatus> list = new ArrayList<>(members.size());
        for (TrackedMember member : members.values()) {
            pruneTrendSamples(member, nowElapsedMs);
            double trend = computeTrend(member);
            list.add(new MemberStatus(
                    member.memberId,
                    member.state,
                    member.lastRawRssiDbm,
                    member.lastFilteredRssiDbm,
                    trend,
                    member.packetCount,
                    member.lastSequence,
                    member.sos,
                    member.lowBattery,
                    member.lastSeenElapsedMs,
                    member.stateChangedElapsedMs));
        }
        list.sort(Comparator.comparingInt(MemberStatus::getMemberId));
        return list;
    }

    public synchronized MemberStatus getMemberStatus(int memberId, long nowElapsedMs) {
        TrackedMember member = members.get(memberId);
        if (member == null) {
            return null;
        }
        pruneTrendSamples(member, nowElapsedMs);
        return new MemberStatus(
                member.memberId,
                member.state,
                member.lastRawRssiDbm,
                member.lastFilteredRssiDbm,
                computeTrend(member),
                member.packetCount,
                member.lastSequence,
                member.sos,
                member.lowBattery,
                member.lastSeenElapsedMs,
                member.stateChangedElapsedMs);
    }

    private MemberTransition evaluateRssiState(
            TrackedMember member,
            double filtered,
            int rawRssiDbm,
            long nowElapsedMs) {
        if (member.state == MemberState.NEAR) {
            member.pendingStrongSinceMs = -1L;
            if (filtered <= config.nearToFarRssiDbm) {
                if (member.pendingWeakSinceMs < 0L) {
                    member.pendingWeakSinceMs = nowElapsedMs;
                }
                if (nowElapsedMs - member.pendingWeakSinceMs >= config.farDwellMs) {
                    member.state = MemberState.FAR;
                    member.pendingWeakSinceMs = -1L;
                    member.stateChangedElapsedMs = nowElapsedMs;
                    return new MemberTransition(
                            member.memberId,
                            MemberState.NEAR,
                            MemberState.FAR,
                            rawRssiDbm,
                            filtered,
                            nowElapsedMs);
                }
            } else {
                member.pendingWeakSinceMs = -1L;
            }
        } else if (member.state == MemberState.FAR) {
            member.pendingWeakSinceMs = -1L;
            if (filtered >= config.farToNearRssiDbm) {
                if (member.pendingStrongSinceMs < 0L) {
                    member.pendingStrongSinceMs = nowElapsedMs;
                }
                if (nowElapsedMs - member.pendingStrongSinceMs >= config.nearDwellMs) {
                    member.state = MemberState.NEAR;
                    member.pendingStrongSinceMs = -1L;
                    member.stateChangedElapsedMs = nowElapsedMs;
                    return new MemberTransition(
                            member.memberId,
                            MemberState.FAR,
                            MemberState.NEAR,
                            rawRssiDbm,
                            filtered,
                            nowElapsedMs);
                }
            } else {
                member.pendingStrongSinceMs = -1L;
            }
        }
        return null;
    }

    private static void pushTrendSample(TrackedMember member, long nowElapsedMs, double filtered) {
        member.trendSamples.addLast(new TrendSample(nowElapsedMs, filtered));
        pruneTrendSamples(member, nowElapsedMs);
    }

    private static void pruneTrendSamples(TrackedMember member, long nowElapsedMs) {
        while (member.trendSamples.size() > 1) {
            TrendSample oldest = member.trendSamples.peekFirst();
            if (nowElapsedMs - oldest.elapsedMs > TREND_WINDOW_MS) {
                member.trendSamples.removeFirst();
            } else {
                break;
            }
        }
    }

    private static double computeTrend(TrackedMember member) {
        if (member.trendSamples.size() < 2) {
            return 0.0;
        }
        TrendSample oldest = member.trendSamples.peekFirst();
        TrendSample newest = member.trendSamples.peekLast();
        return newest.filteredRssiDbm - oldest.filteredRssiDbm;
    }
}
