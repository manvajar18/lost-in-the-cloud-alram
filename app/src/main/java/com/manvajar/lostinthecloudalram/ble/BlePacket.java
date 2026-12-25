package com.manvajar.lostinthecloudalram.ble;

import java.util.Objects;

/**
 * Immutable representation of a decoded Lost in the Cloud Alram BLE broadcast payload.
 */
public final class BlePacket {

    public static final int FLAG_SOS = 0x01;
    public static final int FLAG_LOW_BATTERY = 0x02;

    private final int protocolVersion;
    private final int groupId;
    private final int memberId;
    private final int flags;
    private final int txPowerDbm;
    private final int sequence;

    public BlePacket(
            int protocolVersion,
            int groupId,
            int memberId,
            int flags,
            int txPowerDbm,
            int sequence) {
        this.protocolVersion = protocolVersion & 0xFF;
        this.groupId = groupId;
        this.memberId = memberId;
        this.flags = flags & 0xFF;
        this.txPowerDbm = txPowerDbm;
        this.sequence = sequence;
    }

    public int getProtocolVersion() {
        return protocolVersion;
    }

    public int getGroupId() {
        return groupId;
    }

    public int getMemberId() {
        return memberId;
    }

    public int getFlags() {
        return flags;
    }

    public int getTxPowerDbm() {
        return txPowerDbm;
    }

    public int getSequence() {
        return sequence;
    }

    public boolean isSos() {
        return (flags & FLAG_SOS) != 0;
    }

    public boolean isLowBattery() {
        return (flags & FLAG_LOW_BATTERY) != 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof BlePacket)) {
            return false;
        }
        BlePacket other = (BlePacket) o;
        return protocolVersion == other.protocolVersion
                && groupId == other.groupId
                && memberId == other.memberId
                && flags == other.flags
                && txPowerDbm == other.txPowerDbm
                && sequence == other.sequence;
    }

    @Override
    public int hashCode() {
        return Objects.hash(protocolVersion, groupId, memberId, flags, txPowerDbm, sequence);
    }

    @Override
    public String toString() {
        return "BlePacket{v=" + protocolVersion
                + ", group=" + PacketCodec.formatGroupCode(groupId)
                + ", member=" + memberId
                + ", sos=" + isSos()
                + ", lowBat=" + isLowBattery()
                + ", tx=" + txPowerDbm
                + ", seq=" + sequence + '}';
    }
}
