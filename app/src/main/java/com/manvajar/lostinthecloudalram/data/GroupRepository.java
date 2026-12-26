package com.manvajar.lostinthecloudalram.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.manvajar.lostinthecloudalram.ble.MemberTransition;
import com.manvajar.lostinthecloudalram.group.QrPayloadCodec;
import com.manvajar.lostinthecloudalram.location.LocationSnapshot;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Repository wrapping Room DAOs on a single background executor so UI and BLE callbacks never
 * block on SQLite disk I/O.
 */
public final class GroupRepository {

    public interface Callback<T> {
        void onResult(T value);
    }

    public static final long RETENTION_WINDOW_MS = 30L * 24L * 60L * 60L * 1000L;
    public static final int MAX_RECENT_SIGHTINGS = 500;

    private static volatile GroupRepository instance;

    private final AppDatabase database;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ExecutorService dbExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private GroupRepository(Context context) {
        this.database = AppDatabase.getInstance(context);
    }

    public static GroupRepository getInstance(Context context) {
        if (instance == null) {
            synchronized (GroupRepository.class) {
                if (instance == null) {
                    instance = new GroupRepository(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public void createGroup(String groupName, String selfLabel, Callback<GroupEntity> callback) {
        String cleanGroup = QrPayloadCodec.sanitizeGroupName(groupName);
        dbExecutor.execute(() -> {
            int groupId = QrPayloadCodec.generateRandomGroupId(secureRandom);
            int selfId = QrPayloadCodec.generateRandomMemberId(secureRandom, null);
            long nowWall = System.currentTimeMillis();

            database.groupDao().deactivateAll();
            GroupEntity entity = new GroupEntity(groupId, cleanGroup, selfId, nowWall, true);
            database.groupDao().upsert(entity);
            database.memberDao().upsert(new MemberEntity(
                    groupId,
                    selfId,
                    cleanMemberLabel(selfLabel, selfId),
                    "SELF",
                    0.0,
                    nowWall,
                    true));
            post(callback, entity);
        });
    }

    public void joinGroup(
            int groupId,
            String groupName,
            String selfLabel,
            Callback<GroupEntity> callback) {
        joinGroup(groupId, groupName, selfLabel, null, callback);
    }

    public void joinGroup(
            int groupId,
            String groupName,
            String selfLabel,
            @Nullable Set<Integer> seenRemoteIds,
            Callback<GroupEntity> callback) {
        String cleanGroup = QrPayloadCodec.sanitizeGroupName(groupName);
        dbExecutor.execute(() -> {
            List<Integer> existingIds = database.memberDao().getMemberIdsForGroup(groupId);
            Set<Integer> taken = new HashSet<>(existingIds);
            if (seenRemoteIds != null) {
                taken.addAll(seenRemoteIds);
            }
            int selfId = QrPayloadCodec.generateRandomMemberId(secureRandom, taken);
            long nowWall = System.currentTimeMillis();

            database.groupDao().deactivateAll();
            GroupEntity entity = new GroupEntity(groupId, cleanGroup, selfId, nowWall, true);
            database.groupDao().upsert(entity);
            database.memberDao().upsert(new MemberEntity(
                    groupId,
                    selfId,
                    cleanMemberLabel(selfLabel, selfId),
                    "SELF",
                    0.0,
                    nowWall,
                    true));
            post(callback, entity);
        });
    }

    public void reassignSelfMemberId(
            int groupId,
            int currentSelfId,
            Set<Integer> seenRemoteIds,
            Callback<Integer> callback) {
        dbExecutor.execute(() -> {
            Set<Integer> blocked = new HashSet<>(database.memberDao().getMemberIdsForGroup(groupId));
            blocked.add(currentSelfId);
            if (seenRemoteIds != null) {
                blocked.addAll(seenRemoteIds);
            }
            int newId = QrPayloadCodec.generateRandomMemberId(secureRandom, blocked);
            MemberEntity oldSelf = database.memberDao().getMember(groupId, currentSelfId);
            String label = oldSelf != null ? oldSelf.displayName : "Me (#" + newId + ")";
            if (label.startsWith("Member #") || label.startsWith("Me (#")) {
                label = "Me (#" + newId + ")";
            }
            database.groupDao().updateSelfMemberId(groupId, newId);
            database.memberDao().deleteMember(groupId, currentSelfId);
            database.memberDao().upsert(new MemberEntity(
                    groupId, newId, label, "SELF", 0.0, System.currentTimeMillis(), true));
            post(callback, newId);
        });
    }

    public void leaveActiveGroup(boolean deleteHistory, Runnable onDone) {
        dbExecutor.execute(() -> {
            GroupEntity active = database.groupDao().getActiveGroup();
            if (active != null && deleteHistory) {
                database.sightingDao().deleteForGroup(active.groupId);
                database.memberDao().deleteForGroup(active.groupId);
                database.groupDao().deleteById(active.groupId);
            } else {
                database.groupDao().deactivateAll();
            }
            if (onDone != null) {
                mainHandler.post(onDone);
            }
        });
    }

    public void loadActiveGroup(Callback<GroupEntity> callback) {
        dbExecutor.execute(() -> {
            // Auto-prune sightings older than 30 days (data minimization / DPDP Act §8(7)).
            database.sightingDao().deleteOlderThan(System.currentTimeMillis() - RETENTION_WINDOW_MS);
            post(callback, database.groupDao().getActiveGroup());
        });
    }

    /** Erases all Room tables locally (DPDP Act §12 right to erasure). */
    public void eraseAllLocalData(Runnable onDone) {
        dbExecutor.execute(() -> {
            database.clearAllTables();
            if (onDone != null) {
                mainHandler.post(onDone);
            }
        });
    }

    public void upsertRemoteMember(
            int groupId,
            int memberId,
            String state,
            double filteredRssiDbm,
            long wallMs) {
        dbExecutor.execute(() -> {
            MemberEntity existing = database.memberDao().getMember(groupId, memberId);
            String name = existing != null ? existing.displayName : "Member #" + memberId;
            boolean isSelf = existing != null && existing.isSelf;
            if (isSelf) {
                return;
            }
            database.memberDao().upsert(new MemberEntity(
                    groupId, memberId, name, state, filteredRssiDbm, wallMs, false));
        });
    }

    public void renameMember(int groupId, int memberId, String newLabel, Runnable onDone) {
        dbExecutor.execute(() -> {
            String clean = cleanMemberLabel(newLabel, memberId);
            MemberEntity existing = database.memberDao().getMember(groupId, memberId);
            if (existing == null) {
                database.memberDao().upsert(new MemberEntity(
                        groupId, memberId, clean, "UNKNOWN", 0.0, 0L, false));
            } else {
                database.memberDao().updateDisplayName(groupId, memberId, clean);
            }
            if (onDone != null) {
                mainHandler.post(onDone);
            }
        });
    }

    public void getMembersForGroup(int groupId, Callback<List<MemberEntity>> callback) {
        dbExecutor.execute(() -> post(callback, database.memberDao().getMembersForGroup(groupId)));
    }

    public void getMemberLabelsMap(int groupId, Callback<Map<Integer, String>> callback) {
        dbExecutor.execute(() -> {
            List<MemberEntity> members = database.memberDao().getMembersForGroup(groupId);
            Map<Integer, String> map = new HashMap<>();
            for (MemberEntity m : members) {
                map.put(m.memberId, m.displayName);
            }
            post(callback, map);
        });
    }

    public void recordTransition(
            int groupId,
            MemberTransition transition,
            long wallMs,
            @Nullable LocationSnapshot location) {
        if (transition == null) {
            return;
        }
        recordEventWithLocation(
                groupId,
                transition.getMemberId(),
                "TRANSITION",
                transition.getPreviousState().name(),
                transition.getNewState().name(),
                transition.getRawRssiDbm(),
                transition.getFilteredRssiDbm(),
                wallMs,
                location);
    }

    public void recordEventWithLocation(
            int groupId,
            int memberId,
            String eventType,
            String previousState,
            String newState,
            int rawRssiDbm,
            double filteredRssiDbm,
            long wallMs,
            @Nullable LocationSnapshot location) {
        dbExecutor.execute(() -> {
            boolean validLoc = location != null && location.isValid();
            Double lat = validLoc ? location.latitude : null;
            Double lng = validLoc ? location.longitude : null;
            Float acc = (validLoc && location.accuracyMeters > 0f)
                    ? location.accuracyMeters
                    : null;
            database.sightingDao().insert(new SightingEntity(
                    groupId,
                    memberId,
                    eventType,
                    previousState,
                    newState,
                    rawRssiDbm,
                    filteredRssiDbm,
                    wallMs,
                    lat,
                    lng,
                    acc));
            if ("TRANSITION".equals(eventType)) {
                upsertRemoteMemberSync(groupId, memberId, newState, filteredRssiDbm, wallMs);
            }
        });
    }

    public void getLatestLocationSighting(int groupId, Callback<SightingEntity> callback) {
        dbExecutor.execute(() ->
                post(callback, database.sightingDao().getLatestWithLocation(groupId)));
    }

    public void getRecentSightings(
            int groupId,
            int limit,
            Callback<List<SightingEntity>> callback) {
        int safeLimit = Math.max(1, Math.min(MAX_RECENT_SIGHTINGS, limit));
        dbExecutor.execute(() ->
                post(callback, database.sightingDao().getRecentForGroup(groupId, safeLimit)));
    }

    public void countSightings(int groupId, Callback<Integer> callback) {
        dbExecutor.execute(() -> post(callback, database.sightingDao().countForGroup(groupId)));
    }

    private void upsertRemoteMemberSync(
            int groupId,
            int memberId,
            String state,
            double filteredRssiDbm,
            long wallMs) {
        MemberEntity existing = database.memberDao().getMember(groupId, memberId);
        if (existing != null && existing.isSelf) {
            return;
        }
        String name = existing != null ? existing.displayName : "Member #" + memberId;
        database.memberDao().upsert(new MemberEntity(
                groupId, memberId, name, state, filteredRssiDbm, wallMs, false));
    }

    private static String cleanMemberLabel(String raw, int memberId) {
        String clean = QrPayloadCodec.sanitizeDisplayText(raw, 24);
        return clean.isEmpty() ? "Member #" + memberId : clean;
    }

    private <T> void post(Callback<T> callback, T value) {
        if (callback != null) {
            mainHandler.post(() -> callback.onResult(value));
        }
    }
}
