package com.manvajar.lostinthecloudalram.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Persisted state transition / SOS history record. Nullable GPS columns are populated in Phase 5.
 */
@Entity(tableName = "sightings")
public class SightingEntity {

    @PrimaryKey(autoGenerate = true)
    public long id;

    public int groupId;
    public int memberId;

    @NonNull
    public String eventType; // "TRANSITION" or "SOS"

    @NonNull
    public String previousState;

    @NonNull
    public String newState;

    public int rawRssiDbm;
    public double filteredRssiDbm;
    public long timestampWallMs;

    @Nullable
    public Double latitude;

    @Nullable
    public Double longitude;

    @Nullable
    public Float accuracyMeters;

    public SightingEntity(
            int groupId,
            int memberId,
            @NonNull String eventType,
            @NonNull String previousState,
            @NonNull String newState,
            int rawRssiDbm,
            double filteredRssiDbm,
            long timestampWallMs,
            @Nullable Double latitude,
            @Nullable Double longitude,
            @Nullable Float accuracyMeters) {
        this.groupId = groupId;
        this.memberId = memberId;
        this.eventType = eventType;
        this.previousState = previousState;
        this.newState = newState;
        this.rawRssiDbm = rawRssiDbm;
        this.filteredRssiDbm = filteredRssiDbm;
        this.timestampWallMs = timestampWallMs;
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracyMeters = accuracyMeters;
    }
}
