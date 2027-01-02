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

import android.os.Build
import android.preference.PreferenceManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.catrobat.catroid.devices.mqtt.MqttClientFactory
import org.catrobat.catroid.devices.mqtt.MqttConnectionConfig
import org.catrobat.catroid.devices.mqtt.MqttLastWill
import org.catrobat.catroid.devices.mqtt.MqttManager
import org.catrobat.catroid.devices.mqtt.MqttSettings
import org.catrobat.catroid.ui.recyclerview.repository.MqttPasswordRepository
import org.catrobat.catroid.ui.settingsfragments.MqttSettingsFragment
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.junit.After

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], instrumentedPackages = [])
class MqttSettingsTest {

    private val mockMqttPasswordRepository = mockk<MqttPasswordRepository>(relaxed = true)
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        stopKoin()
        startKoin {
            modules(module {
                single<MqttPasswordRepository> { mockMqttPasswordRepository }
            })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun testMqttEnabledDefaultIsFalse() {
        assertFalse(SettingsFragment.isMqttSharedPreferenceEnabled(context))
    }

    @Suppress("DEPRECATION")
    private val preferences get() = PreferenceManager.getDefaultSharedPreferences(context)

    private fun connectWithWill(message: String?): FakeMqttClient {
        configureWill(message)
        return connect()
    }

    private fun configureWill(message: String?) {
        preferences.edit()
            .putBoolean(SettingsFragment.SETTINGS_SHOW_MQTT_BRICKS, true)
            .putString(SettingsFragment.MQTT_HOST, "broker.local")
            .putString(SettingsFragment.MQTT_PORT, "1883")
            .putBoolean(SettingsFragment.MQTT_TLS, false)
            .putString("setting_mqtt_will_topic", "game/42/alex")
            .putString("setting_mqtt_will_message", message)
            .putString("setting_mqtt_will_host", "broker.local")
            .putInt("setting_mqtt_will_port", 1883)
            .putBoolean("setting_mqtt_will_tls", false)
            .commit()
    }

    private fun connect(): FakeMqttClient {
        val client = FakeMqttClient()
        assertTrue(MqttManager(FakeMqttClientFactory(client)).connectFromContext(context))
        return client
    }

    @Test
    fun testNoRecordConnectsWithoutAWill() {
        preferences.edit().putBoolean(SettingsFragment.SETTINGS_SHOW_MQTT_BRICKS, true).commit()
        val client = connect()
        assertNull(client.connectOptions?.willDestination)
        assertNull(client.willPayload)
    }

    @Test
    fun testSavedWillReachesConnectWithExactBytes() {
        val message = "  offline ☕\n🎮  "
        val client = connectWithWill(message)
        assertEquals("game/42/alex", client.connectOptions?.willDestination)
        assertArrayEquals(message.toByteArray(), client.willPayload)
    }

    @Test
    fun testExplicitEmptyWillIsSent() {
        val client = connectWithWill("")
        assertEquals("game/42/alex", client.connectOptions?.willDestination)
        assertArrayEquals(byteArrayOf(), client.willPayload)
    }

    @Test
    fun testClearWhileCreatingRetryClientDoesNotRearmWill() {
        configureWill("offline")
        val first = FakeMqttClient()
        val retry = FakeMqttClient()
        val manager = MqttManager(MqttClientFactory { _, _ ->
            if (!first.connectCalled) return@MqttClientFactory first
            MqttSettings(context).clearWill()
            retry
        })
        assertTrue(manager.connectFromContext(context))
        first.connected = false
        assertTrue(manager.reconnectNow())
        assertArrayEquals("offline".toByteArray(), first.willPayload)
        assertNull(retry.connectOptions?.willDestination)
        assertNull(retry.willPayload)
    }

    @Test
    fun testRetryKeepsStageIdentityWhenWillIsPausedOrSavedForAnotherBroker() {
        configureWill("offline")
        preferences.edit().putString(SettingsFragment.MQTT_CLIENT_ID, "player")
            .putString(SettingsFragment.MQTT_USERNAME, "alex").commit()
        every { mockMqttPasswordRepository.getPassword() } returns "original"
        val client = FakeMqttClient()
        val factory = FakeMqttClientFactory(client)
        val manager = MqttManager(factory)
        assertTrue(manager.connectFromContext(context))
        assertArrayEquals("offline".toByteArray(), client.willPayload)

        preferences.edit().putString(SettingsFragment.MQTT_HOST, "second.local")
            .putString(SettingsFragment.MQTT_PORT, "8883").putBoolean(SettingsFragment.MQTT_TLS, true)
            .putString(SettingsFragment.MQTT_CLIENT_ID, "another").putString(SettingsFragment.MQTT_USERNAME, "sam")
            .commit()
        client.connected = false
        assertTrue(manager.reconnectNow())
        assertEquals("tcp://broker.local:1883", factory.lastBrokerUrl)
        assertNull(client.willPayload)

        val settings = MqttSettings(context)
        assertTrue(settings.saveWill(MqttLastWill(settings.broker, "game/42/alex", "offline")))
        client.connected = false
        assertTrue(manager.reconnectNow())
        assertNull(client.connectOptions?.willDestination)
        assertNull(client.willPayload)
        assertEquals("tcp://broker.local:1883", factory.lastBrokerUrl)
        assertEquals("player", factory.lastClientId)
        assertEquals("alex", client.connectOptions?.userName)
        assertArrayEquals("original".toCharArray(), client.connectOptions?.password)
        verify(exactly = 1) { mockMqttPasswordRepository.getPassword() }
    }

    @Test
    fun testRetryUsesCurrentApprovalForTheSameBroker() {
        configureWill("old")
        val client = FakeMqttClient()
        val manager = MqttManager(FakeMqttClientFactory(client))
        assertTrue(manager.connectFromContext(context))
        val settings = MqttSettings(context)
        val edits = listOf("alex" to "old", "alex" to "new", "sana" to "new", "sana" to "", "sana" to "🎮")
        for ((player, message) in edits) {
            val topic = "game/42/$player"
            assertTrue(settings.saveWill(MqttLastWill(settings.broker, topic, message)))
            client.connected = false
            assertTrue(manager.reconnectNow())
            assertEquals(topic, client.connectOptions?.willDestination)
            assertArrayEquals(message.toByteArray(), client.willPayload)
        }
    }

    @Test
    fun testSubscriptionRechecksWillAfterStageSetup() {
        configureWill("offline")
        val config = MqttConnectionConfig.fromContext(context)
        MqttSettings(context).clearWill()
        val client = FakeMqttClient()
        val manager = MqttManager(FakeMqttClientFactory(client))
        assertTrue(manager.subscribe(config, "game/#", 2))
        assertNull(client.willPayload)
        assertEquals(2, client.lastSubscribeQos)
    }

    @Test
    fun testCopiedConfigRespectsRemovalAndOriginalBroker() {
        configureWill("offline")
        val config = MqttConnectionConfig.fromContext(context)
        val client = FakeMqttClient()
        val factory = FakeMqttClientFactory(client)
        assertTrue(MqttManager(factory).connect(config.copy(lastWill = null)))
        assertNull(client.willPayload)

        preferences.edit().putString(SettingsFragment.MQTT_HOST, "second.local").commit()
        val settings = MqttSettings(context)
        assertTrue(settings.saveWill(MqttLastWill(settings.broker, "game/42/alex", "other")))
        client.connected = false
        assertTrue(MqttManager(factory).connect(config.copy(host = "second.local")))
        assertNull(client.willPayload)
    }

    @Test
    fun testMissingWillMessageDoesNotPreventNormalConnection() {
        val client = connectWithWill(null)
        assertNull(client.connectOptions?.willDestination)
        assertNull(client.willPayload)
    }

    @Test
    fun testMissingOrMalformedSavedBrokerDoesNotAuthorizeAWill() {
        listOf("host", "port", "tls", "topic", "message").forEach { field ->
            connectWithWill("offline")
            val key = "setting_mqtt_will_$field"
            preferences.edit().remove(key).commit()
            assertNull(connect().willPayload)
            preferences.edit().putFloat(key, 1f).commit()
            assertNull(connect().willPayload)
        }
    }

    @Test
    fun testFallbackPortDoesNotActivateWillEvenWhenItMatches() {
        connectWithWill("offline")
        preferences.edit().putString(SettingsFragment.MQTT_PORT, "invalid").commit()
        assertEquals(1883, MqttConnectionConfig.fromContext(context).port)
        assertNull(connect().willPayload)
        preferences.edit().putString(SettingsFragment.MQTT_PORT, "01883")
            .putString(SettingsFragment.MQTT_HOST, " broker.local ").commit()
        assertEquals("game/42/alex", connect().connectOptions?.willDestination)
    }

    @Test
    fun testSaveReplacesTheWholeRecordAndClearLeavesOtherSettingsAlone() {
        connectWithWill("old")
        val broker = MqttSettings(context).broker
        val replacement = MqttLastWill(broker, "game/42/sana", "new")
        repeat(2) {
            assertTrue(MqttSettings(context).saveWill(replacement))
            val client = connect()
            assertEquals(replacement.topic, client.connectOptions?.willDestination)
            assertArrayEquals(replacement.message.toByteArray(), client.willPayload)
        }
        preferences.edit().putString(SettingsFragment.MQTT_HOST, "second.local").commit()
        assertFalse(MqttSettings(context).saveWill(replacement))
        assertNull(connect().willPayload)
        MqttSettings(context).clearWill()
        assertFalse(MqttSettings(context).hasWill)
        assertEquals("second.local", SettingsFragment.getMqttHost(context))
        assertTrue(SettingsFragment.isMqttSharedPreferenceEnabled(context))
        assertNull(connect().willPayload)
    }

    @Test
    fun testMqttHostDefaultIs192168_0_1() {
        assertEquals("192.168.0.1", SettingsFragment.getMqttHost(context))
    }

    @Test
    fun testMqttPortDefaultIs1883() {
        assertEquals(1883, SettingsFragment.getMqttPort(context))
    }

    @Test
    fun testMqttTlsEnabledDefaultIsFalse() {
        assertFalse(SettingsFragment.isMqttTlsEnabled(context))
    }

    @Test
    fun testMqttUsernameDefaultIsEmpty() {
        assertEquals("", SettingsFragment.getMqttUsername(context))
    }

    @Test
    fun testMqttPasswordDefaultIsEmpty() {
        every { mockMqttPasswordRepository.getPassword() } returns ""
        assertEquals("", SettingsFragment.getMqttPassword())
        verify(exactly = 1) { mockMqttPasswordRepository.getPassword() }
    }

    @Test
    fun testMqttClientIdDefaultIsEmpty() {
        assertEquals("", SettingsFragment.getMqttClientId(context))
    }

    @Test
    fun testMqttEnabledPersistsAfterWrite() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putBoolean(SettingsFragment.SETTINGS_SHOW_MQTT_BRICKS, true).commit()
        assertTrue(SettingsFragment.isMqttSharedPreferenceEnabled(context))
    }

    @Test
    fun testMqttHostPersistsAfterWrite() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(SettingsFragment.MQTT_HOST, "broker.hivemq.com").commit()
        assertEquals("broker.hivemq.com", SettingsFragment.getMqttHost(context))
    }

    @Test
    fun testMqttPortPersistsAfterWrite() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(SettingsFragment.MQTT_PORT, "8883").commit()
        assertEquals(8883, SettingsFragment.getMqttPort(context))
    }

    @Test
    fun testMqttTlsPersistsAfterWrite() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putBoolean(SettingsFragment.MQTT_TLS, true).commit()
        assertTrue(SettingsFragment.isMqttTlsEnabled(context))
    }

    @Test
    fun testMqttUsernamePersistsAfterWrite() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(SettingsFragment.MQTT_USERNAME, "testuser").commit()
        assertEquals("testuser", SettingsFragment.getMqttUsername(context))
    }

    @Test
    fun testMqttPasswordPersistsAfterWrite() {
        every { mockMqttPasswordRepository.getPassword() } returns "secret"
        assertEquals("secret", SettingsFragment.getMqttPassword())
        verify(exactly = 1) { mockMqttPasswordRepository.getPassword() }
    }

    @Test
    fun testMqttPasswordNotStoredInDefaultPrefs() {
        assertFalse(
            PreferenceManager.getDefaultSharedPreferences(context)
                .contains(SettingsFragment.MQTT_PASSWORD)
        )
    }

    @Test
    fun testMqttClientIdPersistsAfterWrite() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(SettingsFragment.MQTT_CLIENT_ID, "device-001").commit()
        assertEquals("device-001", SettingsFragment.getMqttClientId(context))
    }

    @Test
    fun testMqttPortFallbackOnNonIntegerValue() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(SettingsFragment.MQTT_PORT, "abc").commit()
        assertEquals(1883, SettingsFragment.getMqttPort(context))
    }

    @Test
    fun testMqttPortFallbackOnEmptyValue() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(SettingsFragment.MQTT_PORT, "").commit()
        assertEquals(1883, SettingsFragment.getMqttPort(context))
    }

    @Test
    fun testMqttPortFallbackOnFloatValue() {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit().putString(SettingsFragment.MQTT_PORT, "1883.5").commit()
        assertEquals(1883, SettingsFragment.getMqttPort(context))
    }

    @Test
    fun testPortValidationRejectsZero() {
        assertFalse(MqttSettingsFragment.isValidPort("0"))
    }

    @Test
    fun testPortValidationRejectsNegativeNumber() {
        assertFalse(MqttSettingsFragment.isValidPort("-1"))
    }

    @Test
    fun testPortValidationRejects65536() {
        assertFalse(MqttSettingsFragment.isValidPort("65536"))
    }

    @Test
    fun testPortValidationAcceptsMinBoundary() {
        assertTrue(MqttSettingsFragment.isValidPort("1"))
    }

    @Test
    fun testPortValidationAccepts1883() {
        assertTrue(MqttSettingsFragment.isValidPort("1883"))
    }

    @Test
    fun testPortValidationAcceptsMaxBoundary() {
        assertTrue(MqttSettingsFragment.isValidPort("65535"))
    }

    @Test
    fun testPortValidationRejectsAlphabeticString() {
        assertFalse(MqttSettingsFragment.isValidPort("abc"))
    }

    @Test
    fun testPortValidationRejectsEmptyString() {
        assertFalse(MqttSettingsFragment.isValidPort(""))
    }

    @Test
    fun testPortValidationRejectsPartialNumber() {
        assertFalse(MqttSettingsFragment.isValidPort("1883abc"))
    }

    @Test
    fun testPortValidationRejectsWhitespace() {
        assertFalse(MqttSettingsFragment.isValidPort(" 1883 "))
    }

    @Test
    fun testPortValidationRejectsFloatString() {
        assertFalse(MqttSettingsFragment.isValidPort("1883.5"))
    }
}
