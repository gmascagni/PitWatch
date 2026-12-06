package com.pitwatch.app

import com.pitwatch.app.transport.SimpleMqttClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.IOException
import java.net.ServerSocket

class SimpleMqttClientTest {
    @Test
    fun `connect subscribe publish and receive over local TCP loopback`() = runBlocking {
        val server = ServerSocket(0)
        val receivedPublish = CompletableDeferred<Pair<String, String>>()
        val echoedPayload = CompletableDeferred<Pair<String, String>>()

        val serverJob = launch(Dispatchers.IO) {
            server.use { srv ->
                val clientSock = srv.accept()
                clientSock.use { s ->
                    val input = DataInputStream(s.getInputStream())
                    val out = s.getOutputStream()

                    // Read CONNECT
                    val first = input.readByte().toInt() and 0xFF
                    assertEquals(0x10, first and 0xF0)
                    val len1 = input.readByte().toInt() and 0x7F
                    input.readFully(ByteArray(len1))
                    // Send CONNACK (0x20, 0x02, 0x00, 0x00)
                    out.write(byteArrayOf(0x20, 0x02, 0x00, 0x00))
                    out.flush()

                    // Read SUBSCRIBE
                    val subHead = input.readByte().toInt() and 0xFF
                    assertEquals(0x80, subHead and 0xF0)
                    val len2 = input.readByte().toInt() and 0x7F
                    val subBody = ByteArray(len2)
                    input.readFully(subBody)
                    // Send SUBACK
                    out.write(byteArrayOf(0x90.toByte(), 0x03, subBody[0], subBody[1], 0x00))
                    out.flush()

                    // Send incoming PUBLISH to client using multi-byte varint remaining length
                    val topicBytes = "flameboss/376356/send/data".toByteArray()
                    val msgBytes = """{"name":"temps","sec":123,"cook_id":1,"set_temp":1072,"blower":5000,"temps":[1070,650,-32767,-32767]}""".toByteArray()
                    val bodyOut = java.io.ByteArrayOutputStream().apply {
                        write((topicBytes.size ushr 8) and 0xFF)
                        write(topicBytes.size and 0xFF)
                        write(topicBytes)
                        write(msgBytes)
                    }.toByteArray()
                    out.write(0x30)
                    var rem = bodyOut.size
                    do {
                        var enc = rem % 128
                        rem /= 128
                        if (rem > 0) enc = enc or 0x80
                        out.write(enc)
                    } while (rem > 0)
                    out.write(bodyOut)
                    out.flush()

                    // Read client PUBLISH command
                    val pubHead = input.readByte().toInt() and 0xFF
                    assertEquals(0x30, pubHead and 0xF0)
                    val pLen = input.readByte().toInt() and 0x7F
                    val pBody = ByteArray(pLen)
                    input.readFully(pBody)
                    val tLen = ((pBody[0].toInt() and 0xFF) shl 8) or (pBody[1].toInt() and 0xFF)
                    val topic = String(pBody, 2, tLen)
                    val payload = String(pBody, 2 + tLen, pBody.size - 2 - tLen)
                    receivedPublish.complete(topic to payload)
                }
            }
        }

        val client = SimpleMqttClient(
            host = "127.0.0.1",
            port = server.localPort,
            clientId = "test-pw",
            username = "fb",
            password = "4321",
            onMessage = { topic, payload -> echoedPayload.complete(topic to payload) },
            onDisconnected = {}
        )

        withTimeout(5_000) {
            client.connect()
            assertTrue(client.isConnected)
            client.subscribe("#")
            client.publish("flameboss/376356/recv", """{"name":"set_temp","value":1100}""")

            val inbound = echoedPayload.await()
            assertEquals("flameboss/376356/send/data", inbound.first)
            assertTrue(inbound.second.contains(""""blower":5000"""))

            val outbound = receivedPublish.await()
            assertEquals("flameboss/376356/recv", outbound.first)
            assertEquals("""{"name":"set_temp","value":1100}""", outbound.second)
            client.disconnect()
        }
        serverJob.join()
    }

    @Test
    fun `rejects oversized MQTT frame header without OOM allocation`() = runBlocking {
        val server = ServerSocket(0)
        val serverJob = launch(Dispatchers.IO) {
            server.use { srv ->
                srv.accept().use { s ->
                    val input = DataInputStream(s.getInputStream())
                    val first = input.readByte().toInt() and 0xFF
                    assertEquals(0x10, first and 0xF0)
                    val len1 = input.readByte().toInt() and 0x7F
                    input.readFully(ByteArray(len1))
                    // Send oversized CONNACK claim (remainingLength = 10 MB)
                    s.getOutputStream().apply {
                        write(0x20)
                        write(0x80)
                        write(0x80)
                        write(0x80)
                        write(0x05)
                        flush()
                    }
                }
            }
        }

        val client = SimpleMqttClient(
            host = "127.0.0.1",
            port = server.localPort,
            clientId = "test-dos",
            onMessage = { _, _ -> },
            onDisconnected = {}
        )

        var threwOversize = false
        try {
            withTimeout(5_000) { client.connect() }
        } catch (e: IOException) {
            threwOversize = e.message?.contains("exceeds limit") == true
        }
        assertTrue("Expected oversized MQTT IOException", threwOversize)
        serverJob.join()
    }
}
