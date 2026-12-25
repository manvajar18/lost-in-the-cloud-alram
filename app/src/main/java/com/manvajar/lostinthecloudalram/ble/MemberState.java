package com.manvajar.lostinthecloudalram.ble;

/**
 * Qualitative proximity state for a tracked group member.
 * Exact distance in metres is intentionally never computed because bodies and bags weaken RSSI.
 */
public enum MemberState {
    NEAR,
    FAR,
    LOST
}
