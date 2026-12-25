package com.manvajar.lostinthecloudalram.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class SosPolicyTest {

    @Test
    public void triggersOnceOnNewSosAndIgnoresRepeatedSosPackets() {
        SosPolicy policy = new SosPolicy();

        assertEquals(SosPolicy.Action.SOS_START_OR_UPDATE, policy.onPacket(2, true));
        assertTrue(policy.shouldRingSosAlarm());
        assertEquals(Collections.singletonList(2), policy.getActiveSosIdsSorted());

        // Repeated SOS packets while still active must not re-trigger start alert
        assertEquals(SosPolicy.Action.NONE, policy.onPacket(2, true));
    }

    @Test
    public void multipleSosSendersStayIndependent() {
        SosPolicy policy = new SosPolicy();

        assertEquals(SosPolicy.Action.SOS_START_OR_UPDATE, policy.onPacket(2, true));
        assertEquals(SosPolicy.Action.SOS_START_OR_UPDATE, policy.onPacket(3, true));
        assertEquals(Arrays.asList(2, 3), policy.getUnacknowledgedSosIdsSorted());

        // #2 cancels SOS, #3 is still in SOS -> keep ringing
        assertEquals(SosPolicy.Action.SOS_START_OR_UPDATE, policy.onPacket(2, false));
        assertTrue(policy.shouldRingSosAlarm());
        assertEquals(Collections.singletonList(3), policy.getUnacknowledgedSosIdsSorted());

        // #3 cancels -> clear siren
        assertEquals(SosPolicy.Action.SOS_CLEAR, policy.onPacket(3, false));
        assertFalse(policy.shouldRingSosAlarm());
        assertFalse(policy.hasActiveSos());
    }

    @Test
    public void acknowledgeSilencesAlarmWhileKeepingActiveBadge() {
        SosPolicy policy = new SosPolicy();
        policy.onPacket(4, true);

        policy.acknowledgeAll();
        assertFalse(policy.shouldRingSosAlarm());
        assertTrue(policy.hasActiveSos());
        assertEquals(Collections.singletonList(4), policy.getActiveSosIdsSorted());

        // Still-SOS packet after ack stays silenced until sender clears & triggers again
        assertEquals(SosPolicy.Action.NONE, policy.onPacket(4, true));
        assertFalse(policy.shouldRingSosAlarm());

        assertEquals(SosPolicy.Action.SOS_CLEAR, policy.onPacket(4, false));
        assertFalse(policy.hasActiveSos());
    }

    @Test
    public void resetClearsAllSosState() {
        SosPolicy policy = new SosPolicy();
        policy.onPacket(2, true);
        policy.reset();
        assertFalse(policy.hasActiveSos());
        assertFalse(policy.shouldRingSosAlarm());
    }
}
