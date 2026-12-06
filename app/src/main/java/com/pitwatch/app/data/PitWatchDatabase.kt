package com.pitwatch.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CookSessionEntity::class,
        TelemetryPointEntity::class,
        CookNoteEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class PitWatchDatabase : RoomDatabase() {
    abstract fun dao(): PitWatchDao

    companion object {
        @Volatile
        private var instance: PitWatchDatabase? = null

        fun getInstance(context: Context): PitWatchDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PitWatchDatabase::class.java,
                    "pitwatch.db"
                ).build().also { instance = it }
            }
    }
}
