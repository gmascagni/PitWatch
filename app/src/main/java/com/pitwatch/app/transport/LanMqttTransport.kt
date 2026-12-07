package com.pitwatch.app.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.pitwatch.app.BuildConfig
import com.pitwatch.app.protocol.ControllerEvent
import com.pitwatch.app.protocol.ProtocolCodec
import com.pitwatch.app.protocol.ProtocolCommands
import com.pitwatch.app.protocol.ProtocolConstants
import com.pitwatch.app.protocol.TransportKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.net.SocketFactory

/**
 * Local Wi-Fi / LAN (mDNS _flameboss._tcp. + MQTT :1883) and controller SoftAP
 * (gateway 192.168.4.1:1883 without NET_CAPABILITY_VALIDATED) transport.
 */
class LanMqttTransport(
    private val context: Context,
    private val onEvent: (ControllerEvent) -> Unit,
    private val onStatusChange: (
        kind: TransportKind,
        stage: ConnectionStage,
        note: String,
        softApDetected: Boolean,
        pinRequired: Boolean
    ) -> Unit,
    private val onWifiAvailable: () -> Unit = {}
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, t ->
        Log.e(TAG, "LAN transport coroutine error", t)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val nsdExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val deviceTopicRegex = Regex("^flameboss/(\\d+)/")

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredDevice>>(emptyList())
    val discoveredDevices: StateFlow<List<DiscoveredDevice>> = _discoveredDevices.asStateFlow()

    private var discoveryActive = false
    private var multicastLock: WifiManager.MulticastLock? = null
    private var scanTimeoutJob: Job? = null
    private var connectJob: Job? = null

    @Volatile
    private var mqttClient: SimpleMqttClient? = null
    private val activeCallbacks = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()

    @Volatile
    private var softApNetwork: Network? = null

    @Volatile
    private var wifiNetwork: Network? = null

    @Volatile
    private var currentKind: TransportKind = TransportKind.LAN

    @Volatile
    private var stage: ConnectionStage = ConnectionStage.DISCONNECTED

    @Volatile
    private var activeDeviceId: Int = 0

    private companion object {
        const val TAG = "PitWatchLAN"
    }

    val isReady: Boolean
        get() = stage == ConnectionStage.CONNECTED && mqttClient?.isConnected == true

    val isActiveOrConnecting: Boolean
        get() = stage == ConnectionStage.CONNECTING || isReady

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val caps = connectivityManager?.getNetworkCapabilities(network)
            val lp = connectivityManager?.getLinkProperties(network)
            evaluateNetwork(network, caps, lp)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val lp = connectivityManager?.getLinkProperties(network)
            evaluateNetwork(network, networkCapabilities, lp)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            val caps = connectivityManager?.getNetworkCapabilities(network)
            evaluateNetwork(network, caps, linkProperties)
        }

        override fun onLost(network: Network) {
            if (wifiNetwork == network) {
                wifiNetwork = null
            }
            if (softApNetwork == network) {
                softApNetwork = null
                onStatusChange(currentKind, stage, "Left EGG Genius direct Wi-Fi", false, false)
            }
        }
    }

    fun startNetworkMonitor() {
        val cm = connectivityManager ?: return
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        runCatching { cm.registerNetworkCallback(req, wifiCallback) }
    }

    private fun evaluateNetwork(
        network: Network,
        caps: NetworkCapabilities?,
        lp: LinkProperties?
    ) {
        val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val hasSoftApGateway = lp?.routes?.any {
            it.isDefaultRoute && it.gateway?.hostAddress == ProtocolConstants.SOFTAP_GATEWAY_IP
        } == true

        if (!hasInternet && hasSoftApGateway) {
            softApNetwork = network
            if (wifiNetwork == network) wifiNetwork = null
            onStatusChange(currentKind, stage, "Connected to EGG Genius direct Wi-Fi", true, false)
        } else {
            val prevWifi = wifiNetwork
            wifiNetwork = network
            if (softApNetwork == network) {
                softApNetwork = null
                onStatusChange(currentKind, stage, "Home Wi-Fi active", false, false)
            }
            if (prevWifi != network && !isActiveOrConnecting) {
                onWifiAvailable()
            }
        }
    }

    fun startDiscovery(durationMs: Long = 12_000L) {
        val nsd = nsdManager ?: return
        stopDiscovery()
        runCatching {
            val lock = wifiManager?.createMulticastLock("PitWatchMdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
            nsd.discoverServices(
                ProtocolConstants.MDNS_SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                discoveryListener
            )
            discoveryActive = true
            scanTimeoutJob = scope.launch {
                delay(durationMs)
                stopDiscovery()
            }
        }
    }

    fun stopDiscovery() {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        if (discoveryActive) {
            discoveryActive = false
            runCatching { nsdManager?.stopServiceDiscovery(discoveryListener) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activeCallbacks.values.forEach { cb ->
                runCatching { nsdManager?.unregisterServiceInfoCallback(cb) }
            }
            activeCallbacks.clear()
        }
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
        multicastLock = null
    }

    fun connect(
        host: String,
        port: Int = ProtocolConstants.MQTT_PORT,
        pin: Int?,
        deviceId: Int = 0,
        isSoftAp: Boolean = false
    ) {
        connectJob?.cancel()
        disconnectInternal(notify = false)
        activeDeviceId = deviceId
        currentKind = if (isSoftAp) TransportKind.SOFTAP else TransportKind.LAN
        stage = ConnectionStage.CONNECTING
        onStatusChange(currentKind, stage, "Connecting to EGG Genius over Wi-Fi...", softApNetwork != null, false)

        connectJob = scope.launch {
            val password = pin?.takeIf { it > 0 }?.toString()
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "Connecting MQTT $host:$port isSoftAp=$isSoftAp deviceId=$activeDeviceId hasPin=${password != null}")
            }

            fun createClient(factory: SocketFactory): SimpleMqttClient {
                lateinit var created: SimpleMqttClient
                created = SimpleMqttClient(
                    host = host,
                    port = port,
                    clientId = "pitwatch-${System.currentTimeMillis() and 0xFFFF}",
                    username = ProtocolConstants.MQTT_USERNAME,
                    password = password,
                    keepAliveSec = ProtocolConstants.MQTT_KEEPALIVE_SEC,
                    socketFactory = factory,
                    onMessage = { topic, payload -> handleIncomingPayload(topic, payload) },
                    onDisconnected = { err ->
                        if (mqttClient !== created) return@SimpleMqttClient
                        mqttClient = null
                        if (BuildConfig.DEBUG) {
                            Log.d(TAG, "MQTT disconnected: ${err?.message ?: "closed"}")
                        }
                        stage = ConnectionStage.DISCONNECTED
                        onStatusChange(
                            currentKind,
                            ConnectionStage.DISCONNECTED,
                            err?.let { friendlyWifiError(it) } ?: "Wi-Fi connection lost",
                            softApNetwork != null,
                            false
                        )
                    }
                )
                return created
            }

            val primaryFactory: SocketFactory = if (isSoftAp) {
                softApNetwork?.socketFactory ?: SocketFactory.getDefault()
            } else {
                SocketFactory.getDefault()
            }
            var client = createClient(primaryFactory)

            try {
                try {
                    client.connect()
                } catch (ioe: IOException) {
                    val altNet = if (!isSoftAp) wifiNetwork else null
                    if (altNet != null) {
                        withContext(NonCancellable) { runCatching { client.disconnect() } }
                        client = createClient(altNet.socketFactory)
                        client.connect()
                    } else {
                        throw ioe
                    }
                }
                mqttClient = client
                if (!client.isConnected) throw IOException("Connection closed before subscription")
                client.subscribe(ProtocolConstants.MQTT_SUBSCRIBE_ALL, qos = 0)
                if (!client.isConnected || mqttClient !== client) {
                    throw IOException("Connection closed during setup")
                }
                stage = ConnectionStage.CONNECTED
                if (BuildConfig.DEBUG) Log.d(TAG, "MQTT connected to $host:$port")
                onStatusChange(
                    currentKind,
                    ConnectionStage.CONNECTED,
                    if (isSoftAp) "Connected directly to EGG Genius" else "Connected on home Wi-Fi",
                    softApNetwork != null,
                    false
                )
                if (activeDeviceId > 0) {
                    sendCommand(ProtocolCommands.versions())
                    sendCommand(ProtocolCommands.id())
                    sendCommand(ProtocolCommands.sync())
                }
            } catch (ce: CancellationException) {
                if (mqttClient === client) mqttClient = null
                withContext(NonCancellable) {
                    runCatching { client.disconnect() }
                }
                throw ce
            } catch (t: Throwable) {
                if (mqttClient === client) mqttClient = null
                if (BuildConfig.DEBUG) Log.w(TAG, "MQTT connect failed ($host:$port): ${t.message}")
                withContext(NonCancellable) {
                    runCatching { client.disconnect() }
                }
                stage = ConnectionStage.DISCONNECTED
                val needsPin = t is MqttAuthRejectedException
                onStatusChange(
                    currentKind,
                    ConnectionStage.DISCONNECTED,
                    if (needsPin) {
                        "EGG Genius PIN required or didn't match — enter your 4-digit PIN"
                    } else {
                        friendlyWifiError(t)
                    },
                    softApNetwork != null,
                    needsPin
                )
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        disconnectInternal(notify = true)
    }

    private fun disconnectInternal(notify: Boolean) {
        val old = mqttClient
        mqttClient = null
        stage = ConnectionStage.DISCONNECTED
        if (old != null) {
            scope.launch(NonCancellable) { runCatching { old.disconnect() } }
        }
        if (notify) {
            onStatusChange(currentKind, ConnectionStage.DISCONNECTED, "Disconnected", softApNetwork != null, false)
        }
    }

    fun updateDeviceId(deviceId: Int) {
        if (deviceId > 0) activeDeviceId = deviceId
    }

    suspend fun sendCommand(json: String): Boolean {
        val client = mqttClient ?: return false
        if (!client.isConnected || activeDeviceId <= 0) return false
        val topic = ProtocolConstants.mqttCommandTopic(activeDeviceId)
        return runCatching {
            client.publish(topic, json)
            true
        }.getOrDefault(false)
    }

    private fun handleIncomingPayload(topic: String, payload: String) {
        // Ignore our own published commands echoed back on "#"
        if (topic.endsWith("/recv")) return

        if (activeDeviceId <= 0) {
            val extracted = deviceTopicRegex.find(topic)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (extracted != null && extracted > 0) {
                activeDeviceId = extracted
                scope.launch {
                    sendCommand(ProtocolCommands.versions())
                    sendCommand(ProtocolCommands.id())
                    sendCommand(ProtocolCommands.sync())
                }
            }
        }

        val event = ProtocolCodec.parse(payload) ?: return
        when (event) {
            is ControllerEvent.DeviceIdentity -> {
                if (event.deviceId != null && event.deviceId > 0) {
                    activeDeviceId = event.deviceId
                }
            }
            ControllerEvent.TimeRequest -> scope.launch { sendCommand(ProtocolCommands.time()) }
            ControllerEvent.Ping -> scope.launch { sendCommand(ProtocolCommands.pong()) }
            else -> Unit
        }
        onEvent(event)
    }

    private val discoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String) = Unit

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            resolveServiceInfo(serviceInfo)
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            val name = serviceInfo.serviceName ?: return
            _discoveredDevices.update { list -> list.filterNot { it.id == "lan:$name" } }
        }

        override fun onDiscoveryStopped(serviceType: String) = Unit

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            discoveryActive = false
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            discoveryActive = false
        }
    }

    private fun resolveServiceInfo(serviceInfo: NsdServiceInfo) {
        val nsd = nsdManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val serviceName = serviceInfo.serviceName ?: return
            activeCallbacks.remove(serviceName)?.let { old ->
                runCatching { nsd.unregisterServiceInfoCallback(old) }
            }
            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                override fun onServiceUpdated(updated: NsdServiceInfo) {
                    val addresses = updated.hostAddresses
                    val ipv4 = addresses.firstOrNull { it is Inet4Address } ?: addresses.firstOrNull()
                    val host = ipv4?.hostAddress ?: return
                    recordResolvedService(updated.serviceName, host, updated.port)
                }

                override fun onServiceLost() = Unit
                override fun onServiceInfoCallbackUnregistered() = Unit
            }
            activeCallbacks[serviceName] = cb
            runCatching {
                nsd.registerServiceInfoCallback(serviceInfo, nsdExecutor, cb)
            }
        } else {
            @Suppress("DEPRECATION")
            nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) = Unit
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    val host = resolved.host?.hostAddress ?: return
                    recordResolvedService(resolved.serviceName, host, resolved.port)
                }
            })
        }
    }

    private fun recordResolvedService(serviceName: String, host: String, port: Int) {
        if (BuildConfig.DEBUG) Log.d(TAG, "NSD resolved service=$serviceName host=$host port=$port")
        val numericId = serviceName.filter { it.isDigit() }.toIntOrNull()
        val entry = DiscoveredDevice(
            id = "lan:$serviceName",
            displayName = if (numericId != null) "EGG Genius #$numericId (Wi-Fi)" else serviceName,
            transport = TransportKind.LAN,
            lanHost = host,
            lanPort = if (port > 0) port else ProtocolConstants.MQTT_PORT,
            deviceId = numericId
        )
        _discoveredDevices.update { cur ->
            val list = cur.toMutableList()
            val idx = list.indexOfFirst { it.id == entry.id }
            if (idx >= 0) list[idx] = entry else list.add(entry)
            list
        }
    }

    private fun friendlyWifiError(t: Throwable): String = when (t) {
        is MqttAuthRejectedException -> "EGG Genius PIN required or didn't match — enter your 4-digit PIN"
        is SocketTimeoutException -> "Could not reach EGG Genius on Wi-Fi (timed out)"
        is ConnectException -> "EGG Genius didn't respond — check power and Wi-Fi"
        is UnknownHostException -> "Could not find EGG Genius on Wi-Fi"
        else -> "Wi-Fi connection couldn't start — check that your phone is on the same network"
    }
}
