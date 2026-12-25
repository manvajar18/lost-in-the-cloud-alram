package com.manvajar.lostinthecloudalram.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.manvajar.lostinthecloudalram.ble.MemberState;
import com.manvajar.lostinthecloudalram.ble.MemberTransition;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class AlarmPolicyTest {

    private static MemberTransition transition(int memberId, MemberState from, MemberState to, long t) {
        return new MemberTransition(memberId, from, to, -85, -85.0, t);
    }

    @Test
    public void farAndLostRespectEnableFlags() {
        AlarmPolicy policy = new AlarmPolicy();

        assertEquals(AlarmPolicy.Action.FAR_GENTLE,
                policy.onTransition(transition(2, MemberState.NEAR, MemberState.FAR, 1_000L), 1_000L));
        assertEquals(AlarmPolicy.Action.NONE,
                policy.onTransition(transition(2, MemberState.FAR, MemberState.NEAR, 2_000L), 2_000L));

        policy.setFarAlertEnabled(false);
        assertEquals(AlarmPolicy.Action.NONE,
                policy.onTransition(transition(2, MemberState.NEAR, MemberState.FAR, 3_000L), 3_000L));

        policy.setLostAlarmEnabled(false);
        assertEquals(AlarmPolicy.Action.NONE,
                policy.onTransition(transition(2, MemberState.FAR, MemberState.LOST, 4_000L), 4_000L));
        assertFalse(policy.shouldRingLostAlarm());
    }

    @Test
    public void findingOneLostMemberKeepsAlarmRingingWhileAnotherIsStillLost() {
        AlarmPolicy policy = new AlarmPolicy();

        assertEquals(AlarmPolicy.Action.LOST_START_OR_UPDATE,
                policy.onTransition(transition(2, MemberState.NEAR, MemberState.LOST, 1_000L), 1_000L));
        assertEquals(AlarmPolicy.Action.LOST_START_OR_UPDATE,
                policy.onTransition(transition(3, MemberState.FAR, MemberState.LOST, 2_000L), 2_000L));
        assertEquals(Arrays.asList(2, 3), policy.getUnacknowledgedLostIdsSorted());

        // Member #2 returns, #3 still LOST -> update notification, keep ringing
        assertEquals(AlarmPolicy.Action.LOST_START_OR_UPDATE,
                policy.onTransition(transition(2, MemberState.LOST, MemberState.NEAR, 5_000L), 5_000L));
        assertTrue(policy.shouldRingLostAlarm());
        assertEquals(Collections.singletonList(3), policy.getUnacknowledgedLostIdsSorted());

        // Member #3 returns -> clear alarm
        assertEquals(AlarmPolicy.Action.LOST_CLEAR,
                policy.onTransition(transition(3, MemberState.LOST, MemberState.FAR, 8_000L), 8_000L));
        assertFalse(policy.shouldRingLostAlarm());
    }

    @Test
    public void snoozeSilencesAndRearmsAfterExpiryIfStillLost() {
        AlarmPolicy policy = new AlarmPolicy();
        policy.setSnoozeDurationMs(60_000L);

        policy.onTransition(transition(2, MemberState.NEAR, MemberState.LOST, 10_000L), 10_000L);
        assertTrue(policy.shouldRingLostAlarm());

        policy.snoozeAll(10_000L);
        assertFalse(policy.shouldRingLostAlarm());
        assertTrue(policy.hasActiveSnooze());

        assertEquals(AlarmPolicy.Action.NONE, policy.tick(50_000L));
        assertEquals(AlarmPolicy.Action.LOST_START_OR_UPDATE, policy.tick(70_000L));
        assertTrue(policy.shouldRingLostAlarm());
    }

    @Test
    public void recoveringDuringSnoozePreventsFalseRearm() {
        AlarmPolicy policy = new AlarmPolicy();
        policy.setSnoozeDurationMs(60_000L);

        policy.onTransition(transition(2, MemberState.NEAR, MemberState.LOST, 0L), 0L);
        policy.snoozeAll(0L);

        assertEquals(AlarmPolicy.Action.NONE,
                policy.onTransition(transition(2, MemberState.LOST, MemberState.NEAR, 20_000L), 20_000L));
        assertFalse(policy.hasActiveSnooze());
        assertEquals(AlarmPolicy.Action.NONE, policy.tick(90_000L));
        assertFalse(policy.shouldRingLostAlarm());
    }

    @Test
    public void acknowledgeAllSilencesUntilNewLostEvent() {
        AlarmPolicy policy = new AlarmPolicy();
        policy.onTransition(transition(2, MemberState.NEAR, MemberState.LOST, 1_000L), 1_000L);
        policy.acknowledgeAll();

        assertFalse(policy.shouldRingLostAlarm());
        assertFalse(policy.hasActiveSnooze());
        assertEquals(AlarmPolicy.Action.NONE, policy.tick(120_000L));

        assertEquals(AlarmPolicy.Action.LOST_START_OR_UPDATE,
                policy.onTransition(transition(3, MemberState.NEAR, MemberState.LOST, 130_000L), 130_000L));
        assertTrue(policy.shouldRingLostAlarm());
    }
}
