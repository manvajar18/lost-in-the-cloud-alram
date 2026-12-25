package com.manvajar.lostinthecloudalram.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface SightingDao {

    @Insert
    long insert(SightingEntity sighting);

    @Query("SELECT * FROM sightings WHERE groupId = :groupId ORDER BY timestampWallMs DESC LIMIT :limit")
    List<SightingEntity> getRecentForGroup(int groupId, int limit);

    @Query("SELECT * FROM sightings WHERE groupId = :groupId AND latitude IS NOT NULL AND longitude IS NOT NULL ORDER BY timestampWallMs DESC LIMIT 1")
    SightingEntity getLatestWithLocation(int groupId);

    @Query("SELECT COUNT(*) FROM sightings WHERE groupId = :groupId")
    int countForGroup(int groupId);

    @Query("DELETE FROM sightings WHERE groupId = :groupId")
    void deleteForGroup(int groupId);

    @Query("DELETE FROM sightings WHERE timestampWallMs < :cutoffWallMs")
    int deleteOlderThan(long cutoffWallMs);
}
