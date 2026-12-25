package com.manvajar.lostinthecloudalram.ble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PacketCodecTest {

    @Test
    public void legacyAdSizeFitsWithin31Bytes() {
        assertTrue(PacketCodec.TOTAL_LEGACY_AD_BYTES <= PacketCodec.LEGACY_AD_MAX_BYTES);
        assertEquals(18, PacketCodec.TOTAL_LEGACY_AD_BYTES);
    }

    @Test
    public void encodeDecodeRoundTripPreservesAllFields() {
        BlePacket original = new BlePacket(
                PacketCodec.PROTOCOL_VERSION,
                0xDEADBEEF,
                42,
                BlePacket.FLAG_SOS | BlePacket.FLAG_LOW_BATTERY,
                -65,
                255);

        byte[] encoded = PacketCodec.encode(original);
        assertEquals(PacketCodec.PAYLOAD_LENGTH, encoded.length);

        BlePacket decoded = PacketCodec.decode(encoded);
        assertNotNull(decoded);
        assertEquals(original, decoded);
        assertTrue(decoded.isSos());
        assertTrue(decoded.isLowBattery());
    }

    @Test
    public void encodeDecodeBoundaryValues() {
        BlePacket minValues = new BlePacket(
                PacketCodec.PROTOCOL_VERSION,
                0x00000000,
                PacketCodec.MIN_MEMBER_ID,
                0,
                PacketCodec.MIN_TX_POWER_DBM,
                PacketCodec.MIN_SEQUENCE);
        assertEquals(minValues, PacketCodec.decode(PacketCodec.encode(minValues)));

        BlePacket maxValues = new BlePacket(
                PacketCodec.PROTOCOL_VERSION,
                0x7FFFFFFF,
                PacketCodec.MAX_MEMBER_ID,
                0xFF,
                PacketCodec.MAX_TX_POWER_DBM,
                PacketCodec.MAX_SEQUENCE);
        assertEquals(maxValues, PacketCodec.decode(PacketCodec.encode(maxValues)));
    }

    @Test
    public void decodeRejectsMalformedPackets() {
        assertNull(PacketCodec.decode(null));
        assertNull(PacketCodec.decode(new byte[5]));

        byte[] valid = PacketCodec.encode(new BlePacket(
                PacketCodec.PROTOCOL_VERSION, 0x12345678, 1, 0, -55, 1));

        byte[] badMagic = valid.clone();
        badMagic[0] = 'X';
        assertNull(PacketCodec.decode(badMagic));

        byte[] badVersion = valid.clone();
        badVersion[2] = 0x02;
        assertNull(PacketCodec.decode(badVersion));

        byte[] zeroMember = valid.clone();
        zeroMember[7] = 0;
        assertNull(PacketCodec.decode(zeroMember));

        byte[] reservedMember = valid.clone();
        reservedMember[7] = (byte) 255;
        assertNull(PacketCodec.decode(reservedMember));

        byte[] badTxPower = valid.clone();
        badTxPower[9] = (byte) -128;
        assertNull(PacketCodec.decode(badTxPower));
    }

    @Test(expected = IllegalArgumentException.class)
    public void encodeRejectsZeroMemberId() {
        PacketCodec.encode(new BlePacket(PacketCodec.PROTOCOL_VERSION, 1, 0, 0, 0, 0));
    }

    @Test(expected = IllegalArgumentException.class)
    public void encodeRejectsOutOfRangeMemberId() {
        PacketCodec.encode(new BlePacket(PacketCodec.PROTOCOL_VERSION, 1, 255, 0, 0, 0));
    }

    @Test(expected = IllegalArgumentException.class)
    public void encodeRejectsOutOfRangeTxPower() {
        PacketCodec.encode(new BlePacket(PacketCodec.PROTOCOL_VERSION, 1, 1, 0, -128, 0));
    }

    @Test
    public void groupFilterMatchesSameGroupRegardlessOfMemberOrSosFlag() {
        int groupId = 0x4829AF12;
        byte[] filterData = PacketCodec.buildGroupFilterData(groupId);
        byte[] filterMask = PacketCodec.buildGroupFilterMask();

        byte[] member1 = PacketCodec.encode(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, groupId, 1, 0, -60, 0));
        byte[] member2Sos = PacketCodec.encode(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, groupId, 200, BlePacket.FLAG_SOS, -72, 199));
        byte[] otherGroup = PacketCodec.encode(
                new BlePacket(PacketCodec.PROTOCOL_VERSION, 0x4829AF13, 1, 0, -60, 0));
        byte[] otherMagic = member1.clone();
        otherMagic[1] = 'X';
        byte[] otherVersion = member1.clone();
        otherVersion[2] = 0x02;

        assertTrue(PacketCodec.matchesFilter(member1, filterData, filterMask));
        assertTrue(PacketCodec.matchesFilter(member2Sos, filterData, filterMask));
        assertFalse(PacketCodec.matchesFilter(otherGroup, filterData, filterMask));
        assertFalse(PacketCodec.matchesFilter(otherMagic, filterData, filterMask));
        assertFalse(PacketCodec.matchesFilter(otherVersion, filterData, filterMask));
    }

    @Test
    public void groupCodeFormatAndParseRoundTrip() {
        int groupId = 0x0A1B2C3D;
        String formatted = PacketCodec.formatGroupCode(groupId);
        assertEquals("0A1B-2C3D", formatted);
        assertEquals(Integer.valueOf(groupId), PacketCodec.parseGroupCode(formatted));
        assertEquals(Integer.valueOf(groupId), PacketCodec.parseGroupCode("0a1b2c3d"));
        assertNull(PacketCodec.parseGroupCode("1234"));
        assertNull(PacketCodec.parseGroupCode("ZZZZ-1111"));
    }
}
