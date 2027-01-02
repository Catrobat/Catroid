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

import org.catrobat.catroid.devices.mqtt.MqttClientFactory
import org.catrobat.catroid.devices.mqtt.MqttConnectionConfig
import org.catrobat.catroid.devices.mqtt.MqttLastWill
import org.catrobat.catroid.devices.mqtt.MqttManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MqttManagerRecoveryTest {

    private lateinit var fakeClient: FakeMqttClient
    private lateinit var fakeFactory: FakeMqttClientFactory
    private lateinit var manager: MqttManager

    private val defaultConfig = MqttConnectionConfig("broker.local", 1883, "client", "", "", false)

    @Before
    fun setUp() {
        fakeClient = FakeMqttClient()
        fakeFactory = FakeMqttClientFactory(fakeClient)
        manager = MqttManager(fakeFactory, { it.run() }) { it.run() }
    }

    private fun connected() = manager.connect(defaultConfig)

    @Test
    fun testConnectPassesTheResolvedBrokerUrlAndClientId() {
        connected()
        assertEquals("tcp://broker.local:1883", fakeFactory.lastBrokerUrl)
        assertEquals("client", fakeFactory.lastClientId)
    }

    @Test
    fun testTlsConnectUsesTheSecureScheme() {
        manager.connect(defaultConfig.copy(useTls = true, port = 8883))
        assertEquals("ssl://broker.local:8883", fakeFactory.lastBrokerUrl)
    }

    @Test
    fun testBlankClientIdIsReplacedWithAGeneratedOne() {
        manager.connect(defaultConfig.copy(clientId = "   "))
        assertTrue(fakeFactory.lastClientId!!.isNotBlank())
        assertFalse(fakeFactory.lastClientId == "   ")
    }

    @Test
    fun testConnectionLostTriggersRecoveryThatRestoresSubscriptions() {
        connected()
        manager.subscribe(defaultConfig, "home/#")
        fakeClient.subscribedTopics.clear()

        // Reported by Paho on its own thread; without the callback wired to the retry
        // machinery nothing would ever recover.
        fakeClient.dropConnection()
        assertFalse(manager.isConnected)

        assertTrue(manager.reconnectNow())
        assertTrue(manager.isConnected)
        assertTrue(fakeClient.subscribedTopics.contains("home/#"))
    }

    @Test
    fun testReconnectIsRefusedAfterAnIntentionalDisconnect() {
        connected()
        manager.disconnect()

        assertFalse(manager.reconnectNow())
        assertFalse(manager.isConnected)
    }

    @Test
    fun testConnectFinishingAfterDisconnectDoesNotLeaveALiveSession() {
        manager.disconnect()
        assertFalse(manager.establishConnection(defaultConfig))
        assertFalse(manager.isConnected)
    }

    @Test
    fun testExitBeforeConnectDoesNotSendOptionsToTheBroker() {
        manager = MqttManager(MqttClientFactory { _, _ ->
            manager.disconnect()
            fakeClient
        })
        assertFalse(connected())
        assertFalse(fakeClient.connectCalled)
        assertTrue(fakeClient.closeCalled)
    }

    @Test
    fun testExitWhileWaitingForTheBrokerDisconnectsTheLateConnection() {
        fakeClient.onConnect = { manager.disconnect() }
        assertFalse(connected())
        assertFalse(fakeClient.isConnected)
        assertTrue(fakeClient.disconnectCalled)
        assertTrue(fakeClient.closeCalled)
    }

    @Test
    fun testFailedNewConnectionCannotRetryThePreviousBroker() {
        assertTrue(connected())
        manager.disconnect()
        fakeClient.throwOnConnect = true
        assertFalse(manager.connect(defaultConfig.copy(host = "other.local")))
        fakeClient.throwOnConnect = false
        assertFalse(manager.reconnectNow())
        assertEquals("tcp://other.local:1883", fakeFactory.lastBrokerUrl)
    }

    @Test
    fun testRetiredClientCannotClearSubscriptionsOrDeliverToItsReplacement() {
        val replacement = FakeMqttClient()
        val clients = ArrayDeque(listOf(fakeClient, replacement))
        manager = MqttManager(MqttClientFactory { _, _ -> clients.removeFirst() }, { it.run() }) { it.run() }
        assertTrue(connected())
        manager.disconnect()
        assertTrue(connected())
        assertTrue(manager.subscribe(defaultConfig, "home/#"))
        fakeClient.dropConnection()
        fakeClient.deliver("home/status", "old")
        assertEquals(setOf("home/#"), manager.activeSubscriptions)
        assertEquals(0, manager.pendingMessageCount)
    }

    @Test
    fun testStageWorkerStartingAfterExitCannotReopenItsSession() {
        val previous = manager.currentSession()
        manager.disconnect()
        assertFalse(previous.connect(defaultConfig))
        assertFalse(fakeFactory.createCalled)
        assertTrue(connected())
        assertFalse(previous.connect(defaultConfig))
    }

    @Test
    fun testNewConnectionFinishesQueuedDisconnectBeforeReusingClientId() {
        val teardown = mutableListOf<Runnable>()
        val replacement = FakeMqttClient()
        val clients = ArrayDeque(listOf(fakeClient, replacement))
        manager = MqttManager(MqttClientFactory { _, _ -> clients.removeFirst() }, { it.run() }) { teardown.add(it) }
        assertTrue(connected())
        manager.disconnect()
        manager.disconnect()
        assertFalse(fakeClient.disconnectCalled)
        replacement.onConnect = {
            assertTrue(fakeClient.disconnectCalled)
            assertTrue(fakeClient.closeCalled)
        }
        assertTrue(connected())
        teardown.single().run()
        assertTrue(replacement.isConnected)
        assertFalse(replacement.disconnectCalled)
    }

    @Test
    fun testStalledDisconnectDoesNotBlockAnotherBrokerOrClientId() {
        listOf(defaultConfig.copy(host = "other.local"), defaultConfig.copy(clientId = "Client")).forEach { config ->
            withStalledDisconnect { replacement ->
                val next = FutureTask { manager.connect(config) }
                Thread(next).start()
                assertTrue(next.get(2, TimeUnit.SECONDS))
                assertTrue(replacement.isConnected)
            }
            assertTrue(manager.isConnected)
        }
    }

    @Test
    fun testStalledDisconnectRefusesClientIdReuseUntilTheOldClientCloses() {
        withStalledDisconnect { replacement ->
            val reuse = FutureTask { manager.connect(defaultConfig.copy(username = "new")) }
            Thread(reuse).start()
            assertFalse(reuse.get(7, TimeUnit.SECONDS))
            assertFalse(replacement.connectCalled)
        }
        assertTrue(connected())
    }

    private fun withStalledDisconnect(whileBlocked: (FakeMqttClient) -> Unit) {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val old = FakeMqttClient().apply {
            onDisconnect = {
                started.countDown()
                assertTrue(release.await(12, TimeUnit.SECONDS))
            }
        }
        val replacement = FakeMqttClient()
        val clients = ArrayDeque(listOf(old, replacement))
        manager = MqttManager(MqttClientFactory { _, _ -> clients.removeFirst() }, teardownExecutor = { it.run() })
        assertTrue(connected())
        val teardown = FutureTask { manager.disconnect() }
        Thread(teardown).start()
        try {
            assertTrue(started.await(2, TimeUnit.SECONDS))
            whileBlocked(replacement)
        } finally {
            release.countDown()
            teardown.get(2, TimeUnit.SECONDS)
        }
        assertTrue(old.closeCalled)
        assertFalse(replacement.closeCalled)
    }

    @Test
    fun testReturningToAnEarlierBrokerFinishesOnlyItsQueuedDisconnect() {
        val queued = mutableListOf<Runnable>()
        val other = FakeMqttClient()
        val replacement = FakeMqttClient()
        val clients = ArrayDeque(listOf(fakeClient, other, replacement))
        val factory = MqttClientFactory { _, _ -> clients.removeFirst() }
        manager = MqttManager(factory, teardownExecutor = { queued.add(it) })
        assertTrue(connected())
        manager.disconnect()
        assertTrue(manager.connect(defaultConfig.copy(port = 1884)))
        assertFalse(fakeClient.disconnectCalled)
        manager.disconnect()
        replacement.onConnect = { assertTrue(fakeClient.closeCalled) }
        assertTrue(manager.connect(defaultConfig.copy(host = "BROKER.LOCAL")))
        assertFalse(other.disconnectCalled)
        queued.forEach { it.run() }
        assertTrue(other.closeCalled)
        assertTrue(replacement.isConnected)
    }

    @Test
    fun testReusingClientIdWaitsForBothItsEndpointAndAWillOnAnotherListener() {
        val queued = mutableListOf<Runnable>()
        val other = FakeMqttClient()
        val replacement = FakeMqttClient()
        val clients = ArrayDeque(listOf(fakeClient, other, replacement))
        val factory = MqttClientFactory { _, _ -> clients.removeFirst() }
        manager = MqttManager(factory, teardownExecutor = { queued.add(it) })
        val listener = defaultConfig.copy(port = 1884)
        val will = MqttLastWill(listener.broker, "status", "offline")

        assertTrue(connected())
        manager.disconnect()
        assertTrue(manager.connect(listener.copy(lastWill = will)))
        assertFalse(fakeClient.closeCalled)
        manager.disconnect()
        replacement.onConnect = {
            assertTrue(fakeClient.closeCalled)
            assertTrue("Another listener may share the same broker", other.closeCalled)
        }
        assertTrue(manager.connect(defaultConfig.copy(lastWill = will)))
        assertNull(replacement.willPayload)
        queued.forEach { it.run() }
        assertTrue(replacement.isConnected)
    }

    @Test
    fun testPausedWillDoesNotBlockAnotherBrokerOrTransferItsApproval() {
        val queued = mutableListOf<Runnable>()
        val replacement = FakeMqttClient()
        val clients = ArrayDeque(listOf(fakeClient, replacement))
        val factory = MqttClientFactory { _, _ -> clients.removeFirst() }
        manager = MqttManager(factory, teardownExecutor = { queued.add(it) })
        val will = MqttLastWill(defaultConfig.broker, "status", "offline")
        assertTrue(manager.connect(defaultConfig.copy(host = "other.local", lastWill = will)))
        assertNull(fakeClient.willPayload)
        manager.disconnect()
        assertTrue(connected())
        assertFalse(fakeClient.closeCalled)
        queued.single().run()
        assertTrue(replacement.isConnected)
    }

    @Test
    fun testLateConnectionIsRetiredBeforeTheNextStageConnects() {
        val submitted = CountDownLatch(1)
        val accepted = CountDownLatch(1)
        val replacement = FakeMqttClient()
        val clients = ArrayDeque(listOf(fakeClient, replacement))
        manager = MqttManager(MqttClientFactory { _, _ -> clients.removeFirst() })
        fakeClient.onConnect = {
            submitted.countDown()
            assertTrue(accepted.await(5, TimeUnit.SECONDS))
        }
        val first = FutureTask { connected() }
        Thread(first).start()
        try {
            assertTrue(submitted.await(5, TimeUnit.SECONDS))
            manager.disconnect()
            replacement.onConnect = {
                assertTrue(fakeClient.disconnectCalled)
                assertTrue(fakeClient.closeCalled)
            }
        } finally {
            accepted.countDown()
        }
        assertTrue(connected())
        assertFalse(first.get(5, TimeUnit.SECONDS))
        assertTrue(replacement.isConnected)
    }

    @Test
    fun testDisconnectDoesNotWaitForTheClientBeforeClearingState() {
        connected()
        manager.subscribe(defaultConfig, "home/#")
        manager.disconnect()

        assertEquals(0, manager.activeSubscriptions.size)
        assertEquals(0, manager.registeredTopics.size)
        assertFalse(manager.isConnected)
    }
}
