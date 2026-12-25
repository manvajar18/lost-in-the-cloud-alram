package com.manvajar.lostinthecloudalram.service;

import com.manvajar.lostinthecloudalram.ble.MemberState;
import com.manvajar.lostinthecloudalram.ble.MemberTransition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java policy deciding when to start, update, snooze, re-arm, or clear LOST/FAR alerts.
 * Keeps multiple simultaneous LOST members independent so finding one member never silences the
 * alarm while another member is still missing.
 */
public final class AlarmPolicy {

    public static final long DEFAULT_SNOOZE_DURATION_MS = 60_000L;

    public enum Action {
        NONE,
        FAR_GENTLE,
        LOST_START_OR_UPDATE,
        LOST_CLEAR
    }

    private final Set<Integer> currentlyLostMembers = new HashSet<>();
    private final Set<Integer> unacknowledgedLostMembers = new HashSet<>();
    private final Map<Integer, Long> snoozedUntilElapsedMs = new HashMap<>();

    private boolean farAlertEnabled = true;
    private boolean lostAlarmEnabled = true;
    private long snoozeDurationMs = DEFAULT_SNOOZE_DURATION_MS;

    public synchronized void reset() {
        currentlyLostMembers.clear();
        unacknowledgedLostMembers.clear();
        snoozedUntilElapsedMs.clear();
    }

    public synchronized void setFarAlertEnabled(boolean enabled) {
        this.farAlertEnabled = enabled;
    }

    public synchronized boolean isFarAlertEnabled() {
        return farAlertEnabled;
    }

    public synchronized void setLostAlarmEnabled(boolean enabled) {
        this.lostAlarmEnabled = enabled;
        if (!enabled) {
            unacknowledgedLostMembers.clear();
        }
    }

    public synchronized boolean isLostAlarmEnabled() {
        return lostAlarmEnabled;
    }

    public synchronized void setSnoozeDurationMs(long durationMs) {
        if (durationMs <= 0L) {
            throw new IllegalArgumentException("snoozeDurationMs must be positive");
        }
        this.snoozeDurationMs = durationMs;
    }

    public synchronized Action onTransition(MemberTransition transition, long nowElapsedMs) {
        if (transition == null) {
            return Action.NONE;
        }
        int memberId = transition.getMemberId();
        MemberState next = transition.getNewState();
        MemberState prev = transition.getPreviousState();

        if (next == MemberState.LOST) {
            currentlyLostMembers.add(memberId);
            snoozedUntilElapsedMs.remove(memberId);
            if (!lostAlarmEnabled) {
                return Action.NONE;
            }
            unacknowledgedLostMembers.add(memberId);
            return Action.LOST_START_OR_UPDATE;
        }

        if (prev == MemberState.LOST) {
            currentlyLostMembers.remove(memberId);
            snoozedUntilElapsedMs.remove(memberId);
            boolean removed = unacknowledgedLostMembers.remove(memberId);
            if (removed) {
                return unacknowledgedLostMembers.isEmpty()
                        ? Action.LOST_CLEAR
                        : Action.LOST_START_OR_UPDATE;
            }
            return Action.NONE;
        }

        if (next == MemberState.FAR && prev == MemberState.NEAR && farAlertEnabled) {
            return Action.FAR_GENTLE;
        }

        return Action.NONE;
    }

    /**
     * Checks whether any snoozed member is still LOST after its snooze window expires.
     */
    public synchronized Action tick(long nowElapsedMs) {
        if (!lostAlarmEnabled || snoozedUntilElapsedMs.isEmpty()) {
            return Action.NONE;
        }
        boolean rearmed = false;
        List<Integer> expired = new ArrayList<>();
        for (Map.Entry<Integer, Long> entry : snoozedUntilElapsedMs.entrySet()) {
            if (nowElapsedMs >= entry.getValue()) {
                expired.add(entry.getKey());
            }
        }
        for (int memberId : expired) {
            snoozedUntilElapsedMs.remove(memberId);
            if (currentlyLostMembers.contains(memberId)) {
                unacknowledgedLostMembers.add(memberId);
                rearmed = true;
            }
        }
        return rearmed ? Action.LOST_START_OR_UPDATE : Action.NONE;
    }

    /** Silences the alarm now and re-arms automatically after {@code snoozeDurationMs} if still LOST. */
    public synchronized void snoozeAll(long nowElapsedMs) {
        long until = nowElapsedMs + snoozeDurationMs;
        for (int memberId : unacknowledgedLostMembers) {
            if (currentlyLostMembers.contains(memberId)) {
                snoozedUntilElapsedMs.put(memberId, until);
            }
        }
        unacknowledgedLostMembers.clear();
    }

    /** Acknowledges currently LOST members so the alarm stops until a new LOST event occurs. */
    public synchronized void acknowledgeAll() {
        unacknowledgedLostMembers.clear();
        snoozedUntilElapsedMs.clear();
    }

    public synchronized boolean shouldRingLostAlarm() {
        return lostAlarmEnabled && !unacknowledgedLostMembers.isEmpty();
    }

    public synchronized boolean hasActiveSnooze() {
        return !snoozedUntilElapsedMs.isEmpty();
    }

    public synchronized List<Integer> getUnacknowledgedLostIdsSorted() {
        List<Integer> ids = new ArrayList<>(unacknowledgedLostMembers);
        Collections.sort(ids);
        return ids;
    }
}
