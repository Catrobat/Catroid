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

package org.catrobat.catroid.devices.mqtt

import android.content.Context
import androidx.core.content.edit
import org.catrobat.catroid.BuildConfig
import org.catrobat.catroid.R
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment

/** One snapshot for the broker displayed in settings and the Will approved for that broker. */
internal class MqttSettings(context: Context) {

    // Use the same default store as Catroid's platform PreferenceFragment.
    @Suppress("DEPRECATION")
    private val preferences = android.preference.PreferenceManager.getDefaultSharedPreferences(context)
    private val values = preferences.all
    private val host = (values[SettingsFragment.MQTT_HOST] as? String)?.trim()
    private val port = (values[SettingsFragment.MQTT_PORT] as? String)?.toIntOrNull()
    private val tls = values[SettingsFragment.MQTT_TLS] as? Boolean

    // A fallback can still be used for a normal connection, but cannot authorize a Will.
    val broker = MqttBroker(host ?: context.getString(R.string.default_mqtt_host), port ?: DEFAULT_PORT, tls ?: false)
    val enabled = BuildConfig.FEATURE_MQTT_ENABLED && values[SettingsFragment.SETTINGS_SHOW_MQTT_BRICKS] == true
    val hasValidPort = port != null && MqttBroker.isValidPort(port)
    val canSaveWill = enabled && host != null && hasValidPort && tls != null && broker.isValid
    val willTopic = values[WILL_TOPIC] as? String
    val willMessage = values[WILL_MESSAGE] as? String
    val hasWill = WILL_KEYS.any(values::containsKey)

    // Android writes XML defaults for missing preferences and throws on wrong types.
    // A recreated default must not silently reauthorize a previously saved Will.
    fun prepareForPreferenceInflation() {
        val hasPortString = values[SettingsFragment.MQTT_PORT] is String
        if (host != null && hasPortString && tls != null) return
        preferences.edit {
            if (host == null) remove(SettingsFragment.MQTT_HOST)
            if (!hasPortString) remove(SettingsFragment.MQTT_PORT)
            if (tls == null) remove(SettingsFragment.MQTT_TLS)
            if (hasWill) remove(WILL_HOST)
        }
    }

    val activeWill: MqttLastWill?
        get() {
            if (!canSaveWill) return null
            val savedBroker = MqttBroker(
                values[WILL_HOST] as? String ?: return null,
                values[WILL_PORT] as? Int ?: return null,
                values[WILL_TLS] as? Boolean ?: return null
            )
            // An explicit empty message is valid. A missing key means a damaged record.
            return MqttLastWill(savedBroker, willTopic ?: return null, willMessage ?: return null)
                .takeIf { it.isValidFor(broker) }
        }

    fun saveWill(will: MqttLastWill): Boolean {
        if (!canSaveWill || !will.isValidFor(broker)) return false
        preferences.edit {
            putString(WILL_TOPIC, will.topic)
            putString(WILL_MESSAGE, will.message)
            putString(WILL_HOST, broker.host)
            putInt(WILL_PORT, broker.port)
            putBoolean(WILL_TLS, broker.useTls)
        }
        return true
    }

    fun clearWill() = preferences.edit { WILL_KEYS.forEach { remove(it) } }

    companion object {
        private const val DEFAULT_PORT = 1883
        private const val WILL_TOPIC = "setting_mqtt_will_topic"
        private const val WILL_MESSAGE = "setting_mqtt_will_message"
        private const val WILL_HOST = "setting_mqtt_will_host"
        private const val WILL_PORT = "setting_mqtt_will_port"
        private const val WILL_TLS = "setting_mqtt_will_tls"
        private val WILL_KEYS = listOf(WILL_TOPIC, WILL_MESSAGE, WILL_HOST, WILL_PORT, WILL_TLS)
    }
}
