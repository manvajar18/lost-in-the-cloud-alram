package com.manvajar.lostinthecloudalram.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Saved family group identity. Only one group is {@code active} at a time.
 */
@Entity(tableName = "groups")
public class GroupEntity {

    @PrimaryKey
    public int groupId;

    @NonNull
    public String groupName;

    public int selfMemberId;
    public long createdAtWallMs;
    public boolean active;

    public GroupEntity(
            int groupId,
            @NonNull String groupName,
            int selfMemberId,
            long createdAtWallMs,
            boolean active) {
        this.groupId = groupId;
        this.groupName = groupName;
        this.selfMemberId = selfMemberId;
        this.createdAtWallMs = createdAtWallMs;
        this.active = active;
    }
}
