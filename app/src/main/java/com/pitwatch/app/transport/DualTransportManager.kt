package com.pitwatch.app.transport

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.LocalAccessMode
import com.pitwatch.app.protocol.MeatAlarmAction
import com.pitwatch.app.protocol.ProtocolCommands
import com.pitwatch.app.protocol.ProtocolConstants
import com.pitwatch.app.protocol.TempScale
import com.pitwatch.app.protocol.TransportKind
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Dual-connectivity hardware orchestrator coordinating Local Wi-Fi/SoftAP MQTT and BLE Direct Connect
 * (plus offline Demo Simulator). Deduplicates `temps` packets before dispatch, protects intentional
 * disconnects, and runs bounded exponential-backoff reconnection on transient drops.
 */
class DualTransportManager(context: Context) {
    private val exceptionHandler = CoroutineExceptionHandler { _, t ->
        Log.e("PitWatchTransport", "Transport coroutine failure", t)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)

    private val _snapshot = MutableStateFlow(ControllerSnapshot())
    val snapshot: StateFlow<ControllerSnapshot> = _snapshot.asStateFlow()

    private val _events = MutableSharedFlow<ControllerEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<ControllerEvent> = _events.asSharedFlow()

    private val _preference = MutableStateFlow(TransportPreference.AUTO)
    val preference: StateFlow<TransportPreference> = _preference.asStateFlow()

    @Volatile
    var isIntentionalDisconnect: Boolean = true
        private set

    @Volatile
    private var savedBleAddress: String? = null

    @Volatile
    private var savedLanHost: String? = null

    @Volatile
    private var savedLanPort: Int = ProtocolConstants.MQTT_PORT

    @Volatile
    private var savedPin: Int? = null

    @Volatile
    private var savedDeviceId: Int = 0

    @Volatile
    private var lastFrameSec: Int = -1

    @Volatile
    private var lastCookId: Int = -1

    @Volatile
    private var userRequestedNoLocalAccess: Boolean = false

    @Volatile
    private var autoEnabledLocalAccessInSession: Boolean = false

    @Volatile
    private var lanReceivedFirstEvent: Boolean = false

    private val reconnectPolicy = ReconnectPolicy()

    private var wifiScanTimeoutJob: Job? = null
    private var discoveryTimeoutJob: Job? = null
    private var reconnectJob: Job? = null
    private var lanPromotionJob: Job? = null

    private val bleTransport: BleTransport = BleTransport(
        context = context,
        onEvent = ::handleControllerEvent,
        onStatusChange = { stage, note, rssi, blePinRequired ->
            _snapshot.update { cur ->
                val bleUp = stage == ConnectionStage.CONNECTED
                val lanKind = cur.activeTransport.takeIf { it == TransportKind.SOFTAP } ?: TransportKind.LAN
                val activeKind = resolveActiveKind(bleUp, cur.lanConnected, simulator.isRunning, lanKind)
                val activeStage = if (activeKind == TransportKind.BLE) stage else cur.connectionStage
                cur.copy(
                    bleConnected = bleUp,
                    activeTransport = activeKind,
                    connectionStage = if (activeKind == TransportKind.NONE) stage else activeStage,
                    pinRequired = when {
                        bleUp -> false
                        blePinRequired -> true
                        stage == ConnectionStage.CONNECTING || stage == ConnectionStage.AUTHENTICATING -> false
                        else -> cur.pinRequired
                    },
                    rssi = rssi ?: cur.rssi,
                    statusNote = note
                )
            }
            if (stage == ConnectionStage.CONNECTED) {
                reconnectPolicy.resetBackoff()
                reconnectJob?.cancel()
                scheduleLanPromotionIfEligible()
            } else if (stage == ConnectionStage.DISCONNECTED && !isIntentionalDisconnect && !blePinRequired) {
                if (!_snapshot.value.pinRequired) {
                    val host = savedLanHost
                    val now = SystemClock.elapsedRealtime()
                    if (_preference.value == TransportPreference.AUTO &&
                        !host.isNullOrBlank() &&
                        !lanTransport.isReady &&
                        reconnectPolicy.canAttemptImmediateLanFailover(now)
                    ) {
                        reconnectPolicy.markLanAttempt(now)
                        reconnectPolicy.preferBleNext()
                        lanTransport.connect(host, savedLanPort, savedPin, savedDeviceId, isSoftAp = false)
                    } else {
                        reconnectPolicy.preferLanNext()
                        scheduleReconnect()
                    }
                }
            }
        }
    )

    private val lanTransport: LanMqttTransport = LanMqttTransport(
        context = context,
        onEvent = ::handleLanControllerEvent,
        onStatusChange = { kind, stage, note, softAp, lanPinRequired ->
            _snapshot.update { cur ->
                val lanUp = stage == ConnectionStage.CONNECTED
                val activeKind = resolveActiveKind(cur.bleConnected, lanUp, simulator.isRunning, kind)
                cur.copy(
                    lanConnected = lanUp,
                    softApDetected = softAp,
                    activeTransport = activeKind,
                    connectionStage = when {
                        lanUp -> ConnectionStage.CONNECTED
                        cur.bleConnected -> ConnectionStage.CONNECTED
                        simulator.isRunning -> ConnectionStage.CONNECTED
                        else -> stage
                    },
                    pinRequired = when {
                        lanUp -> false
                        lanPinRequired -> true
                        else -> cur.pinRequired
                    },
                    statusNote = note
                )
            }
            if (stage == ConnectionStage.CONNECTED) {
                reconnectPolicy.resetBackoff()
                reconnectJob?.cancel()
                lanPromotionJob?.cancel()
            } else if (stage == ConnectionStage.DISCONNECTED &&
                !isIntentionalDisconnect &&
                !simulator.isRunning &&
                !lanPinRequired
            ) {
                lanReceivedFirstEvent = false
                val bleAddr = savedBleAddress
                val now = SystemClock.elapsedRealtime()
                if (_preference.value == TransportPreference.AUTO &&
                    !bleAddr.isNullOrBlank() &&
                    bleTransport.isDisconnected &&
                    !_snapshot.value.pinRequired &&
                    reconnectPolicy.canAttemptImmediateBleFailover(now)
                ) {
                    reconnectPolicy.markBleAttempt(now)
                    reconnectPolicy.preferLanNext()
                    bleTransport.connect(bleAddr, savedPin)
                } else {
                    reconnectPolicy.preferBleNext()
                    scheduleReconnect()
                }
            }
        },
        onWifiAvailable = {
            if (!isIntentionalDisconnect && !simulator.isRunning && !_snapshot.value.pinRequired) {
                val pref = _preference.value
                val host = savedLanHost
                if (!lanTransport.isActiveOrConnecting && bleTransport.isDisconnected && (pref == TransportPreference.AUTO || pref == TransportPreference.LAN_ONLY)) {
                    reconnectPolicy.resetBackoff()
                    reconnectJob?.cancel()
                    scheduleReconnect(immediate = true)
                } else if (pref == TransportPreference.AUTO && bleTransport.isReady && !lanTransport.isActiveOrConnecting && !host.isNullOrBlank()) {
                    scheduleLanPromotionIfEligible(initialDelayMs = 1_000L)
                }
            }
        }
    )

    val simulator = SimulatedTransport(onEvent = ::handleControllerEvent)

    val discoveredDevices: StateFlow<List<DiscoveredDevice>> =
        combine(bleTransport.discoveredDevices, lanTransport.discoveredDevices) { ble, lan ->
            lan + ble
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        lanTransport.startNetworkMonitor()
    }

    fun hasBlePermissions(): Boolean = bleTransport.hasBlePermissions()

    fun setPreference(pref: TransportPreference, autoConnect: Boolean = true) {
        _preference.value = pref
        reconnectJob?.cancel()
        lanPromotionJob?.cancel()
        reconnectPolicy.resetAll()
        when (pref) {
            TransportPreference.SIMULATOR -> {
                isIntentionalDisconnect = false
                bleTransport.disconnect()
                lanTransport.disconnect()
                lastFrameSec = -1
                lastCookId = -1
                simulator.start()
                _snapshot.update {
                    it.copy(
                        activeTransport = TransportKind.SIMULATOR,
                        connectionStage = ConnectionStage.CONNECTED,
                        pinRequired = false,
                        statusNote = "Demo Mode"
                    )
                }
            }

            TransportPreference.BLE_ONLY -> {
                simulator.stop()
                lanTransport.disconnect()
                val bleAddr = savedBleAddress
                if (autoConnect && !bleAddr.isNullOrBlank()) {
                    isIntentionalDisconnect = false
                    bleTransport.connect(bleAddr, savedPin)
                } else {
                    isIntentionalDisconnect = true
                    resetDisconnectedSnapshot()
                }
            }

            TransportPreference.LAN_ONLY -> {
                simulator.stop()
                bleTransport.disconnect()
                val host = savedLanHost
                if (autoConnect && !host.isNullOrBlank()) {
                    isIntentionalDisconnect = false
                    lanTransport.connect(host, savedLanPort, savedPin, savedDeviceId, isSoftAp = false)
                } else {
                    isIntentionalDisconnect = true
                    resetDisconnectedSnapshot()
                }
            }

            TransportPreference.AUTO -> {
                simulator.stop()
                val host = savedLanHost
                val bleAddr = savedBleAddress
                if (autoConnect && !host.isNullOrBlank()) {
                    isIntentionalDisconnect = false
                    lanTransport.connect(host, savedLanPort, savedPin, savedDeviceId, isSoftAp = false)
                } else if (autoConnect && !bleAddr.isNullOrBlank()) {
                    isIntentionalDisconnect = false
                    bleTransport.connect(bleAddr, savedPin)
                } else {
                    isIntentionalDisconnect = true
                    resetDisconnectedSnapshot()
                }
            }
        }
    }

    private fun resetDisconnectedSnapshot() {
        _snapshot.update { cur ->
            val lanUp = cur.lanConnected
            val bleUp = cur.bleConnected
            val simUp = simulator.isRunning
            if (lanUp || bleUp || simUp) {
                cur
            } else {
                cur.copy(
                    activeTransport = TransportKind.NONE,
                    connectionStage = ConnectionStage.DISCONNECTED,
                    pinRequired = false,
                    statusNote = "Not connected"
                )
            }
        }
    }

    fun restoreSavedTarget(bleAddress: String?, lanHost: String?, pin: Int?, deviceId: Int) {
        if (!bleAddress.isNullOrBlank()) savedBleAddress = bleAddress
        if (!lanHost.isNullOrBlank()) savedLanHost = lanHost
        if (pin != null && pin > 1) savedPin = pin
        if (deviceId > 0) {
            savedDeviceId = deviceId
            lanTransport.updateDeviceId(deviceId)
        }
    }

    fun startDiscovery() {
        discoveryTimeoutJob?.cancel()
        _snapshot.update { it.copy(isDiscovering = true) }
        bleTransport.startScan()
        lanTransport.startDiscovery()
        discoveryTimeoutJob = scope.launch {
            delay(12_000L)
            _snapshot.update { it.copy(isDiscovering = false) }
        }
    }

    fun stopDiscovery() {
        discoveryTimeoutJob?.cancel()
        discoveryTimeoutJob = null
        bleTransport.stopScan()
        lanTransport.stopDiscovery()
        _snapshot.update { it.copy(isDiscovering = false) }
    }

    fun connectDiscovered(device: DiscoveredDevice, pin: Int?) {
        stopDiscovery()
        reconnectJob?.cancel()
        lanPromotionJob?.cancel()
        reconnectPolicy.resetAll()
        lastFrameSec = -1
        lastCookId = -1
        autoEnabledLocalAccessInSession = false
        savedPin = pin?.takeIf { it > 1 } ?: savedPin
        if (pin != null && pin > 1) {
            _snapshot.update { it.copy(pinRequired = false) }
        }
        device.deviceId?.let {
            savedDeviceId = it
            lanTransport.updateDeviceId(it)
        }
        when (device.transport) {
            TransportKind.BLE -> {
                val addr = device.bleAddress ?: return
                savedBleAddress = addr
                isIntentionalDisconnect = false
                if (_preference.value == TransportPreference.SIMULATOR) {
                    _preference.value = TransportPreference.AUTO
                }
                simulator.stop()
                bleTransport.connect(addr, savedPin)
            }

            TransportKind.LAN, TransportKind.SOFTAP -> {
                val host = device.lanHost ?: return
                savedLanHost = host
                savedLanPort = device.lanPort
                isIntentionalDisconnect = false
                if (_preference.value == TransportPreference.SIMULATOR) {
                    _preference.value = TransportPreference.AUTO
                }
                simulator.stop()
                lanTransport.connect(
                    host = host,
                    port = device.lanPort,
                    pin = savedPin,
                    deviceId = savedDeviceId,
                    isSoftAp = device.transport == TransportKind.SOFTAP
                )
            }

            else -> Unit
        }
    }

    fun connectSavedBleWithPin(pin: Int?): Boolean {
        val bleAddr = savedBleAddress
            ?: discoveredDevices.value.firstOrNull { it.transport == TransportKind.BLE }?.bleAddress
            ?: return false
        savedBleAddress = bleAddr
        if (pin != null && pin > 1) {
            savedPin = pin
        }
        _snapshot.update { it.copy(pinRequired = false) }
        isIntentionalDisconnect = false
        reconnectJob?.cancel()
        lanPromotionJob?.cancel()
        reconnectPolicy.resetAll()
        autoEnabledLocalAccessInSession = false
        simulator.stop()
        if (_preference.value == TransportPreference.SIMULATOR) {
            _preference.value = TransportPreference.AUTO
        }
        bleTransport.connect(bleAddr, savedPin)
        return true
    }

    fun connectManualLan(host: String, port: Int, pin: Int?, deviceId: Int, isSoftAp: Boolean = false) {
        stopDiscovery()
        reconnectJob?.cancel()
        lanPromotionJob?.cancel()
        reconnectPolicy.resetAll()
        lastFrameSec = -1
        lastCookId = -1
        savedLanHost = host.trim()
        savedLanPort = port
        savedPin = pin?.takeIf { it > 1 } ?: savedPin
        if (deviceId > 0) {
            savedDeviceId = deviceId
            lanTransport.updateDeviceId(deviceId)
        }
        isIntentionalDisconnect = false
        simulator.stop()
        if (_preference.value == TransportPreference.SIMULATOR) {
            _preference.value = TransportPreference.AUTO
        }
        lanTransport.connect(host.trim(), port, savedPin, savedDeviceId, isSoftAp = isSoftAp)
    }

    fun disconnectAll() {
        isIntentionalDisconnect = true
        reconnectJob?.cancel()
        reconnectJob = null
        lanPromotionJob?.cancel()
        lanPromotionJob = null
        reconnectPolicy.resetAll()
        lanReceivedFirstEvent = false
        lastFrameSec = -1
        lastCookId = -1
        autoEnabledLocalAccessInSession = false
        wifiScanTimeoutJob?.cancel()
        wifiScanTimeoutJob = null
        discoveryTimeoutJob?.cancel()
        discoveryTimeoutJob = null
        simulator.stop()
        bleTransport.disconnect("Not connected")
        lanTransport.disconnect()
        _snapshot.update {
            it.copy(
                activeTransport = TransportKind.NONE,
                connectionStage = ConnectionStage.DISCONNECTED,
                bleConnected = false,
                lanConnected = false,
                isScanningWifi = false,
                isDiscovering = false,
                pinRequired = false,
                localAccessMode = null,
                pitWire = com.pitwatch.app.protocol.TemperatureUnits.TEMP_UNPLUGGED,
                meat1Wire = com.pitwatch.app.protocol.TemperatureUnits.TEMP_UNPLUGGED,
                meat2Wire = com.pitwatch.app.protocol.TemperatureUnits.TEMP_UNPLUGGED,
                meat3Wire = com.pitwatch.app.protocol.TemperatureUnits.TEMP_UNPLUGGED,
                blowerRaw = 0,
                lastPacketSec = 0,
                lastPacketReceivedMs = 0L,
                lastPacketElapsedMs = 0L,
                activeSteps = emptyMap(),
                rssi = null,
                statusNote = "Not connected"
            )
        }
    }

    fun sendSetTemp(valueWire: Int) = sendRaw(ProtocolCommands.setTemp(valueWire))

    fun sendOpenPit(enabled: Boolean) = sendRaw(ProtocolCommands.setOpenPit(enabled))

    fun sendPitAlarm(enabled: Boolean, rangeWire: Int) =
        sendRaw(ProtocolCommands.setPitAlarm(enabled, rangeWire))

    fun sendAlarmAck() = sendRaw(ProtocolCommands.alarmAck())

    fun sendMeatAlarm(
        sensor: Int,
        action: MeatAlarmAction,
        doneTempWire: Int,
        warmTempWire: Int
    ) = sendRaw(ProtocolCommands.setMeatAlarm(sensor, action, doneTempWire, warmTempWire))

    fun sendLocalAccess(mode: LocalAccessMode) {
        userRequestedNoLocalAccess = (mode == LocalAccessMode.NONE)
        sendRaw(ProtocolCommands.setLocalAccess(mode))
    }

    fun sendTempScale(scale: TempScale) = sendRaw(ProtocolCommands.setTempScale(scale))

    fun sendWifiScan() {
        wifiScanTimeoutJob?.cancel()
        _snapshot.update { it.copy(wifiScanResults = emptyList(), isScanningWifi = true) }
        sendRaw(ProtocolCommands.wifiScan())
        wifiScanTimeoutJob = scope.launch {
            delay(10_000L)
            _snapshot.update { it.copy(isScanningWifi = false) }
        }
    }

    fun sendWifiProvisioning(ssid: String, password: String) =
        sendRaw(ProtocolCommands.setWifiStation(ssid, password))

    fun sendCookProgram(
        smokeTempWire: Int,
        smokeDurationSec: Int,
        cookTempWire: Int,
        endByTemp: Boolean,
        cookDurationSec: Int,
        cookTargetTempWire: Int,
        holdTempWire: Int
    ) {
        scope.launch {
            sendRawSuspending(ProtocolCommands.setSmokeStep(smokeTempWire, smokeDurationSec))
            delay(120L)
            sendRawSuspending(ProtocolCommands.setCookStep(cookTempWire, endByTemp, cookDurationSec, cookTargetTempWire))
            delay(120L)
            sendRawSuspending(ProtocolCommands.setHoldStep(holdTempWire))
        }
    }

    fun sendRaw(json: String) {
        scope.launch {
            sendRawSuspending(json)
        }
    }

    private suspend fun sendRawSuspending(json: String): Boolean {
        if (simulator.isRunning) {
            return simulator.handleCommand(json)
        }
        val pref = _preference.value
        val sent = when (pref) {
            TransportPreference.LAN_ONLY -> lanTransport.sendCommand(json)
            TransportPreference.BLE_ONLY -> bleTransport.sendCommand(json)
            TransportPreference.AUTO -> {
                val sentLan = if (lanTransport.isReady) lanTransport.sendCommand(json) else false
                if (sentLan) true else if (bleTransport.isReady) bleTransport.sendCommand(json) else false
            }
            TransportPreference.SIMULATOR -> simulator.handleCommand(json)
        }
        if (!sent) {
            _snapshot.update { it.copy(statusNote = "Couldn't send change — EGG Genius isn't connected") }
        }
        return sent
    }

    fun setDisplayScale(scale: TempScale) {
        _snapshot.update { it.copy(scale = scale) }
        if (lanTransport.isReady || bleTransport.isReady || simulator.isRunning) {
            sendTempScale(scale)
        }
    }

    private fun scheduleReconnect(immediate: Boolean = false) {
        if (isIntentionalDisconnect || simulator.isRunning || _snapshot.value.pinRequired) return
        if (reconnectJob?.isActive == true) return
        val delayMs = if (immediate) 250L else reconnectPolicy.nextDelayMs()
        reconnectJob = scope.launch {
            delay(delayMs)
            if (!isActive || isIntentionalDisconnect || simulator.isRunning || _snapshot.value.pinRequired) return@launch
            if (lanTransport.isActiveOrConnecting || !bleTransport.isDisconnected) return@launch
            val pref = _preference.value
            val host = savedLanHost
            val ble = savedBleAddress
            val now = SystemClock.elapsedRealtime()
            when (pref) {
                TransportPreference.LAN_ONLY ->
                    if (!host.isNullOrBlank()) {
                        reconnectPolicy.markLanAttempt(now)
                        lanTransport.connect(host, savedLanPort, savedPin, savedDeviceId, false)
                    }
                TransportPreference.BLE_ONLY ->
                    if (!ble.isNullOrBlank() && bleTransport.isDisconnected) {
                        reconnectPolicy.markBleAttempt(now)
                        bleTransport.connect(ble, savedPin)
                    }
                TransportPreference.AUTO -> {
                    val tryBle = reconnectPolicy.nextAutoPrefersBleAndFlip(
                        hasBle = !ble.isNullOrBlank() && bleTransport.isDisconnected,
                        hasLan = !host.isNullOrBlank()
                    )
                    if (tryBle) {
                        reconnectPolicy.markBleAttempt(now)
                        bleTransport.connect(ble!!, savedPin)
                    } else if (!host.isNullOrBlank()) {
                        reconnectPolicy.markLanAttempt(now)
                        lanTransport.connect(host, savedLanPort, savedPin, savedDeviceId, false)
                    }
                }
                TransportPreference.SIMULATOR -> Unit
            }
        }
    }

    private fun scheduleLanPromotionIfEligible(initialDelayMs: Long = 3_500L) {
        if (_preference.value != TransportPreference.AUTO) return
        val host = savedLanHost
        if (host.isNullOrBlank() || savedDeviceId <= 0 || lanTransport.isReady) return
        if (lanPromotionJob?.isActive == true) return
        lanPromotionJob = scope.launch {
            delay(initialDelayMs)
            while (isActive && !isIntentionalDisconnect && _preference.value == TransportPreference.AUTO && bleTransport.isReady && !lanTransport.isReady) {
                val targetHost = savedLanHost
                val now = SystemClock.elapsedRealtime()
                if (!targetHost.isNullOrBlank() && savedDeviceId > 0 && reconnectPolicy.canAttemptImmediateLanFailover(now)) {
                    reconnectPolicy.markLanAttempt(now)
                    lanTransport.connect(targetHost, savedLanPort, savedPin, savedDeviceId, isSoftAp = false)
                }
                delay(60_000L)
            }
        }
    }

    private fun handleLanControllerEvent(event: ControllerEvent) {
        if (!lanReceivedFirstEvent) {
            lanReceivedFirstEvent = true
            // Once LAN actually streams telemetry/events, gracefully hand off from BLE in AUTO mode
            if (_preference.value == TransportPreference.AUTO && bleTransport.isReady) {
                bleTransport.disconnect("Switched to home Wi-Fi")
            }
        }
        handleControllerEvent(event)
    }

    private fun handleControllerEvent(event: ControllerEvent) {
        // Deduplicate stale/duplicate TempsFrame BEFORE emitting to downstream telemetry & alarms
        if (event is ControllerEvent.TempsFrame) {
            val isStaleInSameCook = event.cookId == lastCookId &&
                event.sec <= lastFrameSec &&
                (lastFrameSec - event.sec) < 60
            if (isStaleInSameCook) return
            lastCookId = event.cookId
            lastFrameSec = event.sec
        }

        scope.launch { _events.emit(event) }

        when (event) {
            is ControllerEvent.TempsFrame -> {
                _snapshot.update { cur ->
                    cur.copy(
                        activeCookId = event.cookId,
                        setTempWire = event.setTempWire,
                        pitWire = event.pitWire,
                        meat1Wire = event.meat1Wire,
                        meat2Wire = event.meat2Wire,
                        meat3Wire = event.meat3Wire,
                        blowerRaw = event.blowerRaw,
                        lastPacketSec = event.sec,
                        lastPacketReceivedMs = System.currentTimeMillis(),
                        lastPacketElapsedMs = SystemClock.elapsedRealtime()
                    )
                }
            }

            is ControllerEvent.SetTempUpdated ->
                _snapshot.update { it.copy(setTempWire = event.valueWire) }

            is ControllerEvent.SetTempLimits ->
                _snapshot.update { it.copy(minSetTempWire = event.minWire, maxSetTempWire = event.maxWire) }

            is ControllerEvent.OpenPitConfig ->
                _snapshot.update {
                    it.copy(
                        openPitEnabled = event.enabled,
                        lidOpen = event.open ?: it.lidOpen
                    )
                }

            is ControllerEvent.LidStateChanged ->
                _snapshot.update { it.copy(lidOpen = event.open) }

            is ControllerEvent.AuthStatus -> {
                if (event.pin > 1) {
                    savedPin = event.pin
                    _snapshot.update { it.copy(pin = event.pin, pinRequired = false) }
                }
            }

            is ControllerEvent.DeviceIdentity -> {
                event.deviceId?.let { id ->
                    if (id > 0) {
                        savedDeviceId = id
                        lanTransport.updateDeviceId(id)
                    }
                }
                event.pin?.let { p -> if (p > 1) savedPin = p }
                _snapshot.update {
                    it.copy(
                        controllerId = event.deviceId ?: it.controllerId,
                        hwId = event.hwId ?: it.hwId,
                        uid = event.uid ?: it.uid,
                        controllerName = event.deviceName ?: it.controllerName,
                        pin = event.pin?.takeIf { p -> p > 1 } ?: it.pin
                    )
                }
            }

            is ControllerEvent.FirmwareVersions ->
                _snapshot.update {
                    it.copy(
                        firmwareApp = event.app ?: it.firmwareApp,
                        firmwareWifi = event.wifi ?: it.firmwareWifi
                    )
                }

            is ControllerEvent.LocalAccessChanged -> {
                _snapshot.update { it.copy(localAccessMode = event.mode) }
                triggerAutoLocalAccessIfNeeded(currentMode = event.mode)
            }

            ControllerEvent.Synced -> {
                triggerAutoLocalAccessIfNeeded(currentMode = _snapshot.value.localAccessMode)
            }

            is ControllerEvent.NetworkIpStatus -> {
                val ip = event.ip?.trim()?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
                if (ip != null) {
                    savedLanHost = ip
                    _snapshot.update { it.copy(controllerIp = ip) }
                    if (bleTransport.isReady && !lanTransport.isReady) {
                        scheduleLanPromotionIfEligible(initialDelayMs = 2_500L)
                    }
                }
            }

            is ControllerEvent.StepStatus -> {
                _snapshot.update { cur ->
                    cur.copy(activeSteps = cur.activeSteps + (event.index to event))
                }
            }

            is ControllerEvent.TempScaleChanged ->
                _snapshot.update { it.copy(scale = event.scale) }

            is ControllerEvent.WifiScanEntry -> {
                val done = event.count > 0 && event.index + 1 >= event.count
                if (done) {
                    wifiScanTimeoutJob?.cancel()
                    wifiScanTimeoutJob = null
                }
                _snapshot.update { cur ->
                    val list = cur.wifiScanResults
                        .filterNot { it.ssid == event.ssid } +
                        WifiNetworkCandidate(event.ssid, event.rssi)
                    cur.copy(
                        wifiScanResults = list.sortedByDescending { c -> c.rssi },
                        isScanningWifi = if (done) false else cur.isScanningWifi
                    )
                }
            }

            is ControllerEvent.WifiConnectionStatus ->
                _snapshot.update {
                    it.copy(
                        wifiConnected = event.connected,
                        wifiRssi = event.rssi ?: it.wifiRssi,
                        wifiErrorCode = if (event.connected) null else event.code
                    )
                }

            else -> Unit
        }
    }

    private fun triggerAutoLocalAccessIfNeeded(currentMode: LocalAccessMode?) {
        if (autoEnabledLocalAccessInSession || userRequestedNoLocalAccess) return
        if (currentMode == LocalAccessMode.AUTHENTICATED || currentMode == LocalAccessMode.OPEN) return
        if (!bleTransport.isReady && _snapshot.value.bleConnected.not()) return
        autoEnabledLocalAccessInSession = true
        scope.launch {
            delay(400L)
            if (!bleTransport.isReady || userRequestedNoLocalAccess) return@launch
            val targetMode = if ((savedPin ?: 0) > 1) {
                LocalAccessMode.AUTHENTICATED
            } else {
                LocalAccessMode.OPEN
            }
            sendRawSuspending(ProtocolCommands.setLocalAccess(targetMode))
            _snapshot.update { cur ->
                if (cur.localAccessMode == null) cur.copy(localAccessMode = targetMode) else cur
            }
            scheduleLanPromotionIfEligible(initialDelayMs = 3_000L)
        }
    }

    private fun resolveActiveKind(
        bleUp: Boolean,
        lanUp: Boolean,
        simUp: Boolean,
        lanKind: TransportKind = TransportKind.LAN
    ): TransportKind = when {
        simUp -> TransportKind.SIMULATOR
        lanUp -> lanKind
        bleUp -> TransportKind.BLE
        else -> TransportKind.NONE
    }
}
