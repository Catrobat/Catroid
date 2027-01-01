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

import android.util.Log
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import javax.net.SocketFactory
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.internal.security.SSLSocketFactoryFactory
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence

class PahoMqttClient(brokerUrl: String, clientId: String) : MqttClientInterface {
    private val client = MqttClient(brokerUrl, clientId, MemoryPersistence())

    @Volatile
    private var closed = false

    @Volatile
    private var openingSocket: Socket? = null

    init {
        // Paho waits forever by default, so an unacknowledged publish never returns.
        client.timeToWait = MAX_WAIT_MILLIS
    }

    override val isConnected get() = client.isConnected

    override fun connect(options: MqttConnectOptions) {
        val original = options.socketFactory
        options.socketFactory = guardedFactory(options)
        try {
            client.connect(options)
            openingSocket = null
        } finally {
            options.socketFactory = original
        }
    }

    // Paho resolves the host before asking for an unconnected socket. Its worker can
    // still be resolving when close() returns, or be handing the socket to Paho.
    private fun openSocket(factory: SocketFactory): Socket {
        if (closed) throw SocketException("MQTT client closed")
        val socket = factory.createSocket()
        openingSocket = socket
        if (closed) {
            openingSocket = null
            socket.close()
            throw SocketException("MQTT client closed")
        }
        return socket
    }

    private fun guardedFactory(options: MqttConnectOptions): SocketFactory? {
        val factory = options.socketFactory
        // A Paho failover list can mix transports. Catroid uses a single TCP or TLS broker.
        val servers = options.serverURIs
        if (servers != null && servers.size > 1) return factory
        if (factory is SSLSocketFactory) return TlsFactory(factory)
        val scheme = (servers?.firstOrNull() ?: client.serverURI).substringBefore(':').lowercase()
        if (factory == null && (scheme == "ssl" || scheme == "wss")) {
            // Use Paho's TLS defaults and configured ciphers. Paho still verifies the hostname.
            val tls = SSLSocketFactoryFactory()
            options.sslProperties?.let { tls.initialize(it, null) }
            return TlsFactory(tls.createSocketFactory(null), tls.getEnabledCipherSuites(null))
        }
        return TcpFactory(factory ?: SocketFactory.getDefault())
    }

    override fun disconnect() {
        try {
            client.disconnect(DISCONNECT_QUIESCE_MILLIS)
        } catch (e: MqttException) {
            Log.w(TAG, "Graceful disconnect failed, forcing", e)
            forceDisconnect()
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun forceDisconnect() {
        try {
            client.disconnectForcibly(DISCONNECT_QUIESCE_MILLIS, DISCONNECT_QUIESCE_MILLIS)
        } catch (e: Exception) {
            Log.w(TAG, "Forced disconnect failed", e)
        }
    }

    override fun close() {
        closed = true
        try {
            client.close()
        } catch (e: MqttException) {
            // A timed-out wait does not cancel Paho's CONNECT. It can even finish during cleanup.
            when (e.reasonCode) {
                MqttException.REASON_CODE_CONNECT_IN_PROGRESS.toInt() ->
                    client.disconnectForcibly(0L, DISCONNECT_QUIESCE_MILLIS, client.isConnected)
                MqttException.REASON_CODE_CLIENT_CONNECTED.toInt() -> disconnect()
                else -> throw e
            }
            client.close()
        } finally {
            val socket = openingSocket
            openingSocket = null
            socket?.close()
        }
    }

    override fun setCallback(callback: MqttCallback) = client.setCallback(callback)
    override fun publish(topic: String, payload: ByteArray, qos: Int, retained: Boolean) {
        val message = MqttMessage(payload).apply {
            this.qos = qos
            isRetained = retained
        }
        client.publish(topic, message)
    }
    override fun subscribe(topic: String, qos: Int) = client.subscribe(topic, qos)
    override fun unsubscribe(topic: String) = client.unsubscribe(topic)

    // Both Java factory types require these overloads. Paho uses the no-argument one.
    @Suppress("MethodOverloading")
    private inner class TcpFactory(private val delegate: SocketFactory) : SocketFactory() {
        override fun createSocket() = openSocket(delegate)
        override fun createSocket(host: String, port: Int) = delegate.createSocket(host, port)
        override fun createSocket(host: InetAddress, port: Int) = delegate.createSocket(host, port)
        override fun createSocket(host: String, port: Int, local: InetAddress?, localPort: Int) =
            delegate.createSocket(host, port, local, localPort)
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress?, localPort: Int) =
            delegate.createSocket(host, port, local, localPort)
    }

    @Suppress("MethodOverloading")
    private inner class TlsFactory(
        private val delegate: SSLSocketFactory,
        private val ciphers: Array<String>? = null
    ) : SSLSocketFactory() {
        override fun createSocket() = openSocket(delegate).also { socket ->
            if (ciphers != null) (socket as SSLSocket).enabledCipherSuites = ciphers
        }
        override fun getDefaultCipherSuites() = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites() = delegate.supportedCipherSuites
        override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean) =
            delegate.createSocket(socket, host, port, autoClose)
        override fun createSocket(host: String, port: Int) = delegate.createSocket(host, port)
        override fun createSocket(host: InetAddress, port: Int) = delegate.createSocket(host, port)
        override fun createSocket(host: String, port: Int, local: InetAddress?, localPort: Int) =
            delegate.createSocket(host, port, local, localPort)
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress?, localPort: Int) =
            delegate.createSocket(host, port, local, localPort)
    }

    companion object {
        private val TAG = PahoMqttClient::class.java.simpleName
        private const val DISCONNECT_QUIESCE_MILLIS = 1000L

        private const val MAX_WAIT_MILLIS = 5000L
    }
}
