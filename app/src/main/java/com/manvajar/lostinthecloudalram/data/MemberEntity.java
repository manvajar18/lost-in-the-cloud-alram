package com.manvajar.lostinthecloudalram.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;

/**
 * Saved group member record with a local user-assigned display label (e.g., "Mom", "Aarav").
 * BLE packets carry only the 1-byte {@code memberId}, never UTF-8 names.
 */
@Entity(tableName = "members", primaryKeys = {"groupId", "memberId"})
public class MemberEntity {

    public int groupId;
    public int memberId;

    @NonNull
    public String displayName;

    @NonNull
    public String lastState;

    public double lastFilteredRssiDbm;
    public long lastSeenWallMs;
    public boolean isSelf;

    public MemberEntity(
            int groupId,
            int memberId,
            @NonNull String displayName,
            @NonNull String lastState,
            double lastFilteredRssiDbm,
            long lastSeenWallMs,
            boolean isSelf) {
        this.groupId = groupId;
        this.memberId = memberId;
        this.displayName = displayName;
        this.lastState = lastState;
        this.lastFilteredRssiDbm = lastFilteredRssiDbm;
        this.lastSeenWallMs = lastSeenWallMs;
        this.isSelf = isSelf;
    }
}
