package com.pitwatch.app.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class CookRepository(
    private val context: Context,
    private val dao: PitWatchDao
) {
    val activeSession: Flow<CookSessionEntity?> = dao.observeActiveSession()
    val pastCooks: Flow<List<CookSessionEntity>> = dao.observePastCooks()
    val recipeTemplates: Flow<List<CookSessionEntity>> = dao.observeRecipes()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val activeTelemetry: Flow<List<TelemetryPointEntity>> = activeSession.flatMapLatest { session ->
        if (session == null) flowOf(emptyList()) else dao.observeTelemetry(session.id)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val activeNotes: Flow<List<CookNoteEntity>> = activeSession.flatMapLatest { session ->
        if (session == null) flowOf(emptyList()) else dao.observeNotes(session.id)
    }

    @Volatile
    private var cachedActiveSessionId: Long? = null

    @Volatile
    private var lastRecordedSecBySession: Long = -1L

    @Volatile
    private var lastRecordedEpochSec: Int = 0

    suspend fun getTelemetryOnce(sessionId: Long): List<TelemetryPointEntity> =
        dao.getTelemetryOnce(sessionId)

    suspend fun getNotesOnce(sessionId: Long): List<CookNoteEntity> =
        dao.getNotesOnce(sessionId)

    suspend fun startNewCook(
        title: String,
        cutName: String,
        weightLbs: Float,
        pitTargetWire: Int,
        alarmSettings: AlarmSettings,
        rubAndPrepNotes: String = "",
        fuelAndWoodSetup: String = "",
        ambientWeather: String = ""
    ): Long {
        val nowMs = System.currentTimeMillis()
        val p1 = alarmSettings.probeConfig(1)
        val p2 = alarmSettings.probeConfig(2)
        val p3 = alarmSettings.probeConfig(3)
        val id = dao.startSessionReplacingActive(
            endedAtMs = nowMs,
            newSession = CookSessionEntity(
                title = title.ifBlank { "Backyard Cook" },
                cutName = cutName,
                weightLbs = weightLbs,
                startedAtMs = nowMs,
                isActive = true,
                isRecipeTemplate = false,
                pitTargetWire = pitTargetWire,
                meat1TargetWire = p1?.targetWire ?: TemperatureUnits.fahrenheitToWire(203),
                meat2TargetWire = p2?.targetWire ?: TemperatureUnits.fahrenheitToWire(203),
                meat3TargetWire = p3?.targetWire ?: TemperatureUnits.fahrenheitToWire(203),
                meat1Name = p1?.label ?: "Probe 1",
                meat2Name = p2?.label ?: "Probe 2",
                meat3Name = p3?.label ?: "Probe 3",
                rubAndPrepNotes = rubAndPrepNotes,
                fuelAndWoodSetup = fuelAndWoodSetup,
                ambientWeather = ambientWeather
            )
        )
        cachedActiveSessionId = id
        lastRecordedSecBySession = id
        lastRecordedEpochSec = 0
        return id
    }

    suspend fun stopActiveCook(
        outcomeNotes: String? = null,
        ratingStars: Int? = null,
        saveAsRecipe: Boolean = false
    ) {
        val active = dao.getActiveSessionOnce() ?: return
        cachedActiveSessionId = null
        dao.updateSession(
            active.copy(
                isActive = false,
                endedAtMs = System.currentTimeMillis(),
                outcomeNotes = outcomeNotes ?: active.outcomeNotes,
                ratingStars = ratingStars ?: active.ratingStars,
                isRecipeTemplate = saveAsRecipe || active.isRecipeTemplate
            )
        )
    }

    suspend fun bookmarkActiveCookAsRecipe() {
        val active = dao.getActiveSessionOnce() ?: return
        if (!active.isRecipeTemplate) {
            dao.updateSession(active.copy(isRecipeTemplate = true))
        }
    }

    suspend fun saveSessionAsRecipe(
        sessionId: Long,
        title: String,
        rubAndPrepNotes: String,
        fuelAndWoodSetup: String,
        ambientWeather: String,
        outcomeNotes: String,
        ratingStars: Int
    ) {
        val existing = dao.getSessionById(sessionId) ?: return
        dao.updateSession(
            existing.copy(
                title = title.ifBlank { existing.title },
                isRecipeTemplate = true,
                rubAndPrepNotes = rubAndPrepNotes,
                fuelAndWoodSetup = fuelAndWoodSetup,
                ambientWeather = ambientWeather,
                outcomeNotes = outcomeNotes,
                ratingStars = ratingStars.coerceIn(1, 5)
            )
        )
    }

    suspend fun deleteSession(sessionId: Long) = dao.deleteSession(sessionId)

    suspend fun getSessionById(sessionId: Long): CookSessionEntity? = dao.getSessionById(sessionId)

    suspend fun syncActiveSessionProbeMetadata(alarmSettings: AlarmSettings) {
        val p1 = alarmSettings.probeConfig(1)
        val p2 = alarmSettings.probeConfig(2)
        val p3 = alarmSettings.probeConfig(3)
        dao.updateActiveSessionProbes(
            m1 = p1?.label ?: "Probe 1",
            m2 = p2?.label ?: "Probe 2",
            m3 = p3?.label ?: "Probe 3",
            t1 = p1?.targetWire ?: TemperatureUnits.fahrenheitToWire(203),
            t2 = p2?.targetWire ?: TemperatureUnits.fahrenheitToWire(203),
            t3 = p3?.targetWire ?: TemperatureUnits.fahrenheitToWire(203)
        )
    }

    suspend fun addNoteToActiveCook(tag: String, text: String, epochSec: Int? = null) {
        val active = dao.getActiveSessionOnce() ?: return
        val sec = epochSec ?: (System.currentTimeMillis() / 1000L).toInt()
        dao.insertNote(
            CookNoteEntity(
                sessionId = active.id,
                epochSec = sec,
                tag = tag,
                text = text.trim()
            )
        )
    }

    suspend fun recordTelemetryIfNeeded(
        frame: ControllerEvent.TempsFrame,
        isLidOpen: Boolean,
        minIntervalSec: Int = 5
    ) {
        val cachedId = cachedActiveSessionId
        val fastDelta = frame.sec - lastRecordedEpochSec
        if (cachedId != null && cachedId == lastRecordedSecBySession && fastDelta in 0 until minIntervalSec) {
            return
        }
        val active = dao.getActiveSessionOnce()
        cachedActiveSessionId = active?.id
        if (active == null) return
        val delta = frame.sec - lastRecordedEpochSec
        if (active.id == lastRecordedSecBySession && delta in 0 until minIntervalSec) {
            return
        }
        lastRecordedSecBySession = active.id
        lastRecordedEpochSec = frame.sec
        dao.insertTelemetry(
            TelemetryPointEntity(
                sessionId = active.id,
                epochSec = frame.sec,
                setTempWire = frame.setTempWire,
                pitWire = frame.pitWire,
                meat1Wire = frame.meat1Wire,
                meat2Wire = frame.meat2Wire,
                meat3Wire = frame.meat3Wire,
                blowerRaw = frame.blowerRaw,
                isLidOpen = isLidOpen
            )
        )
    }

    suspend fun exportSessionCsv(sessionId: Long, scale: TempScale): Uri? = withContext(Dispatchers.IO) {
        val session = dao.getSessionById(sessionId) ?: return@withContext null
        val points = dao.getTelemetryOnce(sessionId)
        val notes = dao.getNotesOnce(sessionId)
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val safeName = session.title.replace(Regex("[^a-zA-Z0-9_-]+"), "_").take(32)
        val file = File(exportDir, "pitwatch_${safeName}_${session.id}.csv")

        file.bufferedWriter().use { out ->
            out.append(buildSessionCsv(session, points, notes, scale))
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}

internal fun buildSessionCsv(
    session: CookSessionEntity,
    points: List<TelemetryPointEntity>,
    notes: List<CookNoteEntity>,
    scale: TempScale
): String {
    val sb = StringBuilder()
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    val notesByPointIdx = attachNotesToNearestPoints(points, notes)

    sb.appendLine("# PitWatch Cook Export: ${csvEscape(session.title)} (${csvEscape(session.cutName)}, ${session.weightLbs} lbs)")
    sb.appendLine("# Notes: ${csvEscape(session.rubAndPrepNotes)} | Fuel: ${csvEscape(session.fuelAndWoodSetup)}")
    sb.appendLine(
        "timestamp,epoch_sec,set_temp,pit_temp,${csvEscape(session.meat1Name)},${csvEscape(session.meat2Name)},${csvEscape(session.meat3Name)},blower_pct,lid_open,note"
    )

    if (points.isEmpty()) {
        for (note in notes) {
            val ts = fmt.format(Date(note.epochSec * 1000L))
            val noteText = "[${note.tag}] ${note.text}"
            sb.appendLine("$ts,${note.epochSec},,,,,,,false,${csvEscape(noteText)}")
        }
    } else {
        points.forEachIndexed { idx, pt ->
            val ts = fmt.format(Date(pt.epochSec * 1000L))
            val setDisp = TemperatureUnits.wireToDisplayFloat(pt.setTempWire, scale)?.let { "%.1f".format(Locale.US, it) } ?: ""
            val pitDisp = TemperatureUnits.wireToDisplayFloat(pt.pitWire, scale)?.let { "%.1f".format(Locale.US, it) } ?: ""
            val m1Disp = TemperatureUnits.wireToDisplayFloat(pt.meat1Wire, scale)?.let { "%.1f".format(Locale.US, it) } ?: ""
            val m2Disp = TemperatureUnits.wireToDisplayFloat(pt.meat2Wire, scale)?.let { "%.1f".format(Locale.US, it) } ?: ""
            val m3Disp = TemperatureUnits.wireToDisplayFloat(pt.meat3Wire, scale)?.let { "%.1f".format(Locale.US, it) } ?: ""
            val blower = TemperatureUnits.blowerToPercent(pt.blowerRaw)
            val noteRaw = notesByPointIdx[idx]?.joinToString("; ") { "[${it.tag}] ${it.text}" } ?: ""
            sb.appendLine("$ts,${pt.epochSec},$setDisp,$pitDisp,$m1Disp,$m2Disp,$m3Disp,$blower,${pt.isLidOpen},${csvEscape(noteRaw)}")
        }
    }
    return sb.toString()
}

internal fun attachNotesToNearestPoints(
    points: List<TelemetryPointEntity>,
    notes: List<CookNoteEntity>
): Map<Int, List<CookNoteEntity>> {
    if (points.isEmpty() || notes.isEmpty()) return emptyMap()
    val result = mutableMapOf<Int, MutableList<CookNoteEntity>>()
    for (note in notes) {
        var lo = 0
        var hi = points.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (points[mid].epochSec < note.epochSec) lo = mid + 1 else hi = mid
        }
        val bestIdx = if (lo > 0 && abs(points[lo - 1].epochSec - note.epochSec) <= abs(points[lo].epochSec - note.epochSec)) {
            lo - 1
        } else {
            lo
        }
        result.getOrPut(bestIdx) { mutableListOf() }.add(note)
    }
    return result
}

internal fun csvEscape(raw: String): String {
    var cleaned = raw.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ').trim()
    if (cleaned.isNotEmpty() && cleaned[0] in charArrayOf('=', '+', '-', '@', '\t')) {
        cleaned = "'$cleaned"
    }
    return if (cleaned.contains(',') || cleaned.contains('"') || cleaned.startsWith('\'')) {
        "\"${cleaned.replace("\"", "\"\"")}\""
    } else {
        cleaned
    }
}
