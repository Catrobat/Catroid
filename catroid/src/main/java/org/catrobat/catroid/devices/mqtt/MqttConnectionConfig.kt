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
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment

data class MqttConnectionConfig @JvmOverloads constructor(
    val host: String,
    val port: Int,
    val clientId: String,
    val username: String,
    val password: String,
    val useTls: Boolean,
    val lastWill: MqttWillSource? = null
) {
    internal val broker get() = MqttBroker(host, port, useTls)

    override fun toString() = "MqttConnectionConfig(broker=$broker)"

    companion object {
        fun fromContext(context: Context): MqttConnectionConfig {
            val broker = MqttSettings(context).broker
            val appContext = context.applicationContext
            return MqttConnectionConfig(
                host = broker.host,
                port = broker.port,
                clientId = SettingsFragment.getMqttClientId(context).trim(),
                username = SettingsFragment.getMqttUsername(context),
                password = SettingsFragment.getMqttPassword(),
                useTls = broker.useTls,
                // Recheck approval for the original broker on every CONNECT, including retries.
                lastWill = MqttWillSource { MqttSettings(appContext).activeWill?.takeIf { it.broker == broker } }
            )
        }
    }
}
