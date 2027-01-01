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

@file:Suppress("DEPRECATION")

package org.catrobat.catroid.test.mqtt

import android.os.Build
import android.os.Looper
import android.preference.EditTextPreference
import android.preference.PreferenceManager
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.textfield.TextInputLayout
import org.catrobat.catroid.R
import org.catrobat.catroid.devices.mqtt.MqttSettings
import org.catrobat.catroid.ui.recyclerview.repository.InMemoryMqttPasswordRepository
import org.catrobat.catroid.ui.recyclerview.repository.MqttPasswordRepository
import org.catrobat.catroid.ui.settingsfragments.MqttSettingsFragment
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment
import org.junit.After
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class MqttWillDialogTest {

    private lateinit var controller: ActivityController<AppCompatActivity>
    private val activity get() = controller.get()
    private var fragment = MqttSettingsFragment()
    private val row get() = fragment.findPreference("setting_mqtt_will")
    private val settings get() = MqttSettings(activity)

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        stopKoin()
        startKoin { modules(module { single<MqttPasswordRepository> { InMemoryMqttPasswordRepository() } }) }
        PreferenceManager.getDefaultSharedPreferences(activity).edit().clear().commit()
        activity.fragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        idle()
        assertFalse(row.isEnabled)
        clickPreference(SettingsFragment.SETTINGS_SHOW_MQTT_BRICKS)
        assertTrue(row.isEnabled)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        stopKoin()
    }

    @Test
    fun testDefaultBrokerEmptyMessageAndClear() {
        val dialog = openDialog()
        assertEquals("tcp://192.168.0.1:1883", dialog.broker)
        dialog.topic.setText("game/alex")
        dialog.press(AlertDialog.BUTTON_POSITIVE)
        assertFalse(dialog.isShowing)
        assertEquals("", settings.activeWill?.message)
        assertEquals(activity.getString(R.string.mqtt_will_active), row.summary)

        clickPreference(SettingsFragment.SETTINGS_SHOW_MQTT_BRICKS)
        assertFalse(row.isEnabled)
        assertNull(settings.activeWill)
        clickPreference(SettingsFragment.SETTINGS_SHOW_MQTT_BRICKS)
        assertEquals("game/alex", settings.activeWill?.topic)
        openDialog().press(AlertDialog.BUTTON_NEUTRAL)
        assertFalse(settings.hasWill)
        assertEquals(activity.getString(R.string.preference_description_mqtt_will), row.summary)
    }

    @Test
    fun testInvalidInputCancelAndBackKeepLastConfirmedMessage() {
        val message = "  offline\n🎮  "
        save("game/猫", message)
        assertFalse(row.summary.contains(message))
        val edit = openDialog()
        assertEquals(message, edit.message.text.toString())
        edit.topic.setText("game/+")
        edit.message.setText("replacement")
        edit.press(AlertDialog.BUTTON_POSITIVE)
        assertTrue(edit.isShowing)
        assertEquals(
            activity.getString(R.string.mqtt_will_invalid_topic),
            edit.findViewById<TextInputLayout>(R.id.will_topic_input)?.error
        )
        edit.press(AlertDialog.BUTTON_NEGATIVE)
        assertEquals("game/猫", settings.activeWill?.topic)
        val cancelled = openDialog()
        cancelled.message.setText("")
        cancelled.onBackPressed()
        idle()
        assertEquals(message, settings.activeWill?.message)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun testLongTopicSurvivesSaveAndReopen() {
        val topic = "x".repeat(5_000) + "z"
        save(topic, "offline")
        assertEquals(topic, settings.activeWill?.topic)
        assertEquals(topic, openDialog().topic.text.toString())
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun testOversizedTopicDoesNotReplaceTheSavedWill() {
        save("game/1", "offline")
        val edit = openDialog()
        edit.topic.setText("x".repeat(65_536))
        edit.press(AlertDialog.BUTTON_POSITIVE)
        assertTrue(edit.isShowing)
        assertEquals(
            activity.getString(R.string.mqtt_will_invalid_topic),
            edit.findViewById<TextInputLayout>(R.id.will_topic_input)?.error
        )
        assertEquals("game/1", settings.activeWill?.topic)
    }

    @Test
    fun testBrokerChangesPauseUntilSavedForTheDisplayedDestination() {
        save("game/1", "offline")
        val host = fragment.findPreference(SettingsFragment.MQTT_HOST) as EditTextPreference
        host.text = "192.168.0.2"
        idle()
        assertEquals(activity.getString(R.string.mqtt_will_paused), row.summary)
        assertNull(settings.activeWill)
        host.text = "192.168.0.1"
        idle()
        assertEquals(activity.getString(R.string.mqtt_will_active), row.summary)
        clickPreference(SettingsFragment.MQTT_TLS)
        assertEquals(activity.getString(R.string.mqtt_will_paused), row.summary)
        val edit = openDialog()
        assertEquals("ssl://192.168.0.1:1883", edit.broker)
        assertEquals("offline", edit.message.text.toString())
        edit.press(AlertDialog.BUTTON_POSITIVE)
        assertEquals("offline", settings.activeWill?.message)
        clickPreference(SettingsFragment.MQTT_TLS)
        assertNull(settings.activeWill)
    }

    @Test
    fun testChangedBrokerDuringEditNeedsAnotherSave() {
        save("first", "game")
        val edit = openDialog()
        edit.topic.setText("other")
        edit.message.setText("over")
        (fragment.findPreference(SettingsFragment.MQTT_PORT) as EditTextPreference).text = "1884"
        edit.press(AlertDialog.BUTTON_POSITIVE)
        assertTrue(edit.isShowing)
        assertEquals("tcp://192.168.0.1:1884", edit.broker)
        assertEquals("first", settings.willTopic)
        assertNull(settings.activeWill)
        edit.press(AlertDialog.BUTTON_POSITIVE)
        assertEquals("other", settings.activeWill?.topic)
        assertEquals("over", settings.activeWill?.message)
    }

    @Test
    fun testInvalidPortCannotApproveTheFallbackDisplayedInTheDialog() {
        save("game", "offline")
        (fragment.findPreference(SettingsFragment.MQTT_PORT) as EditTextPreference).text = "invalid"
        val edit = openDialog()
        edit.message.setText("new")
        edit.press(AlertDialog.BUTTON_POSITIVE)
        assertTrue(edit.isShowing)
        assertEquals(
            activity.getString(R.string.preference_mqtt_port_invalid),
            edit.findViewById<TextView>(R.id.will_broker_warning)?.text
        )
        assertNull(settings.activeWill)
        assertEquals("offline", settings.willMessage)
    }

    @Test
    fun testReopeningPreferencesCannotApproveARecreatedDefaultPort() {
        save("game", "offline")
        PreferenceManager.getDefaultSharedPreferences(activity).edit().remove(SettingsFragment.MQTT_PORT).commit()
        assertNull(settings.activeWill)
        reopenPreferences()
        assertNull(settings.activeWill)
        assertEquals(activity.getString(R.string.mqtt_will_paused), row.summary)
        openDialog().press(AlertDialog.BUTTON_POSITIVE)
        assertEquals("offline", settings.activeWill?.message)
    }

    @Test
    fun testWrongBrokerPreferenceTypeKeepsWillPausedAndEditable() {
        save("game", "offline")
        PreferenceManager.getDefaultSharedPreferences(activity).edit().putString(SettingsFragment.MQTT_TLS, "no").commit()
        assertNull(settings.activeWill)
        reopenPreferences()
        assertNull(settings.activeWill)
        assertEquals("offline", openDialog().message.text.toString())
    }

    private fun reopenPreferences() {
        activity.fragmentManager.beginTransaction().remove(fragment).commitNow()
        fragment = MqttSettingsFragment()
        activity.fragmentManager.beginTransaction().add(android.R.id.content, fragment).commitNow()
        idle()
    }

    @Test
    fun testLeavingSettingsDiscardsAnUnconfirmedEdit() {
        save("game", "old")
        val edit = openDialog()
        edit.message.setText("new")
        activity.fragmentManager.beginTransaction().remove(fragment).commitNow()
        idle()
        assertFalse(edit.isShowing)
        assertEquals("old", settings.activeWill?.message)
    }

    private fun clickPreference(key: String) {
        val screen = fragment.preferenceScreen
        val adapter = screen.rootAdapter
        val position = (0 until adapter.count).first { adapter.getItem(it) === fragment.findPreference(key) }
        screen.onItemClick(null, null, position, adapter.getItemId(position))
        idle()
    }

    private fun save(topic: String, message: String) {
        val dialog = openDialog()
        dialog.topic.setText(topic)
        dialog.message.setText(message)
        dialog.press(AlertDialog.BUTTON_POSITIVE)
        assertFalse(dialog.isShowing)
    }

    private fun openDialog(): AlertDialog {
        clickPreference(row.key)
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    private val AlertDialog.topic get() = checkNotNull(findViewById<EditText>(R.id.will_topic))
    private val AlertDialog.message get() = checkNotNull(findViewById<EditText>(R.id.will_message))
    private val AlertDialog.broker get() = findViewById<TextView>(R.id.will_broker)?.text.toString()

    private fun AlertDialog.press(button: Int) {
        getButton(button).performClick()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
