package com.manvajar.lostinthecloudalram.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.manvajar.lostinthecloudalram.ble.BlePacket;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.data.GroupRepository;
import com.manvajar.lostinthecloudalram.group.QrPayloadCodec;
import com.manvajar.lostinthecloudalram.util.DebugLogExporter;

import org.junit.Test;

/**
 * Automated security and DPDP data-minimization unit tests (CSV injection, QR fuzzing/bidi,
 * malformed BLE packets, display label sanitization, and retention bounds).
 */
public class SecurityAndComplianceTest {

    @Test
    public void csvSanitize_neutralizesFormulaInjectionAndDelimiters() {
        assertEquals("'=CMD|'/C calc'!A0", DebugLogExporter.sanitizeCsvField("=CMD|'/C calc'!A0"));
        assertEquals("'+1+1", DebugLogExporter.sanitizeCsvField("+1+1"));
        assertEquals("'-2*3", DebugLogExporter.sanitizeCsvField("-2*3"));
        assertEquals("'@SUM(A1)", DebugLogExporter.sanitizeCsvField("@SUM(A1)"));
        assertEquals("'=evil", DebugLogExporter.sanitizeCsvField("\t=evil"));
        assertEquals("hello;world next", DebugLogExporter.sanitizeCsvField("hello,world\nnext"));
        assertEquals("", DebugLogExporter.sanitizeCsvField(null));
    }

    @Test
    public void qrDecode_rejectsOversizedAndInvalidSchemes() {
        StringBuilder huge = new StringBuilder("lc1://4C430001/");
        for (int i = 0; i < 400; i++) {
            huge.append('A');
        }
        assertNull(QrPayloadCodec.decode(huge.toString()));
        assertNull(QrPayloadCodec.decode("https://evil.example/4C430001/Family"));
        assertNull(QrPayloadCodec.decode("javascript:alert(1)"));
        assertNull(QrPayloadCodec.decode("lc1://00000000/ZeroGroup"));
        assertNull(QrPayloadCodec.decode(""));
        assertNull(QrPayloadCodec.decode(null));
    }

    @Test
    public void qrDecode_handlesMalformedEncodingAndBidiControlChars() {
        QrPayloadCodec.GroupInvite badPct = QrPayloadCodec.decode("lc1://4C43ABCD/%ZZbad");
        assertNotNull(badPct);
        assertEquals(QrPayloadCodec.DEFAULT_GROUP_NAME, badPct.groupName);

        String spoofed = "Dad\u202Egpj\u0000\u0007\nTrip";
        String clean = QrPayloadCodec.sanitizeGroupName(spoofed);
        assertFalse(clean.contains("\u202E"));
        assertFalse(clean.contains("\u0000"));
        assertFalse(clean.contains("\n"));
        assertTrue(clean.length() <= QrPayloadCodec.MAX_GROUP_NAME_CHARS);
    }

    @Test
    public void blePacketDecode_rejectsMalformedAndSpoofedFrames() {
        assertNull(PacketCodec.decode(null));
        assertNull(PacketCodec.decode(new byte[0]));
        assertNull(PacketCodec.decode(new byte[5]));
        assertNull(PacketCodec.decode(new byte[30]));

        byte[] valid = PacketCodec.encode(new BlePacket(
                PacketCodec.PROTOCOL_VERSION, 0x4C430001, 5, 0, -60, 1));
        assertNotNull(PacketCodec.decode(valid));

        byte[] badMagic = valid.clone();
        badMagic[0] = 'X';
        assertNull(PacketCodec.decode(badMagic));

        byte[] badVersion = valid.clone();
        badVersion[2] = 99;
        assertNull(PacketCodec.decode(badVersion));

        byte[] badTxPower = valid.clone();
        badTxPower[9] = (byte) -128;
        assertNull(PacketCodec.decode(badTxPower));

        byte[] zeroMember = valid.clone();
        zeroMember[7] = 0;
        assertNull(PacketCodec.decode(zeroMember));

        byte[] broadcastMember = valid.clone();
        broadcastMember[7] = (byte) 255;
        assertNull(PacketCodec.decode(broadcastMember));
    }

    @Test
    public void parseGroupCode_rejectsSignedOversizedAndNonHexCodes() {
        assertEquals(Integer.valueOf(0x4829AF12), PacketCodec.parseGroupCode("4829-AF12"));
        assertEquals(Integer.valueOf(0x4829AF12), PacketCodec.parseGroupCode("4829 af12"));
        assertNull(PacketCodec.parseGroupCode("+1234567"));
        assertNull(PacketCodec.parseGroupCode("-1234567"));
        assertNull(PacketCodec.parseGroupCode("-12345678"));
        assertNull(PacketCodec.parseGroupCode("1234567G"));
        assertNull(PacketCodec.parseGroupCode("123456789012345678901234567890123"));
        assertNull(PacketCodec.parseGroupCode(""));
        assertNull(PacketCodec.parseGroupCode(null));
        assertNull(QrPayloadCodec.decode("lc1://+1234567/Family"));
        assertNull(QrPayloadCodec.decode("lc1://-1234567/Family"));
    }

    @Test
    public void retentionWindow_isThirtyDays() {
        assertEquals(30L * 24L * 60L * 60L * 1000L, GroupRepository.RETENTION_WINDOW_MS);
    }
}
