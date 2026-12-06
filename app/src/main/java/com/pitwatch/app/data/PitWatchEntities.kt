package com.pitwatch.app.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "cook_sessions")
data class CookSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val cutName: String = "Custom Cook",
    val weightLbs: Float = 8.0f,
    val startedAtMs: Long = System.currentTimeMillis(),
    val endedAtMs: Long? = null,
    val isActive: Boolean = false,
    val isRecipeTemplate: Boolean = false,
    val pitTargetWire: Int,
    val meat1TargetWire: Int,
    val meat2TargetWire: Int,
    val meat3TargetWire: Int,
    val meat1Name: String = "Probe 1",
    val meat2Name: String = "Probe 2",
    val meat3Name: String = "Probe 3",
    val rubAndPrepNotes: String = "",
    val fuelAndWoodSetup: String = "",
    val ambientWeather: String = "",
    val outcomeNotes: String = "",
    val ratingStars: Int = 5
)

@Entity(
    tableName = "telemetry_points",
    foreignKeys = [
        ForeignKey(
            entity = CookSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId", "epochSec"])]
)
data class TelemetryPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val epochSec: Int,
    val setTempWire: Int,
    val pitWire: Int,
    val meat1Wire: Int,
    val meat2Wire: Int,
    val meat3Wire: Int,
    val blowerRaw: Int,
    val isLidOpen: Boolean
)

@Entity(
    tableName = "cook_notes",
    foreignKeys = [
        ForeignKey(
            entity = CookSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId", "epochSec"])]
)
data class CookNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val epochSec: Int,
    val tag: String,
    val text: String
)
