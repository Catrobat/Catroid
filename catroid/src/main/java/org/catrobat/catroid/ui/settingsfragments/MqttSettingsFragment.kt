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

package org.catrobat.catroid.ui.settingsfragments

import android.content.SharedPreferences
import android.os.Bundle
import android.preference.CheckBoxPreference
import android.preference.EditTextPreference
import android.preference.Preference
import android.preference.PreferenceCategory
import android.preference.PreferenceFragment
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import org.catrobat.catroid.R
import org.catrobat.catroid.databinding.DialogMqttWillBinding
import org.catrobat.catroid.devices.mqtt.MqttBroker
import org.catrobat.catroid.devices.mqtt.MqttLastWill
import org.catrobat.catroid.devices.mqtt.MqttSettings
import org.catrobat.catroid.ui.recyclerview.repository.MqttPasswordRepository
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.MQTT_CONNECTION_SETTINGS_CATEGORY
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.MQTT_CLIENT_ID
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.MQTT_HOST
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.MQTT_PASSWORD
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.MQTT_PORT
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.MQTT_USERNAME
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.SETTINGS_SHOW_MQTT_BRICKS
import org.koin.android.ext.android.inject

class MqttSettingsFragment : PreferenceFragment() {

    private val mqttPasswordRepository: MqttPasswordRepository by inject()
    private var willDialog: AlertDialog? = null
    private val brokerListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            MQTT_HOST, MQTT_PORT, SettingsFragment.MQTT_TLS, SETTINGS_SHOW_MQTT_BRICKS -> updateWillSummary()
        }
    }

    @Suppress("DEPRECATION")
    override fun onResume() {
        super.onResume()
        (activity as AppCompatActivity).supportActionBar?.title = preferenceScreen.title
        preferenceScreen.sharedPreferences.registerOnSharedPreferenceChangeListener(brokerListener)
        updateWillSummary()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onPause() {
        preferenceScreen.sharedPreferences.unregisterOnSharedPreferenceChangeListener(brokerListener)
        super.onPause()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onDestroyView() {
        willDialog?.dismiss()
        willDialog = null
        super.onDestroyView()
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)
        SettingsFragment.setToChosenLanguage(activity)
        @Suppress("DEPRECATION")
        MqttSettings(activity).prepareForPreferenceInflation()
        addPreferencesFromResource(R.xml.mqtt_preferences)

        val mqttCheckBoxPreference = findPreference(SETTINGS_SHOW_MQTT_BRICKS) as CheckBoxPreference
        val mqttConnectionSettings = findPreference(MQTT_CONNECTION_SETTINGS_CATEGORY) as PreferenceCategory
        mqttConnectionSettings.isEnabled = mqttCheckBoxPreference.isChecked

        mqttCheckBoxPreference.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, isChecked ->
            mqttConnectionSettings.isEnabled = isChecked as Boolean
            true
        }

        val hostPreference = findPreference(MQTT_HOST) as EditTextPreference
        hostPreference.summary = hostPreference.text
        hostPreference.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, newValue ->
            if (!isValidHost(newValue.toString())) {
                Toast.makeText(activity, R.string.preference_mqtt_host_invalid, Toast.LENGTH_SHORT).show()
                return@OnPreferenceChangeListener false
            }
            hostPreference.summary = newValue.toString()
            true
        }

        bindSummaryToValue(findPreference(MQTT_USERNAME) as EditTextPreference)
        bindSummaryToValue(findPreference(MQTT_CLIENT_ID) as EditTextPreference)
        bindWillPreference()

        val portPreference = findPreference(MQTT_PORT) as EditTextPreference
        portPreference.summary = portPreference.text
        portPreference.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, newValue ->
            if (!isValidPort(newValue.toString())) {
                Toast.makeText(activity, R.string.preference_mqtt_port_invalid, Toast.LENGTH_SHORT).show()
                return@OnPreferenceChangeListener false
            }
            portPreference.summary = newValue.toString()
            true
        }

        val passwordPreference = findPreference(MQTT_PASSWORD) as EditTextPreference
        passwordPreference.isPersistent = false
        passwordPreference.text = mqttPasswordRepository.getPassword()
        passwordPreference.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, newValue ->
            mqttPasswordRepository.setPassword(newValue.toString())
            true
        }
    }

    @Suppress("DEPRECATION")
    private fun bindWillPreference() {
        findPreference(WILL_KEY).setOnPreferenceClickListener {
            showWillDialog()
            true
        }
    }

    @Suppress("DEPRECATION")
    private fun updateWillSummary() {
        val settings = MqttSettings(activity ?: return)
        val summary = when {
            !settings.hasWill -> R.string.preference_description_mqtt_will
            settings.activeWill != null -> R.string.mqtt_will_active
            else -> R.string.mqtt_will_paused
        }
        findPreference(WILL_KEY).setSummary(summary)
    }

    @Suppress("DEPRECATION")
    private fun showWillDialog() {
        val context = activity ?: return
        val settings = MqttSettings(context)
        val binding = DialogMqttWillBinding.inflate(context.layoutInflater)
        var broker = settings.broker
        binding.willBroker.text = broker.uri
        // Android caps single-line fields at 5,000 characters. Validate the full topic in UTF-8 bytes.
        binding.willTopic.filters = emptyArray()
        binding.willTopic.setText(settings.willTopic)
        binding.willMessage.setText(settings.willMessage)

        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.preference_title_mqtt_will)
            .setView(binding.root)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .apply {
                if (settings.hasWill) {
                    setNeutralButton(R.string.mqtt_will_clear) { _, _ ->
                        settings.clearWill()
                        updateWillSummary()
                    }
                }
            }
            .setOnDismissListener { willDialog = null }
            .show()
        willDialog = dialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val current = MqttSettings(context)
            if (current.broker != broker || !current.canSaveWill) {
                broker = current.broker
                binding.willBroker.text = broker.uri
                binding.willBrokerWarning.setText(
                    when {
                        !current.hasValidPort -> R.string.preference_mqtt_port_invalid
                        !MqttBroker.isValidHost(broker.host) -> R.string.preference_mqtt_host_invalid
                        else -> R.string.mqtt_will_paused
                    }
                )
                binding.willBrokerWarning.isVisible = true
                return@setOnClickListener
            }
            val topic = binding.willTopic.text.toString()
            val message = binding.willMessage.text.toString()
            if (current.saveWill(MqttLastWill(broker, topic, message))) {
                updateWillSummary()
                dialog.dismiss()
            } else {
                binding.willTopicInput.error = if (MqttLastWill.isValidTopic(topic)) {
                    null
                } else {
                    context.getString(R.string.mqtt_will_invalid_topic)
                }
                binding.willMessageInput.error = if (MqttLastWill.isValidMessage(message)) {
                    null
                } else {
                    context.getString(R.string.mqtt_will_invalid_message)
                }
            }
        }
    }

    private fun bindSummaryToValue(preference: EditTextPreference) {
        preference.summary = preference.text
        preference.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { pref, newValue ->
            (pref as EditTextPreference).summary = newValue.toString()
            true
        }
    }

    companion object {
        private const val WILL_KEY = "setting_mqtt_will"

        @JvmField val TAG: String = MqttSettingsFragment::class.java.simpleName

        @VisibleForTesting
        @JvmStatic
        fun isValidPort(value: String): Boolean {
            val port = value.toIntOrNull() ?: return false
            return MqttBroker.isValidPort(port)
        }

        /**
         * Rejects anything the Paho client cannot turn into a broker URI.
         *
         * The address is pasted in by hand, and a scheme or a path in it makes the
         * MqttClient constructor throw IllegalArgumentException rather than an
         * MqttException, which would otherwise reach the user as a crash instead of
         * a failed connection.
         */
        @VisibleForTesting
        @JvmStatic
        fun isValidHost(value: String) = MqttBroker.isValidHost(value)
    }
}
