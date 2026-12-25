package com.manvajar.lostinthecloudalram.data;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

/**
 * Local offline SQLite database (via Room) storing groups, local member labels, and sighting
 * history. Zero network sync.
 */
@Database(
        entities = {GroupEntity.class, MemberEntity.class, SightingEntity.class},
        version = 1,
        exportSchema = true)
public abstract class AppDatabase extends RoomDatabase {

    private static final String DB_NAME = "lost_in_the_cloud_alram.db";
    private static volatile AppDatabase instance;

    public abstract GroupDao groupDao();

    public abstract MemberDao memberDao();

    public abstract SightingDao sightingDao();

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    AppDatabase.class,
                                    DB_NAME)
                            .build();
                }
            }
        }
        return instance;
    }
}
