package com.manvajar.lostinthecloudalram.ble;

import java.util.Locale;

/**
 * Pure Java encoder/decoder for the Lost in the Cloud Alram legacy BLE payload.
 *
 * <p>Manufacturer Specific Data (AD type 0xFF, Company ID 0xFFFF for dev/testing):
 * <pre>
 *   Bytes 0..1 : Magic prefix 'L' (0x4C), 'C' (0x43)
 *   Byte  2    : Protocol version (0x01)
 *   Bytes 3..6 : 32-bit group ID (big-endian)
 *   Byte  7    : Member ID (1..254; 0 invalid, 255 reserved)
 *   Byte  8    : Flags (bit 0 = SOS, bit 1 = Low Battery)
 *   Byte  9    : Signed calibrated TxPower in dBm (-127..127, or 0 if unknown)
 *   Byte  10   : Rolling sequence counter (0..255)
 * </pre>
 *
 * <p>Total legacy advertising packet size:
 * 3 (AD flags) + 2 (AD header) + 2 (Company ID) + 11 (payload) = 18 / 31 bytes.
 */
public final class PacketCodec {

    /** Reserved by Bluetooth SIG for internal testing/non-commercial dev only. */
    public static final int DEV_COMPANY_ID = 0xFFFF;

    public static final byte MAGIC_0 = (byte) 'L';
    public static final byte MAGIC_1 = (byte) 'C';
    public static final int PROTOCOL_VERSION = 0x01;

    public static final int MIN_MEMBER_ID = 1;
    public static final int MAX_MEMBER_ID = 254;
    public static final int MIN_TX_POWER_DBM = -127;
    public static final int MAX_TX_POWER_DBM = 127;
    public static final int MIN_SEQUENCE = 0;
    public static final int MAX_SEQUENCE = 255;

    public static final int PAYLOAD_LENGTH = 11;
    public static final int FILTER_PREFIX_LENGTH = 7; // magic(2) + version(1) + groupId(4)
    public static final int LEGACY_AD_FLAGS_BYTES = 3;
    public static final int LEGACY_AD_MFG_HEADER_BYTES = 2;
    public static final int LEGACY_COMPANY_ID_BYTES = 2;
    public static final int LEGACY_AD_MAX_BYTES = 31;

    public static final int TOTAL_LEGACY_AD_BYTES =
            LEGACY_AD_FLAGS_BYTES + LEGACY_AD_MFG_HEADER_BYTES + LEGACY_COMPANY_ID_BYTES + PAYLOAD_LENGTH;

    private static final int INDEX_MAGIC_0 = 0;
    private static final int INDEX_MAGIC_1 = 1;
    private static final int INDEX_VERSION = 2;
    private static final int INDEX_GROUP_ID = 3;
    private static final int INDEX_MEMBER_ID = 7;
    private static final int INDEX_FLAGS = 8;
    private static final int INDEX_TX_POWER = 9;
    private static final int INDEX_SEQUENCE = 10;

    private PacketCodec() {
    }

    /** Encodes a packet into the exact 11-byte manufacturer payload. */
    public static byte[] encode(BlePacket packet) {
        if (packet == null) {
            throw new IllegalArgumentException("packet must not be null");
        }
        if (packet.getProtocolVersion() != PROTOCOL_VERSION) {
            throw new IllegalArgumentException("Unsupported protocol version: " + packet.getProtocolVersion());
        }
        int memberId = packet.getMemberId();
        if (memberId < MIN_MEMBER_ID || memberId > MAX_MEMBER_ID) {
            throw new IllegalArgumentException("memberId out of range (1..254): " + memberId);
        }
        int txPower = packet.getTxPowerDbm();
        if (txPower < MIN_TX_POWER_DBM || txPower > MAX_TX_POWER_DBM) {
            throw new IllegalArgumentException("txPowerDbm out of range (-127..127): " + txPower);
        }
        int sequence = packet.getSequence();
        if (sequence < MIN_SEQUENCE || sequence > MAX_SEQUENCE) {
            throw new IllegalArgumentException("sequence out of range (0..255): " + sequence);
        }

        byte[] data = new byte[PAYLOAD_LENGTH];
        data[INDEX_MAGIC_0] = MAGIC_0;
        data[INDEX_MAGIC_1] = MAGIC_1;
        data[INDEX_VERSION] = (byte) PROTOCOL_VERSION;
        writeIntBigEndian(data, INDEX_GROUP_ID, packet.getGroupId());
        data[INDEX_MEMBER_ID] = (byte) memberId;
        data[INDEX_FLAGS] = (byte) (packet.getFlags() & 0xFF);
        data[INDEX_TX_POWER] = (byte) txPower;
        data[INDEX_SEQUENCE] = (byte) sequence;
        return data;
    }

    /**
     * Decodes a manufacturer payload if valid, or returns {@code null} if malformed,
     * wrong magic/version, or invalid member ID.
     */
    public static BlePacket decode(byte[] data) {
        if (data == null || data.length != PAYLOAD_LENGTH) {
            return null;
        }
        if (data[INDEX_MAGIC_0] != MAGIC_0 || data[INDEX_MAGIC_1] != MAGIC_1) {
            return null;
        }
        int version = data[INDEX_VERSION] & 0xFF;
        if (version != PROTOCOL_VERSION) {
            return null;
        }
        int memberId = data[INDEX_MEMBER_ID] & 0xFF;
        if (memberId < MIN_MEMBER_ID || memberId > MAX_MEMBER_ID) {
            return null;
        }
        int groupId = readIntBigEndian(data, INDEX_GROUP_ID);
        int flags = data[INDEX_FLAGS] & 0xFF;
        int txPowerDbm = data[INDEX_TX_POWER]; // signed byte -128..127
        if (txPowerDbm < MIN_TX_POWER_DBM) {
            return null;
        }
        int sequence = data[INDEX_SEQUENCE] & 0xFF;
        return new BlePacket(version, groupId, memberId, flags, txPowerDbm, sequence);
    }

    /**
     * Builds the manufacturer filter data matching magic, version, and group ID.
     * Trailing bytes are zeroed and masked off by {@link #buildGroupFilterMask()}.
     */
    public static byte[] buildGroupFilterData(int groupId) {
        byte[] data = new byte[PAYLOAD_LENGTH];
        data[INDEX_MAGIC_0] = MAGIC_0;
        data[INDEX_MAGIC_1] = MAGIC_1;
        data[INDEX_VERSION] = (byte) PROTOCOL_VERSION;
        writeIntBigEndian(data, INDEX_GROUP_ID, groupId);
        return data;
    }

    /** Builds the bitmask matching the first 7 bytes (magic + version + 32-bit group ID). */
    public static byte[] buildGroupFilterMask() {
        byte[] mask = new byte[PAYLOAD_LENGTH];
        for (int i = 0; i < FILTER_PREFIX_LENGTH; i++) {
            mask[i] = (byte) 0xFF;
        }
        return mask;
    }

    /** Pure-Java equivalent of Android's hardware ScanFilter byte-mask check. */
    public static boolean matchesFilter(byte[] candidate, byte[] filterData, byte[] filterMask) {
        if (candidate == null || filterData == null || filterMask == null) {
            return false;
        }
        if (filterData.length != filterMask.length || candidate.length < filterData.length) {
            return false;
        }
        for (int i = 0; i < filterData.length; i++) {
            if ((candidate[i] & filterMask[i]) != (filterData[i] & filterMask[i])) {
                return false;
            }
        }
        return true;
    }

    /** Formats a 32-bit group ID as a readable uppercase code such as {@code 4829-AF12}. */
    public static String formatGroupCode(int groupId) {
        String hex = String.format(Locale.US, "%08X", groupId);
        return hex.substring(0, 4) + "-" + hex.substring(4, 8);
    }

    /**
     * Parses a manual group code like {@code 4829-AF12} or {@code 4829AF12}.
     * Returns {@code null} if invalid.
     */
    public static Integer parseGroupCode(String rawCode) {
        if (rawCode == null || rawCode.length() > 32) {
            return null;
        }
        String trimmed = rawCode.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("-") || trimmed.startsWith("+")) {
            return null;
        }
        String normalized = trimmed.replace("-", "").replace(" ", "").toUpperCase(Locale.US);
        if (!normalized.matches("^[0-9A-F]{8}$")) {
            return null;
        }
        long unsigned = Long.parseLong(normalized, 16);
        return (int) unsigned;
    }

    private static void writeIntBigEndian(byte[] target, int offset, int value) {
        target[offset] = (byte) ((value >>> 24) & 0xFF);
        target[offset + 1] = (byte) ((value >>> 16) & 0xFF);
        target[offset + 2] = (byte) ((value >>> 8) & 0xFF);
        target[offset + 3] = (byte) (value & 0xFF);
    }

    private static int readIntBigEndian(byte[] source, int offset) {
        return ((source[offset] & 0xFF) << 24)
                | ((source[offset + 1] & 0xFF) << 16)
                | ((source[offset + 2] & 0xFF) << 8)
                | (source[offset + 3] & 0xFF);
    }
}
