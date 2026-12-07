package com.pitwatch.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pitwatch.app.PitWatchApplication
import com.pitwatch.app.data.AlarmSettings
import com.pitwatch.app.data.CookNoteEntity
import com.pitwatch.app.data.CookPreset
import com.pitwatch.app.data.CookSessionEntity
import com.pitwatch.app.data.ProbeAlarmConfig
import com.pitwatch.app.data.RampModeConfig
import com.pitwatch.app.data.RestTimerState
import com.pitwatch.app.data.SavedDeviceConfig
import com.pitwatch.app.data.TelemetryPointEntity
import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.LocalAccessMode
import com.pitwatch.app.protocol.MeatAlarmAction
import com.pitwatch.app.protocol.ProtocolConstants
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TemperatureUnits
import com.pitwatch.app.service.ActiveAlarm
import com.pitwatch.app.service.CookMonitorService
import com.pitwatch.app.service.RampEvaluationResult
import com.pitwatch.app.transport.ControllerSnapshot
import com.pitwatch.app.transport.DiscoveredDevice
import com.pitwatch.app.transport.TransportPreference
import com.pitwatch.app.ui.theme.AppThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class ProbeTelemetryStats(
    val minWire: Int? = null,
    val maxWire: Int? = null,
    val rateDegPerHour: Float? = null,
    val etaMinutes: Int? = null
)

data class HistoricalCookDetail(
    val session: CookSessionEntity,
    val points: List<TelemetryPointEntity>,
    val notes: List<CookNoteEntity>
)

data class PitWatchUiState(
    val snapshot: ControllerSnapshot = ControllerSnapshot(),
    val preference: TransportPreference = TransportPreference.AUTO,
    val savedConfig: SavedDeviceConfig = SavedDeviceConfig(),
    val discoveredDevices: List<DiscoveredDevice> = emptyList(),
    val alarmSettings: AlarmSettings = AlarmSettings(),
    val rampConfig: RampModeConfig = RampModeConfig(),
    val rampStatus: RampEvaluationResult = RampEvaluationResult(false, 0f, null, false),
    val activeAlarms: List<ActiveAlarm> = emptyList(),
    val activeSession: CookSessionEntity? = null,
    val telemetry: List<TelemetryPointEntity> = emptyList(),
    val chartTelemetry: List<TelemetryPointEntity> = emptyList(),
    val isPreCookPreview: Boolean = false,
    val notes: List<CookNoteEntity> = emptyList(),
    val pastCooks: List<CookSessionEntity> = emptyList(),
    val recipes: List<CookSessionEntity> = emptyList(),
    val ghostPoints: List<TelemetryPointEntity> = emptyList(),
    val ghostTitle: String? = null,
    val probeStats: Map<Int, ProbeTelemetryStats> = emptyMap(),
    val isDozeProtectionActive: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val restTimer: RestTimerState = RestTimerState(),
    val inspectingCook: HistoricalCookDetail? = null
)

class PitWatchViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PitWatchApplication

    private val ghostSessionId = MutableStateFlow<Long?>(null)
    private val ghostPoints = MutableStateFlow<List<TelemetryPointEntity>>(emptyList())
    private val ghostTitle = MutableStateFlow<String?>(null)
    private val preCookTelemetry = MutableStateFlow<List<TelemetryPointEntity>>(emptyList())
    private val inspectingCook = MutableStateFlow<HistoricalCookDetail?>(null)
    private var lastPreCookSec = 0

    @Volatile
    private var hasActiveCookSession = false

    init {
        viewModelScope.launch {
            app.cookRepository.activeSession.collect { sess ->
                hasActiveCookSession = (sess != null)
            }
        }
        viewModelScope.launch {
            app.transportManager.events.collect { event ->
                if (event is ControllerEvent.TempsFrame && !hasActiveCookSession) {
                    if ((event.sec - lastPreCookSec) !in 0 until 5) {
                        lastPreCookSec = event.sec
                        val pt = TelemetryPointEntity(
                            sessionId = 0L,
                            epochSec = event.sec,
                            setTempWire = event.setTempWire,
                            pitWire = event.pitWire,
                            meat1Wire = event.meat1Wire,
                            meat2Wire = event.meat2Wire,
                            meat3Wire = event.meat3Wire,
                            blowerRaw = event.blowerRaw,
                            isLidOpen = app.transportManager.snapshot.value.lidOpen
                        )
                        val cur = preCookTelemetry.value
                        preCookTelemetry.value = if (cur.size >= 720) {
                            cur.drop(cur.size - 719) + pt
                        } else {
                            cur + pt
                        }
                    }
                }
            }
        }
    }

    private val coreCombined = combine(
        app.transportManager.snapshot,
        app.transportManager.preference,
        app.preferencesStore.savedDeviceConfig,
        app.transportManager.discoveredDevices,
        app.preferencesStore.alarmSettings
    ) { snap, pref, saved, discovered, alarmCfg ->
        CoreBundle(snap, pref, saved, discovered, alarmCfg)
    }

    private val sessionCombined = combine(
        app.preferencesStore.rampConfig,
        app.alarmEngine.activeAlarms,
        app.cookRepository.activeSession,
        app.cookRepository.activeTelemetry,
        app.cookRepository.activeNotes
    ) { rampCfg, alarms, session, points, notes ->
        SessionBundle(rampCfg, alarms, session, points, notes)
    }

    private val chartSourceFlow = combine(
        app.cookRepository.activeSession,
        app.cookRepository.activeTelemetry,
        preCookTelemetry
    ) { session, activePts, previewPts ->
        if (session != null) activePts else previewPts
    }

    private val probeStatsFlow = combine(
        chartSourceFlow,
        app.preferencesStore.alarmSettings,
        app.transportManager.snapshot.map { it.scale }.distinctUntilChanged()
    ) { points, alarmCfg, scale ->
        computeProbeStats(points, alarmCfg, scale)
    }.flowOn(Dispatchers.Default)

    private val libraryCombined = combine(
        app.cookRepository.pastCooks,
        app.cookRepository.recipeTemplates,
        ghostPoints,
        ghostTitle,
        app.isDozeProtectionActive
    ) { past, recipes, ghost, ghostName, dozeActive ->
        LibraryBundle(past, recipes, ghost, ghostName, dozeActive)
    }

    private val extrasCombined = combine(
        app.preferencesStore.themeMode,
        app.preferencesStore.restTimer,
        preCookTelemetry,
        inspectingCook
    ) { themeMode, restTimer, previewPts, inspecting ->
        ExtrasBundle(themeMode, restTimer, previewPts, inspecting)
    }

    val uiState: StateFlow<PitWatchUiState> = combine(
        coreCombined,
        sessionCombined,
        libraryCombined,
        probeStatsFlow,
        extrasCombined
    ) { core, sess, lib, stats, extras ->
        val rampEval = app.rampModeController.evaluate(
            config = sess.rampCfg,
            currentSetTempWire = core.snap.setTempWire,
            meatWire = core.snap.meatWire(sess.rampCfg.controlProbeIndex),
            meatTargetWire = core.alarmCfg.probeConfig(sess.rampCfg.controlProbeIndex)?.targetWire
                ?: TemperatureUnits.fahrenheitToWire(203),
            minSetpointWire = core.snap.minSetTempWire
        )
        val previewActive = sess.session == null && extras.preCookPts.isNotEmpty()
        val effectiveChart = if (sess.session != null) sess.points else extras.preCookPts
        PitWatchUiState(
            snapshot = core.snap,
            preference = core.pref,
            savedConfig = core.saved,
            discoveredDevices = core.discovered,
            alarmSettings = core.alarmCfg,
            rampConfig = sess.rampCfg,
            rampStatus = rampEval,
            activeAlarms = sess.alarms,
            activeSession = sess.session,
            telemetry = sess.points,
            chartTelemetry = effectiveChart,
            isPreCookPreview = previewActive,
            notes = sess.notes,
            pastCooks = lib.past,
            recipes = lib.recipes,
            ghostPoints = lib.ghost,
            ghostTitle = lib.ghostName,
            probeStats = stats,
            isDozeProtectionActive = lib.dozeActive,
            themeMode = extras.themeMode,
            restTimer = extras.restTimer,
            inspectingCook = extras.inspecting
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PitWatchUiState())

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun startMonitorService() {
        app.ensureMonitorServiceRunning()
    }

    fun setPreference(pref: TransportPreference) {
        app.transportManager.setPreference(pref)
        viewModelScope.launch {
            app.preferencesStore.updateDeviceConfig { it.copy(preference = pref) }
        }
        if (pref == TransportPreference.SIMULATOR) {
            startMonitorService()
        }
    }

    fun disconnectSmoker() {
        val hadActiveCook = uiState.value.activeSession != null
        val rt = uiState.value.restTimer
        val hasActiveRest = rt.endEpochMs > System.currentTimeMillis()
        preCookTelemetry.value = emptyList()
        lastPreCookSec = 0
        app.transportManager.disconnectAll()
        app.alarmEngine.disarmSession()
        app.alarmAudioPlayer.stop()
        app.getSystemService(android.app.NotificationManager::class.java)
            ?.cancel(CookMonitorService.NOTIFICATION_ID_ALARM)
        viewModelScope.launch {
            if (uiState.value.preference == TransportPreference.SIMULATOR) {
                app.preferencesStore.updateDeviceConfig { it.copy(preference = TransportPreference.AUTO) }
                app.transportManager.setPreference(TransportPreference.AUTO, autoConnect = false)
            }
            if (!hadActiveCook && !hasActiveRest) {
                app.stopMonitorService()
            }
        }
        com.pitwatch.app.widget.PitWatchWidgetProvider.updateAll(
            app,
            app.transportManager.snapshot.value,
            uiState.value.alarmSettings,
            false
        )
        _statusBanner.value = when {
            hadActiveCook -> "Disconnected — Cook history stays saved"
            hasActiveRest -> "Disconnected — Rest timer stays active"
            else -> "Disconnected — Overnight alerts paused"
        }
    }

    fun setScale(scale: TempScale) {
        app.transportManager.setDisplayScale(scale)
        viewModelScope.launch {
            app.preferencesStore.updateDeviceConfig { it.copy(scale = scale) }
        }
    }

    fun adjustSetpointByDisplayStep(deltaDisplayDegrees: Int) {
        val snap = uiState.value.snapshot
        val currentDisplay = TemperatureUnits.wireToDisplayRounded(snap.setTempWire, snap.scale)
        setSetpointDisplay(currentDisplay + deltaDisplayDegrees)
    }

    fun setSetpointDisplay(targetDisplayDegrees: Int) {
        val snap = uiState.value.snapshot
        val minD = TemperatureUnits.wireToDisplayRounded(snap.minSetTempWire, snap.scale)
        val maxD = TemperatureUnits.wireToDisplayRounded(snap.maxSetTempWire, snap.scale)
        val clamped = targetDisplayDegrees.coerceIn(minD, maxD)
        val wire = TemperatureUnits.displayToWire(clamped, snap.scale)
        app.rampModeController.setBasePitTarget(wire)
        app.transportManager.sendSetTemp(wire)
    }

    fun toggleOpenPit(enabled: Boolean) {
        app.transportManager.sendOpenPit(enabled)
    }

    fun toggleSimulatorLidOpen() {
        if (app.transportManager.simulator.isRunning) {
            app.transportManager.simulator.triggerLidOpen()
        }
    }

    fun updateAlarmSettings(transform: (AlarmSettings) -> AlarmSettings): AlarmSettings {
        val prev = uiState.value.alarmSettings
        val rawNext = transform(prev)
        val next = rawNext.copy(
            probes = rawNext.probes.map { p ->
                if (p.enabled && p.action == MeatAlarmAction.OFF) {
                    p.copy(action = MeatAlarmAction.ON)
                } else {
                    p
                }
            }
        )
        viewModelScope.launch {
            app.preferencesStore.saveAlarmSettings(next)
            app.cookRepository.syncActiveSessionProbeMetadata(next)
        }

        val pitChanged = next.pitAlarmEnabled != prev.pitAlarmEnabled ||
            next.pitLowWire != prev.pitLowWire ||
            next.pitHighWire != prev.pitHighWire
        if (pitChanged) {
            val setWire = uiState.value.snapshot.setTempWire
            val rangeWire = maxOf(
                (next.pitHighWire - setWire).coerceAtLeast(50),
                (setWire - next.pitLowWire).coerceAtLeast(50)
            )
            app.transportManager.sendPitAlarm(next.pitAlarmEnabled, rangeWire)
        }

        next.probes.forEach { probe ->
            val oldProbe = prev.probeConfig(probe.probeIndex)
            val probeHwChanged = oldProbe == null ||
                oldProbe.enabled != probe.enabled ||
                oldProbe.action != probe.action ||
                oldProbe.targetWire != probe.targetWire ||
                oldProbe.warmHoldWire != probe.warmHoldWire
            if (probeHwChanged) {
                app.transportManager.sendMeatAlarm(
                    sensor = probe.probeIndex,
                    action = if (probe.enabled) probe.action else MeatAlarmAction.OFF,
                    doneTempWire = probe.targetWire,
                    warmTempWire = probe.warmHoldWire
                )
            }
        }
        return next
    }

    fun updateRampConfig(
        anchorPitWire: Int? = null,
        transform: (RampModeConfig) -> RampModeConfig
    ) {
        val next = transform(uiState.value.rampConfig)
        if (next.enabled && !uiState.value.rampConfig.enabled) {
            app.rampModeController.setBasePitTarget(anchorPitWire ?: uiState.value.snapshot.setTempWire)
        }
        viewModelScope.launch {
            app.preferencesStore.saveRampConfig(next)
        }
    }

    fun acknowledgeAllAlarms() {
        app.alarmEngine.acknowledgeAll()
        app.alarmAudioPlayer.stop()
        app.getSystemService(android.app.NotificationManager::class.java)
            ?.cancel(CookMonitorService.NOTIFICATION_ID_ALARM)
        app.transportManager.sendAlarmAck()
    }

    fun snoozeAllAlarms(minutes: Int = 5) {
        app.alarmEngine.snoozeAll(minutes)
        app.alarmAudioPlayer.stop()
        app.getSystemService(android.app.NotificationManager::class.java)
            ?.cancel(CookMonitorService.NOTIFICATION_ID_ALARM)
    }

    fun triggerTestAlarm() {
        app.alarmEngine.triggerTestAlarm()
        startMonitorService()
        runCatching {
            ContextCompat.startForegroundService(
                app,
                Intent(app, CookMonitorService::class.java).apply {
                    action = CookMonitorService.ACTION_TRIGGER_TEST_ALARM
                }
            )
        }
        runCatching {
            app.startActivity(
                Intent(app, com.pitwatch.app.service.AlarmAlertActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            )
        }
    }

    private fun normalizeProbeLabel(index: Int, raw: String): String =
        raw.trim().ifBlank { ProbeAlarmConfig.defaultLabel(index) }

    fun renameProbe(probeIndex: Int, newName: String) {
        val clean = normalizeProbeLabel(probeIndex, newName)
        updateAlarmSettings { cur ->
            cur.copy(
                probes = cur.probes.map { p ->
                    if (p.probeIndex == probeIndex) p.copy(label = clean) else p
                }
            )
        }
    }

    fun startNewCook(
        title: String,
        cutName: String,
        weightLbs: Float,
        probeNames: Map<Int, String> = emptyMap()
    ) {
        val state = uiState.value
        val nextAlarms = if (probeNames.isNotEmpty()) {
            updateAlarmSettings { cur ->
                cur.copy(
                    probes = cur.probes.map { p ->
                        val custom = probeNames[p.probeIndex]
                        if (custom != null) {
                            p.copy(label = normalizeProbeLabel(p.probeIndex, custom))
                        } else {
                            p
                        }
                    }
                )
            }
        } else {
            state.alarmSettings
        }
        startMonitorService()
        preCookTelemetry.value = emptyList()
        lastPreCookSec = 0
        viewModelScope.launch {
            app.cookRepository.startNewCook(
                title = title,
                cutName = cutName,
                weightLbs = weightLbs,
                pitTargetWire = state.snapshot.setTempWire,
                alarmSettings = nextAlarms
            )
            _statusBanner.value = "Cook started: $title"
        }
    }

    fun stopActiveCook(saveAsRecipe: Boolean = false) {
        viewModelScope.launch {
            app.cookRepository.stopActiveCook(saveAsRecipe = saveAsRecipe)
            _statusBanner.value = if (saveAsRecipe) "Cook saved to Saved Cooks" else "Cook finished"
        }
    }

    fun bookmarkActiveCookAsRecipe() {
        viewModelScope.launch {
            app.cookRepository.bookmarkActiveCookAsRecipe()
            _statusBanner.value = "Saved to Saved Cooks — still tracking live"
        }
    }

    fun addCookNote(tag: String, text: String) {
        if (text.isBlank()) return
        val recentPacketSec = uiState.value.snapshot.lastPacketSec
            .takeIf { it > 0 && kotlin.math.abs(System.currentTimeMillis() / 1000L - it) <= 20L }
        viewModelScope.launch {
            app.cookRepository.addNoteToActiveCook(tag, text, recentPacketSec)
            _statusBanner.value = "Added $tag note"
        }
    }

    fun saveSessionAsRecipe(
        sessionId: Long,
        title: String,
        rub: String,
        fuel: String,
        weather: String,
        outcome: String,
        rating: Int
    ) {
        viewModelScope.launch {
            app.cookRepository.saveSessionAsRecipe(sessionId, title, rub, fuel, weather, outcome, rating)
            _statusBanner.value = "Saved \"$title\""
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            if (ghostSessionId.value == sessionId) {
                clearGhostOverlay()
            }
            app.cookRepository.deleteSession(sessionId)
        }
    }

    fun applyPreset(preset: CookPreset, weightLbs: Float, startSessionNow: Boolean) {
        val pitWire = TemperatureUnits.fahrenheitToWire(preset.pitTempF)
        val pitLowWire = TemperatureUnits.fahrenheitToWire(preset.pitLowAlarmF)
        val pitHighWire = TemperatureUnits.fahrenheitToWire(preset.pitHighAlarmF)
        val pullWire = TemperatureUnits.fahrenheitToWire(preset.pullTempF)
        val warmWire = TemperatureUnits.fahrenheitToWire(preset.keepWarmF)

        app.rampModeController.setBasePitTarget(pitWire)
        app.transportManager.sendSetTemp(pitWire)
        val nextAlarms = updateAlarmSettings { cur ->
            val updatedProbes = cur.probes.map { p ->
                if (p.probeIndex == 1) {
                    p.copy(
                        label = preset.shortName,
                        enabled = true,
                        targetWire = pullWire,
                        warmHoldWire = warmWire,
                        action = if (preset.recommendRampMode) MeatAlarmAction.KEEP_WARM else MeatAlarmAction.ON
                    )
                } else {
                    p
                }
            }
            cur.copy(
                pitAlarmEnabled = true,
                pitLowWire = pitLowWire,
                pitHighWire = pitHighWire,
                probes = updatedProbes
            )
        }
        updateRampConfig(anchorPitWire = pitWire) {
            it.copy(
                enabled = preset.recommendRampMode,
                controlProbeIndex = 1,
                holdPitWire = warmWire
            )
        }

        if (startSessionNow) {
            startMonitorService()
            preCookTelemetry.value = emptyList()
            lastPreCookSec = 0
            viewModelScope.launch {
                app.cookRepository.startNewCook(
                    title = "${preset.shortName} (${"%.1f".format(weightLbs)} lb)",
                    cutName = preset.name,
                    weightLbs = weightLbs,
                    pitTargetWire = pitWire,
                    alarmSettings = nextAlarms,
                    rubAndPrepNotes = preset.wrapAdvice,
                    fuelAndWoodSetup = "${preset.fuelSetup} | Wood: ${preset.woodPairings.joinToString()}"
                )
            }
        }
        val scale = uiState.value.snapshot.scale
        val pitDisp = TemperatureUnits.formatWireTemp(pitWire, scale, true)
        val pullDisp = TemperatureUnits.formatWireTemp(pullWire, scale, true)
        _statusBanner.value = "Applied ${preset.shortName} ($pitDisp pit • $pullDisp target)"
    }

    fun launchRecipeTemplate(recipe: CookSessionEntity) {
        app.rampModeController.setBasePitTarget(recipe.pitTargetWire)
        app.transportManager.sendSetTemp(recipe.pitTargetWire)
        val nextAlarms = updateAlarmSettings { cur ->
            val delta25 = TemperatureUnits.deltaFahrenheitToWire(25)
            cur.copy(
                pitLowWire = (recipe.pitTargetWire - delta25),
                pitHighWire = (recipe.pitTargetWire + delta25),
                probes = cur.probes.map { p ->
                    when (p.probeIndex) {
                        1 -> p.copy(label = recipe.meat1Name, targetWire = recipe.meat1TargetWire, enabled = true)
                        2 -> p.copy(label = recipe.meat2Name, targetWire = recipe.meat2TargetWire)
                        else -> p.copy(label = recipe.meat3Name, targetWire = recipe.meat3TargetWire)
                    }
                }
            )
        }
        startMonitorService()
        preCookTelemetry.value = emptyList()
        lastPreCookSec = 0
        viewModelScope.launch {
            app.cookRepository.startNewCook(
                title = "${recipe.title} (Repeat)",
                cutName = recipe.cutName,
                weightLbs = recipe.weightLbs,
                pitTargetWire = recipe.pitTargetWire,
                alarmSettings = nextAlarms,
                rubAndPrepNotes = recipe.rubAndPrepNotes,
                fuelAndWoodSetup = recipe.fuelAndWoodSetup,
                ambientWeather = recipe.ambientWeather
            )
            ghostSessionId.value = recipe.id
            ghostPoints.value = app.cookRepository.getTelemetryOnce(recipe.id)
            ghostTitle.value = recipe.title
        }
        _statusBanner.value = "Loaded cook & comparison curve: ${recipe.title}"
    }

    fun toggleGhostOverlay(session: CookSessionEntity) {
        viewModelScope.launch {
            if (ghostSessionId.value == session.id) {
                clearGhostOverlay()
                return@launch
            }
            val pts = app.cookRepository.getTelemetryOnce(session.id)
            if (pts.size < 2) {
                _statusBanner.value = "\"${session.title}\" doesn't have enough graph points to compare yet"
                return@launch
            }
            ghostSessionId.value = session.id
            ghostPoints.value = pts
            ghostTitle.value = session.title
            _statusBanner.value = "Comparing with past cook: ${session.title}"
        }
    }

    fun clearGhostOverlay() {
        ghostSessionId.value = null
        ghostPoints.value = emptyList()
        ghostTitle.value = null
    }

    fun exportCsv(sessionId: Long?, onUriReady: (Uri) -> Unit) {
        val targetId = sessionId ?: uiState.value.activeSession?.id ?: return
        viewModelScope.launch {
            runCatching {
                app.cookRepository.exportSessionCsv(targetId, uiState.value.snapshot.scale)
            }.onSuccess { uri ->
                if (uri != null) onUriReady(uri) else _statusBanner.value = "Couldn't prepare cook spreadsheet"
            }.onFailure {
                _statusBanner.value = "Couldn't export cook spreadsheet — please try again"
            }
        }
    }

    fun shareCookCardImage(onUriReady: (Uri) -> Unit) {
        val state = uiState.value
        val points = state.chartTelemetry
        if (points.size < 2) {
            _statusBanner.value = "Need a few live graph points before creating a cook card"
            return
        }
        val title = state.activeSession?.title ?: "Big Green Egg Smoke"
        val p1Name = state.alarmSettings.probeConfig(1)?.label ?: "Probe 1"
        val p2Name = state.alarmSettings.probeConfig(2)?.label ?: "Probe 2"
        viewModelScope.launch {
            runCatching {
                com.pitwatch.app.data.CookCardExporter.exportSummaryPng(
                    context = app,
                    title = title,
                    subtitle = state.activeSession?.cutName.orEmpty(),
                    weightLbs = state.activeSession?.weightLbs,
                    points = points,
                    notes = state.notes,
                    scale = state.snapshot.scale,
                    probe1Label = p1Name,
                    probe2Label = p2Name,
                    probeStats = state.probeStats
                )
            }.onSuccess { uri ->
                if (uri != null) onUriReady(uri) else _statusBanner.value = "Couldn't generate cook summary image"
            }.onFailure {
                _statusBanner.value = "Couldn't generate cook summary image"
            }
        }
    }

    fun scanForControllers() = app.transportManager.startDiscovery()

    fun connectDiscovered(device: DiscoveredDevice, pin: Int?) {
        app.transportManager.connectDiscovered(device, pin)
        viewModelScope.launch {
            app.preferencesStore.updateDeviceConfig { cur ->
                cur.copy(
                    preference = if (cur.preference == TransportPreference.SIMULATOR) TransportPreference.AUTO else cur.preference,
                    bleAddress = device.bleAddress ?: cur.bleAddress,
                    lanHost = device.lanHost ?: cur.lanHost,
                    deviceId = device.deviceId ?: cur.deviceId,
                    pin = pin ?: cur.pin
                )
            }
        }
    }

    fun connectBleWithPin(pin: Int?): Boolean {
        val cleanPin = pin?.takeIf { it in 2..9999 }
        val ok = app.transportManager.connectSavedBleWithPin(cleanPin)
        if (ok && cleanPin != null) {
            viewModelScope.launch {
                app.preferencesStore.updateDeviceConfig { cur -> cur.copy(pin = cleanPin) }
            }
        }
        return ok
    }

    fun connectManualLan(host: String, pin: Int?, deviceId: Int, isSoftAp: Boolean = false) {
        app.transportManager.connectManualLan(host, ProtocolConstants.MQTT_PORT, pin, deviceId, isSoftAp)
        viewModelScope.launch {
            app.preferencesStore.updateDeviceConfig { cur ->
                cur.copy(
                    preference = if (cur.preference == TransportPreference.SIMULATOR) TransportPreference.AUTO else cur.preference,
                    lanHost = host.trim(),
                    deviceId = if (deviceId > 0) deviceId else cur.deviceId,
                    pin = pin ?: cur.pin
                )
            }
        }
    }

    fun toggleThemeMode() {
        val next = if (uiState.value.themeMode == AppThemeMode.DARK) AppThemeMode.DAYLIGHT else AppThemeMode.DARK
        setThemeMode(next)
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            app.preferencesStore.setThemeMode(mode)
        }
    }

    fun startRestTimer(minutes: Int, label: String) {
        val endMs = System.currentTimeMillis() + minutes * 60_000L
        startMonitorService()
        viewModelScope.launch {
            app.preferencesStore.setRestTimer(endMs, label.ifBlank { "Rest" })
            _statusBanner.value = "Rest timer started (${minutes}m)"
        }
    }

    fun cancelRestTimer() {
        viewModelScope.launch {
            app.preferencesStore.clearRestTimer()
            _statusBanner.value = "Rest timer cancelled"
        }
    }

    fun sendCookProgram(
        smokeTempWire: Int,
        smokeDurationSec: Int,
        cookTempWire: Int,
        endByTemp: Boolean,
        cookDurationSec: Int,
        cookTargetTempWire: Int,
        holdTempWire: Int
    ) {
        app.transportManager.sendCookProgram(
            smokeTempWire = smokeTempWire,
            smokeDurationSec = smokeDurationSec,
            cookTempWire = cookTempWire,
            endByTemp = endByTemp,
            cookDurationSec = cookDurationSec,
            cookTargetTempWire = cookTargetTempWire,
            holdTempWire = holdTempWire
        )
        _statusBanner.value = "Started 3-stage Smoke → Cook → Hold program"
    }

    fun openHistoricalCook(sessionId: Long) {
        viewModelScope.launch {
            val targetSess = uiState.value.pastCooks.firstOrNull { it.id == sessionId }
                ?: app.cookRepository.getSessionById(sessionId)
            val pts = app.cookRepository.getTelemetryOnce(sessionId)
            val notes = app.cookRepository.getNotesOnce(sessionId)
            if (targetSess != null) {
                inspectingCook.value = HistoricalCookDetail(targetSess, pts, notes)
            }
        }
    }

    fun closeHistoricalCook() {
        inspectingCook.value = null
    }

    fun setLocalAccess(mode: LocalAccessMode) = app.transportManager.sendLocalAccess(mode)

    fun scanControllerWifi() = app.transportManager.sendWifiScan()

    fun provisionControllerWifi(ssid: String, password: String) {
        app.transportManager.sendWifiProvisioning(ssid, password)
        _statusBanner.value = "Sent Wi-Fi network \"$ssid\" to EGG Genius"
    }

    // Simulator faults for live verification
    fun simTriggerPitSpike() = app.transportManager.simulator.triggerPitSpike()
    fun simTriggerPitDrop() = app.transportManager.simulator.triggerPitDrop()
    fun simTriggerPacketLoss() = app.transportManager.simulator.triggerPacketLoss(70)
    fun simFastForwardMeat() = app.transportManager.simulator.fastForwardMeatNearTarget(1, 3.0)

    private data class CoreBundle(
        val snap: ControllerSnapshot,
        val pref: TransportPreference,
        val saved: SavedDeviceConfig,
        val discovered: List<DiscoveredDevice>,
        val alarmCfg: AlarmSettings
    )

    private data class SessionBundle(
        val rampCfg: RampModeConfig,
        val alarms: List<ActiveAlarm>,
        val session: CookSessionEntity?,
        val points: List<TelemetryPointEntity>,
        val notes: List<CookNoteEntity>
    )

    private data class LibraryBundle(
        val past: List<CookSessionEntity>,
        val recipes: List<CookSessionEntity>,
        val ghost: List<TelemetryPointEntity>,
        val ghostName: String?,
        val dozeActive: Boolean
    )

    private data class ExtrasBundle(
        val themeMode: AppThemeMode,
        val restTimer: RestTimerState,
        val preCookPts: List<TelemetryPointEntity>,
        val inspecting: HistoricalCookDetail?
    )
}

internal fun computeProbeStats(
    points: List<TelemetryPointEntity>,
    alarmCfg: AlarmSettings,
    scale: TempScale
): Map<Int, ProbeTelemetryStats> {
    if (points.isEmpty()) return emptyMap()
    val minW = IntArray(4) { Int.MAX_VALUE }
    val maxW = IntArray(4) { Int.MIN_VALUE }

    // Single pass over all telemetry points for all 4 probes (avoids 4x 12,960 scans on 18h cooks)
    for (pt in points) {
        val raw0 = pt.pitWire
        if (TemperatureUnits.isValidReading(raw0)) {
            if (raw0 < minW[0]) minW[0] = raw0
            if (raw0 > maxW[0]) maxW[0] = raw0
        }
        val raw1 = pt.meat1Wire
        if (TemperatureUnits.isValidReading(raw1)) {
            if (raw1 < minW[1]) minW[1] = raw1
            if (raw1 > maxW[1]) maxW[1] = raw1
        }
        val raw2 = pt.meat2Wire
        if (TemperatureUnits.isValidReading(raw2)) {
            if (raw2 < minW[2]) minW[2] = raw2
            if (raw2 > maxW[2]) maxW[2] = raw2
        }
        val raw3 = pt.meat3Wire
        if (TemperatureUnits.isValidReading(raw3)) {
            if (raw3 < minW[3]) minW[3] = raw3
            if (raw3 > maxW[3]) maxW[3] = raw3
        }
    }

    val recentWindow = points.takeLast(minOf(points.size, 150))
    val latestPitWire = recentWindow.lastOrNull { TemperatureUnits.isValidReading(it.pitWire) }?.pitWire
    val result = mutableMapOf<Int, ProbeTelemetryStats>()

    for (probeIdx in 0..3) {
        if (minW[probeIdx] == Int.MAX_VALUE || maxW[probeIdx] == Int.MIN_VALUE) {
            result[probeIdx] = ProbeTelemetryStats()
            continue
        }

        var ratePerHr: Float? = null
        var etaMin: Int? = null
        var firstValidSec: Int? = null
        var firstValidRaw = 0
        var lastValidSec = 0
        var lastValidRaw = 0
        var validCount = 0
        for (pt in recentWindow) {
            val raw = when (probeIdx) {
                0 -> pt.pitWire
                1 -> pt.meat1Wire
                2 -> pt.meat2Wire
                else -> pt.meat3Wire
            }
            if (TemperatureUnits.isValidReading(raw)) {
                if (firstValidSec == null) {
                    firstValidSec = pt.epochSec
                    firstValidRaw = raw
                }
                lastValidSec = pt.epochSec
                lastValidRaw = raw
                validCount++
            }
        }
        if (validCount >= 2 && firstValidSec != null) {
            val dtHours = (lastValidSec - firstValidSec) / 3600.0f
            val firstDisp = TemperatureUnits.wireToDisplayFloat(firstValidRaw, scale)
            val lastDisp = TemperatureUnits.wireToDisplayFloat(lastValidRaw, scale)
            if (dtHours > 0.002f && firstDisp != null && lastDisp != null) {
                ratePerHr = (lastDisp - firstDisp) / dtHours
                if (
                    probeIdx in 1..3 &&
                    dtHours >= 5f / 60f &&
                    (lastValidRaw - firstValidRaw) >= 8 &&
                    latestPitWire != null &&
                    latestPitWire >= 500
                ) {
                    val wireRatePerHr = (lastValidRaw - firstValidRaw) / dtHours
                    if (wireRatePerHr >= 11f) {
                        val targetW = alarmCfg.probeConfig(probeIdx)?.targetWire
                        if (targetW != null && targetW > lastValidRaw) {
                            val estMin = (((targetW - lastValidRaw) / wireRatePerHr) * 60f).roundToInt()
                            if (estMin in 1..(18 * 60)) {
                                etaMin = estMin
                            }
                        }
                    }
                }
            }
        }
        result[probeIdx] = ProbeTelemetryStats(minW[probeIdx], maxW[probeIdx], ratePerHr, etaMin)
    }
    return result
}
