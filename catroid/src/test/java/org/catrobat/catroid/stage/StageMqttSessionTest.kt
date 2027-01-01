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

package org.catrobat.catroid.stage

import org.catrobat.catroid.devices.mqtt.MqttManager
import org.catrobat.catroid.devices.mqtt.MqttMultiplayerTransport
import org.catrobat.catroid.test.mqtt.FakeMqttClient
import org.catrobat.catroid.test.mqtt.FakeMqttClientFactory
import org.catrobat.catroid.test.mqtt.TEST_CONFIG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Mockito.mock

class StageMqttSessionTest {

    @Test
    fun testReplacementDuringExitKeepsItsConnectionAndRoom() {
        val client = FakeMqttClient()
        val manager = MqttManager(FakeMqttClientFactory(client), { it.run() }) { it.run() }
        val transport = MqttMultiplayerTransport(manager)
        val received = mutableListOf<String>()
        var startReplacement: (() -> Unit)? = null

        // Resume the next stage at the first MQTT lookup on the old stage's exit worker.
        fun onLookup() {
            val start = startReplacement
            startReplacement = null
            start?.invoke()
        }

        stopKoin()
        startKoin {
            modules(module {
                single { mock(SpeechRecognitionHolderFactory::class.java) }
                factory {
                    onLookup()
                    manager
                }
                factory {
                    onLookup()
                    transport
                }
            })
        }
        try {
            val old = StageResourceHolder(mock(StageActivity::class.java))
            startReplacement = {
                StageResourceHolder(mock(StageActivity::class.java))
                val session = manager.currentSession()
                assertTrue(session.connect(TEST_CONFIG))
                assertTrue(transport.startForSession(session, TEST_CONFIG, "next", "me") { _, value ->
                    received.add(value)
                })
            }
            old.disconnectMqttBroker()
            old.disconnectMqttBroker()

            assertTrue(manager.isConnected)
            client.deliver("catrobat/multiplayer/next/peer/score", "42")
            manager.dispatchPendingMessages()
            assertEquals(listOf("42"), received)
        } finally {
            manager.disconnect()
            stopKoin()
        }
    }
}
