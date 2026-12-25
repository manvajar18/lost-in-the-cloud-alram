package com.manvajar.lostinthecloudalram.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java tracker for remote SOS broadcast flags.
 *
 * <p>Safety rule: once a remote member sends {@code SOS = true}, their SOS badge stays active even
 * if their BLE signal subsequently drops out (LOST). It clears only when they explicitly send
 * {@code SOS = false} (or the user resets the session). Acknowledging silences the siren locally
 * without hiding the active SOS banner.
 */
public final class SosPolicy {

    public enum Action {
        NONE,
        SOS_START_OR_UPDATE,
        SOS_CLEAR
    }

    private final Set<Integer> activeSosMembers = new HashSet<>();
    private final Set<Integer> unacknowledgedSosMembers = new HashSet<>();

    public synchronized void reset() {
        activeSosMembers.clear();
        unacknowledgedSosMembers.clear();
    }

    public synchronized Action onPacket(int memberId, boolean sosFlag) {
        if (sosFlag) {
            boolean newlyActive = activeSosMembers.add(memberId);
            if (newlyActive) {
                unacknowledgedSosMembers.add(memberId);
                return Action.SOS_START_OR_UPDATE;
            }
            return Action.NONE;
        }

        boolean removedActive = activeSosMembers.remove(memberId);
        boolean removedUnack = unacknowledgedSosMembers.remove(memberId);
        if (removedActive || removedUnack) {
            if (unacknowledgedSosMembers.isEmpty()) {
                return Action.SOS_CLEAR;
            }
            return Action.SOS_START_OR_UPDATE;
        }
        return Action.NONE;
    }

    public synchronized void acknowledgeAll() {
        unacknowledgedSosMembers.clear();
    }

    public synchronized boolean shouldRingSosAlarm() {
        return !unacknowledgedSosMembers.isEmpty();
    }

    public synchronized boolean hasActiveSos() {
        return !activeSosMembers.isEmpty();
    }

    public synchronized List<Integer> getActiveSosIdsSorted() {
        List<Integer> list = new ArrayList<>(activeSosMembers);
        Collections.sort(list);
        return list;
    }

    public synchronized List<Integer> getUnacknowledgedSosIdsSorted() {
        List<Integer> list = new ArrayList<>(unacknowledgedSosMembers);
        Collections.sort(list);
        return list;
    }
}
