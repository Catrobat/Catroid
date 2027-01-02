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

data class MqttBroker(val host: String, val port: Int, val useTls: Boolean) {
    val isValid: Boolean get() = isValidHost(host) && isValidPort(port)
    val uri: String get() = if (useTls) "ssl://$host:$port" else "tcp://$host:$port"

    companion object {
        private const val MAX_PORT = 65_535

        fun isValidPort(port: Int) = port in 1..MAX_PORT

        fun isValidHost(value: String): Boolean {
            val host = value.trim()
            return host.isNotEmpty() &&
                host.none { it.isWhitespace() } &&
                !host.contains("://") &&
                !host.contains('/')
        }
    }
}

fun interface MqttWillSource {
    fun current(): MqttLastWill?
}

// Keep the approved destination with the message, even when a caller copies the connection config.
class MqttLastWill(val broker: MqttBroker, val topic: String, val message: String) : MqttWillSource {

    override fun current() = this

    fun isValidFor(destination: MqttBroker): Boolean =
        broker == destination && broker.isValid && isValidTopic(topic) && isValidMessage(message)

    companion object {
        private const val MAX_MESSAGE_BYTES = 65_535

        // Paho 1.2.5 accepts more in setWill than its CONNECT string encoder can write.
        // The message is a byte array and does not have those character restrictions.
        fun isValidTopic(topic: String): Boolean =
            topic.isNotBlank() && MqttTopicMatcher.isValidTopicName(topic) &&
                topic.none { it.isISOControl() || it.isSurrogate() || it >= '\uFDD0' }

        fun isValidMessage(message: String): Boolean =
            message.length <= MAX_MESSAGE_BYTES &&
                message.toByteArray(Charsets.UTF_8).size <= MAX_MESSAGE_BYTES &&
                Charsets.UTF_8.newEncoder().canEncode(message)
    }
}
