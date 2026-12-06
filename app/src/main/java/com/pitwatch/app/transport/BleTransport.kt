package com.pitwatch.app.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.pitwatch.app.BuildConfig
import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.ProtocolCodec
import com.pitwatch.app.protocol.ProtocolCommands
import com.pitwatch.app.protocol.ProtocolConstants
import com.pitwatch.app.protocol.TransportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Clean-room BLE Direct Connect client implementing service 838F0001-... discovery,
 * Nordic UART (6E400002 / 6E400003) framing, MTU chunking (mtu - 3, 10ms delay,
 * WRITE_TYPE_NO_RESPONSE), and auth-first -> versions -> id -> time -> sync handshake.
 */
@SuppressLint("MissingPermission")
class BleTransport(
    private val context: Context,
    private val onEvent: (ControllerEvent) -> Unit,
    private val onStatusChange: (stage: ConnectionStage, note: String, rssi: Int?, pinRequired: Boolean) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = _discoveredDevices.asStateFlow()

    private val writeMutex = Mutex()
    private val rxLock = Any()
    private val cccdLock = Any()
    private val rxByteBuffer = ByteArrayOutputStream()
    private val servicesDiscoveryStarted = AtomicBoolean(false)

    private var scanner: BluetoothLeScanner? = null
    private var scanJob: Job? = null
    private var mtuTimeoutJob: Job? = null
    private var handshakeJob: Job? = null
    private var pinAuthRetryJob: Job? = null
    private var keepAliveJob: Job? = null

    @Volatile
    private var gatt: BluetoothGatt? = null
    private var cccdWriteQueue: ArrayDeque<BluetoothGattCharacteristic> = ArrayDeque()

    @Volatile
    private var rxWriteChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var currentMtu: Int = ProtocolConstants.BLE_DEFAULT_MTU

    @Volatile
    private var pendingPin: Int? = null

    @Volatile
    private var authenticated: Boolean = false

    @Volatile
    private var triedPinAuth: Boolean = false

    @Volatile
    private var pinRequiredNote: String? = null

    @Volatile
    private var stage: ConnectionStage = ConnectionStage.DISCONNECTED

    @Volatile
    private var synced: Boolean = false

    @Volatile
    private var lastRxElapsedMs: Long = 0L

    private companion object {
        const val TAG = "PitWatchBLE"
        const val MAX_RX_BUFFER_BYTES = 32 * 1024
        const val MTU_DISCOVERY_FALLBACK_MS = 2_500L
        const val HANDSHAKE_RETRY_MS = 2_500L
        const val PIN_AUTH_RETRY_MS = 3_500L
        const val HANDSHAKE_TIMEOUT_MS = 25_000L
        const val BLE_STALL_TIMEOUT_MS = 35_000L
    }

    val isReady: Boolean
        get() = stage == ConnectionStage.CONNECTED && gatt != null && rxWriteChar != null

    val isDisconnected: Boolean
        get() = stage == ConnectionStage.DISCONNECTED && gatt == null

    fun hasBlePermissions(): Boolean {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                android.Manifest.permission.BLUETOOTH_SCAN,
                android.Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            listOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return needed.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun startScan(durationMs: Long = 12_000L) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            onStatusChange(ConnectionStage.DISCONNECTED, "Bluetooth is off", null, false)
            return
        }
        if (!hasBlePermissions()) {
            onStatusChange(ConnectionStage.DISCONNECTED, "Bluetooth permission required", null, false)
            return
        }

        stopScan()
        val leScanner = adapter.bluetoothLeScanner ?: return
        scanner = leScanner
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(ProtocolConstants.UUID_SERVICE_FB_SERIAL))
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        runCatching {
            leScanner.startScan(listOf(filter), settings, scanCallback)
            if (stage == ConnectionStage.DISCONNECTED) {
                stage = ConnectionStage.SCANNING
                onStatusChange(ConnectionStage.SCANNING, "Searching for nearby Bluetooth controllers...", null, false)
            }
            scanJob = scope.launch {
                delay(durationMs)
                stopScan()
                if (stage == ConnectionStage.SCANNING) {
                    stage = ConnectionStage.DISCONNECTED
                    onStatusChange(ConnectionStage.DISCONNECTED, "Bluetooth scan finished", null, false)
                }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (hasBlePermissions()) {
            runCatching { scanner?.stopScan(scanCallback) }
        }
    }

    fun connect(address: String, pin: Int?) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled || !hasBlePermissions()) {
            onStatusChange(ConnectionStage.DISCONNECTED, "Bluetooth unavailable or permission missing", null, false)
            return
        }
        stopScan()
        disconnectInternal(notify = false, reasonNote = null, immediateClose = true)
        pendingPin = pin
        authenticated = false
        triedPinAuth = false
        pinRequiredNote = null
        synced = false
        lastRxElapsedMs = 0L
        currentMtu = ProtocolConstants.BLE_DEFAULT_MTU
        servicesDiscoveryStarted.set(false)

        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            onStatusChange(ConnectionStage.DISCONNECTED, "Invalid Bluetooth address", null, false)
            return
        }

        stage = ConnectionStage.CONNECTING
        if (BuildConfig.DEBUG) Log.d(TAG, "Connecting GATT to $address (hasPin=${pin != null && pin > 1})")
        onStatusChange(ConnectionStage.CONNECTING, "Connecting via Bluetooth...", null, false)
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect(reasonNote: String? = null) {
        disconnectInternal(notify = true, reasonNote = reasonNote)
    }

    private fun disconnectInternal(
        notify: Boolean,
        reasonNote: String?,
        immediateClose: Boolean = false
    ) {
        mtuTimeoutJob?.cancel()
        mtuTimeoutJob = null
        handshakeJob?.cancel()
        handshakeJob = null
        pinAuthRetryJob?.cancel()
        pinAuthRetryJob = null
        keepAliveJob?.cancel()
        keepAliveJob = null
        authenticated = false
        triedPinAuth = false
        synced = false
        lastRxElapsedMs = 0L
        servicesDiscoveryStarted.set(false)
        stage = ConnectionStage.DISCONNECTED
        synchronized(rxLock) { rxByteBuffer.reset() }
        synchronized(cccdLock) { cccdWriteQueue.clear() }
        rxWriteChar = null
        val activeGatt = gatt
        gatt = null
        if (activeGatt != null && hasBlePermissions()) {
            if (BuildConfig.DEBUG) Log.d(TAG, "Closing GATT connection (immediate=$immediateClose)")
            runCatching { activeGatt.disconnect() }
            if (immediateClose) {
                runCatching { activeGatt.close() }
            } else {
                scope.launch {
                    delay(150L)
                    runCatching { activeGatt.close() }
                }
            }
        }
        if (notify) {
            val effectiveNote = reasonNote ?: pinRequiredNote ?: "Not connected"
            onStatusChange(ConnectionStage.DISCONNECTED, effectiveNote, null, pinRequiredNote != null)
        }
    }

    suspend fun sendCommand(json: String): Boolean {
        val activeGatt = gatt ?: return false
        val characteristic = rxWriteChar ?: return false
        if (!hasBlePermissions()) return false
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "TX -> ${ProtocolCodec.redactSensitiveJson(json)}")
        }
        val payload = (json + "\n").toByteArray(StandardCharsets.UTF_8)
        val maxChunk = (currentMtu - 3).coerceAtLeast(20)

        return writeMutex.withLock {
            var offset = 0
            while (offset < payload.size) {
                val len = minOf(maxChunk, payload.size - offset)
                val chunk = payload.copyOfRange(offset, offset + len)
                val ok = writeChunkNoResponse(activeGatt, characteristic, chunk)
                if (!ok) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "BLE write failed for command")
                    return@withLock false
                }
                offset += len
                if (offset < payload.size) {
                    delay(ProtocolConstants.BLE_CHUNK_DELAY_MS)
                }
            }
            true
        }
    }

    private suspend fun writeChunkNoResponse(
        activeGatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        chunk: ByteArray
    ): Boolean {
        if (!hasBlePermissions()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            repeat(3) { attempt ->
                val status = activeGatt.writeCharacteristic(
                    characteristic,
                    chunk,
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                )
                if (status == BluetoothStatusCodes.SUCCESS) return true
                if (BuildConfig.DEBUG) Log.w(TAG, "writeCharacteristic failed status=$status attempt=$attempt")
                if (status != BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY || attempt == 2) {
                    return false
                }
                delay(15L)
            }
            return false
        } else {
            @Suppress("DEPRECATION")
            repeat(3) { attempt ->
                characteristic.value = chunk
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                @Suppress("DEPRECATION")
                if (activeGatt.writeCharacteristic(characteristic)) return true
                if (attempt < 2) delay(15L)
            }
            return false
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device ?: return
            val name = result.scanRecord?.deviceName ?: runCatching { dev.name }.getOrNull() ?: dev.address
            val numericId = name.trim().toIntOrNull()
            val entry = DiscoveredDevice(
                id = "ble:${dev.address}",
                displayName = if (numericId != null) "Controller #$numericId" else name,
                transport = TransportKind.BLE,
                bleAddress = dev.address,
                deviceId = numericId,
                rssi = result.rssi
            )
            val current = _discoveredDevices.value.toMutableList()
            val existingIdx = current.indexOfFirst { it.bleAddress == dev.address }
            if (existingIdx >= 0) {
                current[existingIdx] = entry
            } else {
                current.add(entry)
            }
            _discoveredDevices.value = current
        }

        override fun onScanFailed(errorCode: Int) {
            stage = ConnectionStage.DISCONNECTED
            onStatusChange(ConnectionStage.DISCONNECTED, "Bluetooth scan error ($errorCode)", null, false)
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) {
                runCatching { g.close() }
                return
            }
            if (BuildConfig.DEBUG) Log.d(TAG, "onConnectionStateChange status=$status newState=$newState")
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                onStatusChange(ConnectionStage.CONNECTING, "Bluetooth connected, negotiating...", null, false)
                val mtuRequested = runCatching {
                    g.requestMtu(ProtocolConstants.BLE_REQUEST_MTU)
                }.getOrDefault(false)
                if (!mtuRequested) {
                    if (servicesDiscoveryStarted.compareAndSet(false, true)) {
                        runCatching { g.discoverServices() }
                    }
                } else {
                    mtuTimeoutJob?.cancel()
                    mtuTimeoutJob = scope.launch {
                        delay(MTU_DISCOVERY_FALLBACK_MS)
                        if (g === gatt && servicesDiscoveryStarted.compareAndSet(false, true)) {
                            if (BuildConfig.DEBUG) Log.d(TAG, "MTU timeout; starting service discovery")
                            runCatching { g.discoverServices() }
                        }
                    }
                }
            } else {
                val note = when {
                    pinRequiredNote != null -> pinRequiredNote
                    status == 133 -> "Bluetooth connection error (status 133) — tap Connect to retry"
                    else -> null
                }
                disconnectInternal(
                    notify = true,
                    reasonNote = note,
                    immediateClose = newState == BluetoothProfile.STATE_DISCONNECTED
                )
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g !== gatt) return
            mtuTimeoutJob?.cancel()
            mtuTimeoutJob = null
            currentMtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu else ProtocolConstants.BLE_DEFAULT_MTU
            if (BuildConfig.DEBUG) Log.d(TAG, "onMtuChanged mtu=$currentMtu status=$status")
            if (servicesDiscoveryStarted.compareAndSet(false, true)) {
                onStatusChange(ConnectionStage.CONNECTING, "Discovering smoker services...", null, false)
                runCatching { g.discoverServices() }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (BuildConfig.DEBUG) Log.d(TAG, "onServicesDiscovered status=$status services=${g.services.size}")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                disconnectInternal(notify = true, reasonNote = "Service discovery failed ($status)")
                return
            }

            val allChars = g.services.flatMap { it.characteristics }
            val writeOrder = listOf(
                ProtocolConstants.UUID_CHAR_GURU_RX,
                ProtocolConstants.UUID_CHAR_FB_RX,
                ProtocolConstants.UUID_CHAR_FB_RX_SHORT
            )
            rxWriteChar = writeOrder.firstNotNullOfOrNull { uuid ->
                allChars.firstOrNull { it.uuid.equalsIgnoreCase(uuid) }
            }

            val notifyOrder = setOf(
                ProtocolConstants.UUID_CHAR_GURU_TX,
                ProtocolConstants.UUID_CHAR_FB_TX,
                ProtocolConstants.UUID_CHAR_FB_TX_SHORT
            )
            val txChars = allChars.filter { char ->
                notifyOrder.any { char.uuid.equalsIgnoreCase(it) }
            }

            if (BuildConfig.DEBUG) Log.d(TAG, "Matched rxWrite=${rxWriteChar?.uuid} txNotify=${txChars.map { it.uuid }}")
            if (rxWriteChar == null || txChars.isEmpty()) {
                disconnectInternal(notify = true, reasonNote = "Unsupported GATT profile")
                return
            }

            synchronized(cccdLock) {
                cccdWriteQueue = ArrayDeque(txChars)
            }
            enableNextNotification(g)
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (g !== gatt) return
            if (BuildConfig.DEBUG) Log.d(TAG, "onDescriptorWrite char=${descriptor.characteristic.uuid} status=$status")
            if (status != BluetoothGatt.GATT_SUCCESS) {
                disconnectInternal(notify = true, reasonNote = "Notification setup failed ($status)")
                return
            }
            enableNextNotification(g)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (g !== gatt) return
            handleIncomingBytes(value)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (g !== gatt) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: return
                handleIncomingBytes(bytes)
            }
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (g !== gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                val note = if (synced) "Bluetooth Live" else stage.label
                onStatusChange(stage, note, rssi, false)
            }
        }
    }

    private fun enableNextNotification(g: BluetoothGatt) {
        val next = synchronized(cccdLock) { cccdWriteQueue.removeFirstOrNull() }
        if (next == null) {
            stage = ConnectionStage.AUTHENTICATING
            onStatusChange(ConnectionStage.AUTHENTICATING, "Authenticating controller...", null, false)
            startHandshake()
            return
        }
        g.setCharacteristicNotification(next, true)
        val descriptor = next.getDescriptor(ProtocolConstants.UUID_DESCRIPTOR_CCCD)
        if (descriptor == null) {
            enableNextNotification(g)
            return
        }
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(descriptor)
            }
        }
        if (!started) {
            disconnectInternal(notify = true, reasonNote = "Failed to subscribe to controller notifications")
        }
    }

    private fun startHandshake() {
        handshakeJob?.cancel()
        pinAuthRetryJob?.cancel()
        pinAuthRetryJob = null
        handshakeJob = scope.launch {
            // Firmware requires {"name":"auth"} FIRST before versions/id/sync.
            sendCommand(ProtocolCommands.authCheck())
            delay(HANDSHAKE_RETRY_MS)
            if (!authenticated && !triedPinAuth && pinRequiredNote == null && gatt != null && isActive) {
                sendCommand(ProtocolCommands.authCheck())
            }
            delay(HANDSHAKE_TIMEOUT_MS - HANDSHAKE_RETRY_MS)
            if (!synced && pinRequiredNote == null && gatt != null && isActive) {
                disconnectInternal(
                    notify = true,
                    reasonNote = "Smoker handshake timed out — verify controller is powered on"
                )
            }
        }
    }

    private fun startKeepAlive() {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive && gatt != null) {
                delay(ProtocolConstants.BLE_KEEPALIVE_INTERVAL_MS)
                val activeGatt = gatt ?: break
                val lastRx = lastRxElapsedMs
                if (synced && lastRx > 0L && (SystemClock.elapsedRealtime() - lastRx) > BLE_STALL_TIMEOUT_MS) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "BLE RX/pong stalled (>35s); forcing reconnect")
                    disconnectInternal(
                        notify = true,
                        reasonNote = "Bluetooth link stalled — reconnecting...",
                        immediateClose = false
                    )
                    break
                }
                if (hasBlePermissions()) {
                    runCatching { activeGatt.readRemoteRssi() }
                }
                sendCommand(ProtocolCommands.ping())
            }
        }
    }

    private fun handleIncomingBytes(raw: ByteArray) {
        if (raw.isEmpty()) return
        lastRxElapsedMs = SystemClock.elapsedRealtime()
        val cleaned = if (raw[0] == 0.toByte()) {
            if (raw.size == 1) return else raw.copyOfRange(1, raw.size)
        } else {
            raw
        }

        val lines = mutableListOf<String>()
        synchronized(rxLock) {
            if (rxByteBuffer.size() + cleaned.size > MAX_RX_BUFFER_BYTES) {
                rxByteBuffer.reset()
            }
            rxByteBuffer.write(cleaned)
            val all = rxByteBuffer.toByteArray()
            var start = 0
            for (i in all.indices) {
                if (all[i] == '\n'.code.toByte()) {
                    val line = String(all, start, i - start, StandardCharsets.UTF_8).trim()
                    if (line.isNotEmpty()) lines.add(line)
                    start = i + 1
                }
            }
            if (start > 0) {
                rxByteBuffer.reset()
                if (start < all.size) {
                    rxByteBuffer.write(all, start, all.size - start)
                }
            }
        }

        for (line in lines) {
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "RX <- ${ProtocolCodec.redactSensitiveJson(line)}")
            }
            val event = ProtocolCodec.parse(line) ?: continue
            when (event) {
                is ControllerEvent.AuthStatus -> {
                    when {
                        event.pin > 1 -> {
                            pinAuthRetryJob?.cancel()
                            pinAuthRetryJob = null
                            pinRequiredNote = null
                            pendingPin = event.pin
                            if (!authenticated) {
                                authenticated = true
                                onStatusChange(ConnectionStage.AUTHENTICATING, "Authenticated, syncing smoker...", null, false)
                                scope.launch {
                                    sendCommand(ProtocolCommands.versions())
                                    delay(120)
                                    sendCommand(ProtocolCommands.id())
                                    delay(150)
                                    sendCommand(ProtocolCommands.sync())
                                    startKeepAlive()
                                }
                            }
                        }
                        event.pin == 0 -> {
                            pinAuthRetryJob?.cancel()
                            pinAuthRetryJob = null
                            pinRequiredNote = null
                            val chosenPin = pendingPin?.takeIf { it > 1 } ?: (1000..9999).random()
                            pendingPin = chosenPin
                            triedPinAuth = true
                            if (BuildConfig.DEBUG) Log.d(TAG, "Controller unpaired (pin=0); pairing with new 4-digit PIN")
                            onStatusChange(ConnectionStage.AUTHENTICATING, "Pairing with smoker...", null, false)
                            scope.launch {
                                sendCommand(ProtocolCommands.authWithPin(chosenPin))
                            }
                        }
                        event.pin == 1 -> {
                            val pin = pendingPin
                            if (pin != null && pin > 1 && !triedPinAuth) {
                                triedPinAuth = true
                                if (BuildConfig.DEBUG) Log.d(TAG, "Controller requested PIN (pin=1); sending provided PIN")
                                onStatusChange(ConnectionStage.AUTHENTICATING, "Verifying 4-digit PIN...", null, false)
                                pinAuthRetryJob?.cancel()
                                pinAuthRetryJob = scope.launch {
                                    delay(50L)
                                    for (attempt in 0 until 4) {
                                        if (authenticated || pinRequiredNote != null || gatt == null || !isActive) break
                                        sendCommand(ProtocolCommands.authWithPin(pin))
                                        delay(PIN_AUTH_RETRY_MS)
                                    }
                                }
                            } else {
                                pinAuthRetryJob?.cancel()
                                pinAuthRetryJob = null
                                val msg = if (triedPinAuth) {
                                    "Controller PIN rejected — check 4-digit PIN or reset controller pairing"
                                } else {
                                    "Controller 4-digit PIN required — enter PIN or put controller in pairing mode"
                                }
                                pinRequiredNote = msg
                                if (BuildConfig.DEBUG) Log.w(TAG, "Auth requires 4-digit PIN (tried=$triedPinAuth)")
                                onStatusChange(ConnectionStage.AUTHENTICATING, msg, null, true)
                            }
                        }
                    }
                }
                is ControllerEvent.DeviceIdentity -> {
                    val devPin = event.pin
                    if ((pendingPin == null || pendingPin == 0) && devPin != null && devPin > 1) {
                        pendingPin = devPin
                    }
                }
                ControllerEvent.TimeRequest -> {
                    scope.launch { sendCommand(ProtocolCommands.time()) }
                }
                ControllerEvent.Synced, is ControllerEvent.TempsFrame -> {
                    if (!synced) {
                        synced = true
                        lastRxElapsedMs = SystemClock.elapsedRealtime()
                        stage = ConnectionStage.CONNECTED
                        onStatusChange(ConnectionStage.CONNECTED, "Bluetooth Live", null, false)
                    }
                }
                ControllerEvent.Ping -> {
                    scope.launch { sendCommand(ProtocolCommands.pong()) }
                }
                else -> Unit
            }
            onEvent(event)
        }
    }

    private fun UUID.equalsIgnoreCase(other: UUID): Boolean =
        toString().equals(other.toString(), ignoreCase = true)
}
