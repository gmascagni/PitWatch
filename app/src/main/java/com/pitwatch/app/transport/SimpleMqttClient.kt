package com.pitwatch.app.transport

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import javax.net.SocketFactory

class MqttAuthRejectedException(val code: Int) : IOException("Controller rejected PIN (code $code)")

/**
 * Lightweight, clean-room MQTT 3.1.1 TCP client tailored for local controller brokers
 * (tcp://<host>:1883, cleanSession=true, keepAlive=15s, QoS 0/1).
 */
class SimpleMqttClient(
    private val host: String,
    private val port: Int = 1883,
    private val clientId: String,
    private val username: String? = null,
    private val password: String? = null,
    private val keepAliveSec: Int = 15,
    private val socketFactory: SocketFactory = SocketFactory.getDefault(),
    private val onMessage: (topic: String, payload: String) -> Unit,
    private val onDisconnected: (Throwable?) -> Unit
) {
    private val writeMutex = Mutex()
    private val packetIdLock = Any()
    private var nextPacketId = 1

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var output: OutputStream? = null

    private var readerJob: Job? = null
    private var keepAliveJob: Job? = null

    @Volatile
    private var scope: CoroutineScope? = null

    @Volatile
    var isConnected: Boolean = false
        private set

    suspend fun connect(connectTimeoutMs: Int = 5_000): Unit = withContext(Dispatchers.IO) {
        val sock = socketFactory.createSocket()
        sock.soTimeout = keepAliveSec * 2_500
        sock.tcpNoDelay = true
        sock.connect(InetSocketAddress(host, port), connectTimeoutMs)

        val inStream = DataInputStream(BufferedInputStream(sock.getInputStream()))
        val outStream = sock.getOutputStream()

        try {
            val connectPacket = buildConnectPacket()
            outStream.write(connectPacket)
            outStream.flush()

            val connack = readPacket(inStream)
            if (connack.packetType != TYPE_CONNACK || connack.body.size < 2) {
                throw IOException("Expected CONNACK, got type=${connack.packetType}")
            }
            val returnCode = connack.body[1].toInt() and 0xFF
            if (returnCode != 0) {
                if (returnCode == 4 || returnCode == 5) {
                    throw MqttAuthRejectedException(returnCode)
                }
                throw IOException("MQTT CONNACK rejected with code $returnCode")
            }

            socket = sock
            output = outStream
            isConnected = true

            val clientScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope = clientScope
            readerJob = clientScope.launch { readLoop(inStream) }
            keepAliveJob = clientScope.launch { keepAliveLoop() }
        } catch (t: Throwable) {
            runCatching { sock.close() }
            throw t
        }
    }

    suspend fun subscribe(topicFilter: String, qos: Int = 0): Unit = withContext(Dispatchers.IO) {
        val out = output ?: throw IOException("Not connected")
        val packetId = nextPacketId()
        val body = ByteArrayOutputStream().apply {
            write((packetId ushr 8) and 0xFF)
            write(packetId and 0xFF)
            writeUtf8(this, topicFilter)
            write(qos and 0x03)
        }.toByteArray()
        val packet = framePacket(TYPE_SUBSCRIBE, flags = 0x02, body = body)
        writeMutex.withLock {
            out.write(packet)
            out.flush()
        }
    }

    suspend fun publish(topic: String, payload: String): Unit = withContext(Dispatchers.IO) {
        val out = output ?: throw IOException("Not connected")
        val payloadBytes = payload.toByteArray(StandardCharsets.UTF_8)
        val body = ByteArrayOutputStream().apply {
            writeUtf8(this, topic)
            write(payloadBytes)
        }.toByteArray()
        val packet = framePacket(TYPE_PUBLISH, flags = 0x00, body = body)
        writeMutex.withLock {
            out.write(packet)
            out.flush()
        }
    }

    suspend fun disconnect() {
        val wasConnected = isConnected
        isConnected = false
        readerJob?.cancel()
        keepAliveJob?.cancel()
        scope?.cancel()
        scope = null
        withContext(Dispatchers.IO) {
            if (wasConnected) {
                runCatching {
                    writeMutex.withLock {
                        output?.write(byteArrayOf((TYPE_DISCONNECT shl 4).toByte(), 0))
                        output?.flush()
                    }
                }
            }
            runCatching { socket?.close() }
            socket = null
            output = null
        }
    }

    private suspend fun readLoop(inStream: DataInputStream) {
        var failure: Throwable? = null
        try {
            while (scope?.isActive == true && isConnected) {
                val pkt = readPacket(inStream)
                when (pkt.packetType) {
                    TYPE_PUBLISH -> handleIncomingPublish(pkt.flags, pkt.body)
                    TYPE_SUBACK -> {
                        if (pkt.body.size >= 3 && pkt.body.drop(2).any { (it.toInt() and 0xFF) == 0x80 }) {
                            throw IOException("MQTT subscription rejected (0x80)")
                        }
                    }
                    TYPE_PINGRESP, TYPE_PUBACK -> Unit
                    else -> Unit
                }
            }
        } catch (t: Throwable) {
            if (isConnected) failure = t
        } finally {
            val notify = isConnected
            isConnected = false
            keepAliveJob?.cancel()
            runCatching { socket?.close() }
            socket = null
            output = null
            scope?.cancel()
            scope = null
            if (notify) {
                onDisconnected(failure)
            }
        }
    }

    private suspend fun keepAliveLoop() {
        val intervalMs = (keepAliveSec * 1000L * 2L) / 3L
        while (scope?.isActive == true && isConnected) {
            delay(intervalMs.coerceAtLeast(3_000L))
            if (!isConnected) break
            try {
                val out = output ?: break
                writeMutex.withLock {
                    out.write(byteArrayOf((TYPE_PINGREQ shl 4).toByte(), 0))
                    out.flush()
                }
            } catch (_: Throwable) {
                // Closing socket unblocks readLoop immediately instead of waiting for full soTimeout
                runCatching { socket?.close() }
                break
            }
        }
    }

    private suspend fun handleIncomingPublish(flags: Int, body: ByteArray) {
        if (body.size < 2) return
        val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
        var offset = 2
        if (offset + topicLen > body.size) return
        val topic = String(body, offset, topicLen, StandardCharsets.UTF_8)
        offset += topicLen

        val qos = (flags ushr 1) and 0x03
        if (qos > 0) {
            if (offset + 2 > body.size) return
            val packetIdHigh = body[offset]
            val packetIdLow = body[offset + 1]
            offset += 2
            if (qos == 1) {
                runCatching {
                    val out = output
                    if (out != null) {
                        writeMutex.withLock {
                            out.write(byteArrayOf((TYPE_PUBACK shl 4).toByte(), 2, packetIdHigh, packetIdLow))
                            out.flush()
                        }
                    }
                }
            }
        }
        val payload = if (offset < body.size) {
            String(body, offset, body.size - offset, StandardCharsets.UTF_8)
        } else {
            ""
        }
        onMessage(topic, payload)
    }

    private fun buildConnectPacket(): ByteArray {
        val hasUser = !username.isNullOrEmpty()
        val hasPass = !password.isNullOrEmpty() && hasUser
        var connectFlags = 0x02 // Clean Session
        if (hasUser) connectFlags = connectFlags or 0x80
        if (hasPass) connectFlags = connectFlags or 0x40

        val body = ByteArrayOutputStream().apply {
            writeUtf8(this, "MQTT")
            write(4) // Protocol level 4 (MQTT 3.1.1)
            write(connectFlags)
            write((keepAliveSec ushr 8) and 0xFF)
            write(keepAliveSec and 0xFF)
            writeUtf8(this, clientId)
            if (hasUser) writeUtf8(this, username!!)
            if (hasPass) writeUtf8(this, password!!)
        }.toByteArray()

        return framePacket(TYPE_CONNECT, flags = 0, body = body)
    }

    private fun nextPacketId(): Int = synchronized(packetIdLock) {
        val id = nextPacketId
        nextPacketId = if (id >= 0xFFFF) 1 else id + 1
        id
    }

    private data class RawPacket(val packetType: Int, val flags: Int, val body: ByteArray)

    companion object {
        private const val TYPE_CONNECT = 1
        private const val TYPE_CONNACK = 2
        private const val TYPE_PUBLISH = 3
        private const val TYPE_PUBACK = 4
        private const val TYPE_SUBSCRIBE = 8
        private const val TYPE_SUBACK = 9
        private const val TYPE_PINGREQ = 12
        private const val TYPE_PINGRESP = 13
        private const val TYPE_DISCONNECT = 14
        const val MAX_PACKET_BYTES = 256 * 1024

        internal fun framePacket(type: Int, flags: Int, body: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(body.size + 5)
            out.write(((type and 0x0F) shl 4) or (flags and 0x0F))
            var rem = body.size
            do {
                var encoded = rem % 128
                rem /= 128
                if (rem > 0) encoded = encoded or 0x80
                out.write(encoded)
            } while (rem > 0)
            out.write(body)
            return out.toByteArray()
        }

        private fun readPacket(inStream: DataInputStream): RawPacket {
            val first = inStream.read()
            if (first < 0) throw EOFException("MQTT stream closed")
            val packetType = (first ushr 4) and 0x0F
            val flags = first and 0x0F

            var multiplier = 1
            var remainingLength = 0
            var digits = 0
            do {
                val b = inStream.read()
                if (b < 0) throw EOFException("Truncated MQTT remaining length")
                remainingLength += (b and 0x7F) * multiplier
                multiplier *= 128
                digits++
                if (digits > 4) throw IOException("Malformed MQTT remaining length")
            } while ((b and 0x80) != 0)

            if (remainingLength > MAX_PACKET_BYTES) {
                throw IOException("MQTT packet exceeds limit: $remainingLength bytes")
            }

            val body = ByteArray(remainingLength)
            if (remainingLength > 0) {
                inStream.readFully(body)
            }
            return RawPacket(packetType, flags, body)
        }

        private fun writeUtf8(out: ByteArrayOutputStream, text: String) {
            val bytes = text.toByteArray(StandardCharsets.UTF_8)
            out.write((bytes.size ushr 8) and 0xFF)
            out.write(bytes.size and 0xFF)
            out.write(bytes)
        }
    }
}
