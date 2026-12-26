package com.manvajar.lostinthecloudalram.group;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

public class QrPayloadCodecTest {

    @Test
    public void encodeDecodeRoundTripPreservesGroupIdAndName() {
        int groupId = 0x4829AF12;
        String payload = QrPayloadCodec.encode(groupId, "Patel Family Trip");
        assertTrue(payload.startsWith("lc1://4829AF12/"));

        QrPayloadCodec.GroupInvite invite = QrPayloadCodec.decode(payload);
        assertNotNull(invite);
        assertEquals(groupId, invite.groupId);
        assertEquals("Patel Family Trip", invite.groupName);
    }

    @Test
    public void encodeHandlesEmptyAndOverlongNamesAndUnicode() {
        QrPayloadCodec.GroupInvite empty = QrPayloadCodec.decode(QrPayloadCodec.encode(0x01020304, "   "));
        assertNotNull(empty);
        assertEquals(QrPayloadCodec.DEFAULT_GROUP_NAME, empty.groupName);

        String veryLong = "This Is An Extraordinarily Long Family Festival Name 2027";
        QrPayloadCodec.GroupInvite truncated =
                QrPayloadCodec.decode(QrPayloadCodec.encode(0x01020304, veryLong));
        assertNotNull(truncated);
        assertTrue(truncated.groupName.length() <= QrPayloadCodec.MAX_GROUP_NAME_CHARS);

        QrPayloadCodec.GroupInvite unicode =
                QrPayloadCodec.decode(QrPayloadCodec.encode(0x0A0B0C0D, "યાત્રા ગ્રુપ"));
        assertNotNull(unicode);
        assertEquals("યાત્રા ગ્રુપ", unicode.groupName);
    }

    @Test
    public void decodeRejectsInvalidOrForeignQrPayloads() {
        assertNull(QrPayloadCodec.decode(null));
        assertNull(QrPayloadCodec.decode(""));
        assertNull(QrPayloadCodec.decode("https://example.com/group"));
        assertNull(QrPayloadCodec.decode("gt1://4829AF12/Old"));
        assertNull(QrPayloadCodec.decode("lc1://00000000/ZeroGroup"));
        assertNull(QrPayloadCodec.decode("lc1://1234/ShortHex"));
        assertNull(QrPayloadCodec.decode("lc1://ZZZZZZZZ/BadHex"));
    }

    @Test
    public void qrPayloadDoesNotContainMemberId() {
        String p1 = QrPayloadCodec.encode(0x4C430001, "Kumbh 2027");
        String p2 = QrPayloadCodec.encode(0x4C430001, "Kumbh 2027");
        assertEquals(p1, p2);
    }

    @Test
    public void randomIdsAvoidCollisionsAndStayInValidRange() {
        SecureRandom random = new SecureRandom();
        int g1 = QrPayloadCodec.generateRandomGroupId(random);
        int g2 = QrPayloadCodec.generateRandomGroupId(random);
        assertNotEquals(0, g1);
        assertNotEquals(0, g2);

        Set<Integer> taken = new HashSet<>();
        for (int i = 1; i <= 253; i++) {
            taken.add(i);
        }
        // Only slot 254 remains!
        assertEquals(254, QrPayloadCodec.generateRandomMemberId(random, taken));

        Set<Integer> seen = new HashSet<>();
        seen.add(10);
        seen.add(20);
        int alt = QrPayloadCodec.chooseAlternativeMemberId(5, seen, random);
        assertFalse(alt == 5 || seen.contains(alt));
        assertTrue(alt >= 1 && alt <= 254);
    }

    @Test
    public void decodeHandlesMsbGroupIdCaseInsensitiveSchemeAndZeroWidthChars() {
        int msbGroupId = 0x9D022069;
        String encoded = QrPayloadCodec.encode(msbGroupId, "Family Group");
        QrPayloadCodec.GroupInvite normal = QrPayloadCodec.decode(encoded);
        assertNotNull(normal);
        assertEquals(msbGroupId, normal.groupId);

        QrPayloadCodec.GroupInvite messy = QrPayloadCodec.decode("\uFEFF  LC1://9d022069/Family+Group\u200B\n");
        assertNotNull(messy);
        assertEquals(msbGroupId, messy.groupId);
        assertEquals("Family Group", messy.groupName);
    }

    @Test(expected = IllegalStateException.class)
    public void randomMemberIdThrowsWhenGroupIsCompletelyFull() {
        Set<Integer> full = new HashSet<>();
        for (int i = 1; i <= 254; i++) {
            full.add(i);
        }
        QrPayloadCodec.generateRandomMemberId(new SecureRandom(), full);
    }
}
