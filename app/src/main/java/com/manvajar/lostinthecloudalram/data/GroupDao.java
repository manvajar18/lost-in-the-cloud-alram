package com.manvajar.lostinthecloudalram.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

@Dao
public interface GroupDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(GroupEntity group);

    @Query("SELECT * FROM groups WHERE active = 1 ORDER BY createdAtWallMs DESC LIMIT 1")
    GroupEntity getActiveGroup();

    @Query("UPDATE groups SET active = 0")
    void deactivateAll();

    @Query("UPDATE groups SET selfMemberId = :newMemberId WHERE groupId = :groupId")
    void updateSelfMemberId(int groupId, int newMemberId);

    @Query("DELETE FROM groups WHERE groupId = :groupId")
    void deleteById(int groupId);
}
