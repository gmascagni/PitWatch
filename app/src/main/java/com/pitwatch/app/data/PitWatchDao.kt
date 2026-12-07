package com.pitwatch.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PitWatchDao {
    @Insert
    suspend fun insertSession(session: CookSessionEntity): Long

    @Update
    suspend fun updateSession(session: CookSessionEntity)

    @Transaction
    suspend fun startSessionReplacingActive(endedAtMs: Long, newSession: CookSessionEntity): Long {
        val currentActive = getActiveSessionOnce()
        if (currentActive != null) {
            updateSession(currentActive.copy(isActive = false, endedAtMs = endedAtMs))
        }
        return insertSession(newSession)
    }

    @Query("SELECT * FROM cook_sessions WHERE isActive = 1 ORDER BY startedAtMs DESC LIMIT 1")
    fun observeActiveSession(): Flow<CookSessionEntity?>

    @Query("SELECT * FROM cook_sessions WHERE isActive = 1 ORDER BY startedAtMs DESC LIMIT 1")
    suspend fun getActiveSessionOnce(): CookSessionEntity?

    @Query("SELECT * FROM cook_sessions WHERE id = :id LIMIT 1")
    suspend fun getSessionById(id: Long): CookSessionEntity?

    @Query("SELECT * FROM cook_sessions WHERE isActive = 0 ORDER BY startedAtMs DESC")
    fun observePastCooks(): Flow<List<CookSessionEntity>>

    @Query("SELECT * FROM cook_sessions WHERE isRecipeTemplate = 1 ORDER BY startedAtMs DESC")
    fun observeRecipes(): Flow<List<CookSessionEntity>>

    @Query("UPDATE cook_sessions SET meat1Name = :m1, meat2Name = :m2, meat3Name = :m3, meat1TargetWire = :t1, meat2TargetWire = :t2, meat3TargetWire = :t3 WHERE isActive = 1")
    suspend fun updateActiveSessionProbes(m1: String, m2: String, m3: String, t1: Int, t2: Int, t3: Int)

    @Query("DELETE FROM cook_sessions WHERE id = :id")
    suspend fun deleteSession(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTelemetry(point: TelemetryPointEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTelemetryBatch(points: List<TelemetryPointEntity>)

    @Query("SELECT * FROM telemetry_points WHERE sessionId = :sessionId ORDER BY epochSec ASC")
    fun observeTelemetry(sessionId: Long): Flow<List<TelemetryPointEntity>>

    @Query("SELECT * FROM telemetry_points WHERE sessionId = :sessionId ORDER BY epochSec ASC")
    suspend fun getTelemetryOnce(sessionId: Long): List<TelemetryPointEntity>

    @Insert
    suspend fun insertNote(note: CookNoteEntity): Long

    @Query("SELECT * FROM cook_notes WHERE sessionId = :sessionId ORDER BY epochSec ASC")
    fun observeNotes(sessionId: Long): Flow<List<CookNoteEntity>>

    @Query("SELECT * FROM cook_notes WHERE sessionId = :sessionId ORDER BY epochSec ASC")
    suspend fun getNotesOnce(sessionId: Long): List<CookNoteEntity>
}
