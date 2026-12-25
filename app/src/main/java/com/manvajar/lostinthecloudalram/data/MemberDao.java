package com.manvajar.lostinthecloudalram.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface MemberDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(MemberEntity member);

    @Query("SELECT * FROM members WHERE groupId = :groupId AND memberId = :memberId LIMIT 1")
    MemberEntity getMember(int groupId, int memberId);

    @Query("SELECT * FROM members WHERE groupId = :groupId ORDER BY memberId ASC")
    List<MemberEntity> getMembersForGroup(int groupId);

    @Query("SELECT memberId FROM members WHERE groupId = :groupId")
    List<Integer> getMemberIdsForGroup(int groupId);

    @Query("UPDATE members SET displayName = :displayName WHERE groupId = :groupId AND memberId = :memberId")
    void updateDisplayName(int groupId, int memberId, String displayName);

    @Query("DELETE FROM members WHERE groupId = :groupId AND memberId = :memberId")
    void deleteMember(int groupId, int memberId);

    @Query("DELETE FROM members WHERE groupId = :groupId")
    void deleteForGroup(int groupId);
}
