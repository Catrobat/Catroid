/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2027 The Catrobat Team
 * (<http://developer.catrobat.org/credits>)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * An additional term exception under section 7 of the GNU Affero
 * General Public License, version 3, is available at
 * http://developer.catrobat.org/license_additional_term
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.catrobat.catroid.test.mqtt

import org.catrobat.catroid.devices.mqtt.MqttBroker
import org.catrobat.catroid.devices.mqtt.MqttClientFactory
import org.catrobat.catroid.devices.mqtt.MqttConnectionConfig
import org.catrobat.catroid.devices.mqtt.MqttLastWill
import org.catrobat.catroid.devices.mqtt.MqttManager
import org.catrobat.catroid.devices.mqtt.PahoMqttClient
import java.io.DataInputStream
import java.io.FilterOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class MqttLastWillTest {

    private val broker = MqttBroker("localhost", 1883, false)
    private val topic = " game/猫/Player 1 "
    private val message = "e\u0301\n🎮\r\n "
    private val config = TEST_CONFIG.copy(lastWill = MqttLastWill(broker, topic, message))

    private fun connect(settings: MqttConnectionConfig): FakeMqttClient {
        val client = FakeMqttClient()
        assertTrue(MqttManager(FakeMqttClientFactory(client)).connect(settings))
        return client
    }

    @Test
    fun testWillKeepsExactInputAndExistingConnectionOptions() {
        val client = connect(config.copy(username = "alice", password = "password"))
        val options = checkNotNull(client.connectOptions)
        assertEquals(topic, options.willDestination)
        assertArrayEquals(message.toByteArray(), client.willPayload)
        assertEquals(0, options.willMessage.qos)
        assertFalse(options.willMessage.isRetained)
        assertTrue(options.isCleanSession)
        assertEquals(5, options.connectionTimeout)
        assertEquals("alice", options.userName)
        assertEquals("password", String(options.password))
        assertFalse(client.publishCalled)
    }

    @Test
    fun testCopiedConnectionCannotSendWillToADifferentBroker() {
        listOf(
            config.copy(host = "otherhost"),
            config.copy(port = 8883),
            config.copy(useTls = true),
            config.copy(lastWill = null)
        ).forEach {
            val client = connect(it)
            assertNull(client.connectOptions?.willDestination)
            assertNull(client.willPayload)
        }
    }

    @Test
    fun testSubscriptionAndRetryUseFreshOptionsForTheSameRun() {
        val first = FakeMqttClient()
        val retry = FakeMqttClient()
        val clients = ArrayDeque(listOf(first, retry))
        val manager = MqttManager(MqttClientFactory { _, _ -> clients.removeFirst() })
        assertTrue(manager.subscribe(config, "game/#", 2))
        first.connected = false
        assertTrue(manager.reconnectNow())
        assertNotSame(first.connectOptions, retry.connectOptions)
        listOf(first, retry).forEach {
            assertEquals(topic, it.connectOptions?.willDestination)
            assertArrayEquals(message.toByteArray(), it.willPayload)
            assertEquals(2, it.lastSubscribeQos)
            assertFalse(it.publishCalled)
        }
    }

    @Test
    fun testRejectedConnectionDoesNotRetryWithoutTheWill() {
        val client = FakeMqttClient().apply { throwOnConnect = true }
        val manager = MqttManager(FakeMqttClientFactory(client))
        assertFalse(manager.connect(config))
        assertFalse(manager.reconnectNow())
        assertEquals(topic, client.connectOptions?.willDestination)
        assertTrue(client.closeCalled)
    }

    @Test
    fun testDelayedDnsResolutionCannotOpenASocketAfterTimeout() {
        val host = "127.0.0.1"
        ServerSocket(0, 1, InetAddress.getByName(host)).use { server ->
            val client = PahoMqttClient("tcp://$host:${server.localPort}", "delayed-dns")
            val factory = mock(SocketFactory::class.java)
            val worker = CompletableFuture<Thread>()
            val resolved = CountDownLatch(1)
            Socket().use { socket ->
                // Paho asks for its socket immediately after DNS. Hold it at that boundary.
                `when`(factory.createSocket()).thenAnswer {
                    worker.complete(Thread.currentThread())
                    check(resolved.await(10, TimeUnit.SECONDS))
                    socket
                }
                val options = MqttConnectOptions().apply {
                    socketFactory = factory
                    setWill(topic, message.toByteArray(), 0, false)
                }
                try {
                    val error = assertThrows(MqttException::class.java) { client.connect(options) }
                    client.close()
                    assertEquals(MqttException.REASON_CODE_CLIENT_TIMEOUT.toInt(), error.reasonCode)
                    assertSame(factory, options.socketFactory)
                } finally {
                    resolved.countDown()
                }
                val connection = worker.get(1, TimeUnit.SECONDS)
                connection.join(2_000)
                assertFalse("Paho connected after cancellation", socket.isConnected)
                assertTrue("The late socket was not closed", socket.isClosed)
                assertFalse("Paho's connection worker is still running", connection.isAlive)
            }
        }
    }

    private fun readConnect(peer: Socket): DataInputStream {
        val input = DataInputStream(peer.getInputStream())
        assertEquals(0x10, input.read()) // CONNECT
        val length = input.readUnsignedByte()
        assertTrue("This CONNECT uses a single length byte", length < 128)
        input.readFully(ByteArray(length))
        return input
    }

    private class StalledDisconnectSocket : Socket() {
        private val writing = CountDownLatch(1)
        private val closed = CountDownLatch(1)
        private val resumeWriter = CountDownLatch(1)

        override fun getOutputStream() = object : FilterOutputStream(super.getOutputStream()) {
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                if (length > 0 && bytes[offset] == 0xE0.toByte()) {
                    writing.countDown()
                    check(resumeWriter.await(10, TimeUnit.SECONDS))
                }
                out.write(bytes, offset, length)
            }
        }

        override fun close() {
            super.close()
            closed.countDown()
        }

        fun assertDisconnectCompletes(client: PahoMqttClient, clientId: String) {
            val teardown = CompletableFuture.runAsync {
                client.disconnect()
                client.close()
            }
            val workers = try {
                assertTrue(writing.await(2, TimeUnit.SECONDS))
                assertTrue("DISCONNECT left the socket open", closed.await(5, TimeUnit.SECONDS))
                Thread.getAllStackTraces().keys.filter { it.name.endsWith(": $clientId") }
            } finally {
                resumeWriter.countDown()
            }
            teardown.get(2, TimeUnit.SECONDS)
            // A closed socket alone can leave Paho 1.2.5 waiting for its original DISCONNECT token.
            assertTrue(workers.isNotEmpty())
            workers.forEach {
                it.join(2_000)
                assertFalse("${it.name} is still running", it.isAlive)
            }
        }
    }

    @Test
    fun testStalledDisconnectWriteClosesTheEstablishedSocket() {
        val host = "127.0.0.1"
        val clientId = "slow-disconnect"
        StalledDisconnectSocket().use { socket ->
            ServerSocket(0, 1, InetAddress.getByName(host)).use { server ->
                server.soTimeout = 3_000
                val client = PahoMqttClient("tcp://$host:${server.localPort}", clientId)
                val factory = mock(SocketFactory::class.java)
                `when`(factory.createSocket()).thenReturn(socket)
                val options = MqttConnectOptions().apply { socketFactory = factory }
                val connecting = CompletableFuture.runAsync { client.connect(options) }
                server.accept().use { peer ->
                    peer.soTimeout = 3_000
                    val input = readConnect(peer)
                    peer.getOutputStream().write(byteArrayOf(0x20, 2, 0, 0)) // CONNACK
                    connecting.get(3, TimeUnit.SECONDS)
                    socket.assertDisconnectCompletes(client, clientId)
                    assertEquals(-1, input.read())
                    assertFalse(client.isConnected)
                }
            }
        }
    }

    @Test(timeout = 10_000)
    fun testConnectTimeoutClosesTheWillConnectionWithoutAnotherAttempt() {
        val host = "127.0.0.1"
        ServerSocket(0, 2, InetAddress.getByName(host)).use { server ->
            val destination = MqttBroker(host, server.localPort, false)
            val will = MqttLastWill(destination, topic, message)
            val manager = MqttManager()

            // Let TCP connect but withhold CONNACK until Paho's synchronous wait has expired.
            assertFalse(manager.connect(config.copy(host = host, port = server.localPort, lastWill = will)))
            manager.disconnect()

            server.soTimeout = 1_000
            server.accept().use { peer ->
                peer.soTimeout = 1_000
                val input = readConnect(peer)
                assertEquals("Expected DISCONNECT before EOF", 0xE0, input.read())
                assertEquals(0, input.read())
                assertEquals(-1, input.read())
            }
            assertThrows(SocketTimeoutException::class.java) { server.accept().close() }
        }
    }

    @Test
    fun testInvalidTopicDoesNotBreakAnOtherwiseUsableConnection() {
        listOf(
            "", "  ", "+", "a/#", "t\u0000", "a\tb", "\u0085", "\uD800", "\uDC00", "🎮", "\uFDD0", "\uFFFE"
        ).forEach {
            assertFalse(MqttLastWill.isValidTopic(it))
            assertNull(connect(config.copy(lastWill = MqttLastWill(broker, it, message))).willPayload)
        }
    }

    @Test
    fun testUtf8ByteLimitsApplyToBothFields() {
        val maximum = "猫".repeat(21_845)
        assertEquals(65_535, maximum.toByteArray().size)
        val client = connect(config.copy(lastWill = MqttLastWill(broker, maximum, maximum)))
        assertEquals(maximum, client.connectOptions?.willDestination)
        assertArrayEquals(maximum.toByteArray(), client.willPayload)
        val tooLong = maximum + "a"
        assertNull(connect(config.copy(lastWill = MqttLastWill(broker, tooLong, ""))).willPayload)
        assertNull(connect(config.copy(lastWill = MqttLastWill(broker, topic, tooLong))).willPayload)
    }

    @Test
    fun testMessageDoesNotSilentlyReplaceMalformedText() {
        listOf("\uD800", "\uDC00", "start\uD800end").forEach {
            assertFalse(MqttLastWill.isValidMessage(it))
            assertNull(connect(config.copy(lastWill = MqttLastWill(broker, topic, it))).willPayload)
        }
        assertTrue(MqttLastWill.isValidMessage(""))
        assertTrue(MqttLastWill.isValidMessage(" \t\n "))
    }
}
