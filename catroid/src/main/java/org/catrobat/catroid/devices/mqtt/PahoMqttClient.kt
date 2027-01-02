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
import java.io.FilterOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.SocketFactory
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.internal.NetworkModule
import org.eclipse.paho.client.mqttv3.internal.security.SSLSocketFactoryFactory
import org.eclipse.paho.client.mqttv3.internal.wire.MqttDisconnect
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence

class PahoMqttClient(brokerUrl: String, clientId: String) : MqttClientInterface {
    // Use the same client as Paho's synchronous facade, with access to the MQTT stream.
    private val client = object : MqttAsyncClient(brokerUrl, clientId, MemoryPersistence()) {
        // Paho 1.2.5 can leave its disconnect worker waiting if disconnectForcibly
        // creates a second token. Shut down the socket and complete the original token.
        fun abortDisconnect() = comms.shutdownConnection(null, null)

        override fun createNetworkModules(uri: String, options: MqttConnectOptions): Array<NetworkModule> {
            val modules = super.createNetworkModules(uri, options)
            return Array(modules.size) { ConnectModule(modules[it]) }
        }
    }

    @Volatile
    private var closed = false

    @Volatile
    private var disconnectWaitAborted = false

    @Volatile
    private var openingSocket: Socket? = null

    @Volatile
    private var pendingConnect: CompletableFuture<OutputStream>? = null

    // Paho's first MQTT flush completes CONNECT after any TLS handshake. A TCP
    // connection alone is too early to send DISCONNECT, especially during a partial write.
    private inner class ConnectModule(private val module: NetworkModule) : NetworkModule by module {
        override fun getOutputStream(): OutputStream {
            val sent = CompletableFuture<OutputStream>()
            pendingConnect = sent
            if (closed) throw SocketException("MQTT client closed before CONNECT")
            return object : FilterOutputStream(module.outputStream) {
                override fun write(bytes: ByteArray, offset: Int, length: Int) = out.write(bytes, offset, length)

                override fun flush() {
                    out.flush()
                    if (!sent.isDone) sent.complete(out)
                }
            }
        }
    }

    override val isConnected get() = client.isConnected

    override fun connect(options: MqttConnectOptions) {
        val original = options.socketFactory
        options.socketFactory = guardedFactory(options)
        try {
            client.connect(options).waitForCompletion(MAX_WAIT_MILLIS)
            pendingConnect = null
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
            // Quiescing only drains pending messages. Allow time for the DISCONNECT write too.
            client.disconnect(DISCONNECT_QUIESCE_MILLIS).waitForCompletion(DISCONNECT_TIMEOUT_MILLIS)
            Log.d(TAG, "MQTT DISCONNECT completed locally")
        } catch (e: MqttException) {
            Log.w(TAG, "Forcing local MQTT shutdown. The broker may publish the Last Will", e)
            forceDisconnect(e)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun forceDisconnect(cause: MqttException) {
        val interrupted = cause.cause is InterruptedException
        val timedOut = cause.reasonCode == MqttException.REASON_CODE_CLIENT_TIMEOUT.toInt()
        if (timedOut || interrupted) disconnectWaitAborted = true
        try {
            if (timedOut) {
                client.abortDisconnect()
            } else {
                client.disconnectForcibly(DISCONNECT_QUIESCE_MILLIS, DISCONNECT_QUIESCE_MILLIS)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Forced disconnect failed", e)
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun cancelConnect() {
        // Paho 1.2.5 only dequeues CONNECT before CONNACK, even with
        // disconnectForcibly(..., true). Bound both the wait for CONNECT and the write.
        val disconnect = pendingConnect?.thenAcceptAsync { output ->
            output.write(MqttDisconnect().header)
            output.flush()
        }
        try {
            disconnect?.get(DISCONNECT_QUIESCE_MILLIS, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: ExecutionException) {
            Log.w(TAG, "Failed to send DISCONNECT", e.cause)
        } catch (e: TimeoutException) {
            Log.w(TAG, "Timed out sending DISCONNECT", e)
        } finally {
            disconnect?.cancel(false)
            client.disconnectForcibly(0L, DISCONNECT_QUIESCE_MILLIS, false)
        }
    }

    private fun closePahoClient() {
        // Paho 1.2.5 can complete the token before its disconnect worker exits.
        // After an abort, close() would clear clientState while that worker still needs it.
        if (!disconnectWaitAborted) client.close()
    }

    override fun close() {
        closed = true
        try {
            closePahoClient()
        } catch (e: MqttException) {
            // A timed-out wait does not cancel Paho's CONNECT. It can even finish during cleanup.
            when (e.reasonCode) {
                MqttException.REASON_CODE_CONNECT_IN_PROGRESS.toInt() -> cancelConnect()
                MqttException.REASON_CODE_CLIENT_CONNECTED.toInt() -> disconnect()
                else -> throw e
            }
            closePahoClient()
        } finally {
            pendingConnect = null
            val socket = openingSocket
            openingSocket = null
            socket?.close()
        }
    }

    override fun setCallback(callback: MqttCallback) = client.setCallback(callback)

    override fun publish(topic: String, payload: ByteArray, qos: Int, retained: Boolean) =
        client.publish(topic, payload, qos, retained).waitForCompletion(MAX_WAIT_MILLIS)

    override fun subscribe(topic: String, qos: Int) {
        val token = client.subscribe(topic, qos)
        token.waitForCompletion(MAX_WAIT_MILLIS)
        val failed = MqttException.REASON_CODE_SUBSCRIBE_FAILED.toInt()
        if (token.grantedQos.singleOrNull() == failed) throw MqttException(failed)
    }

    override fun unsubscribe(topic: String) = client.unsubscribe(topic).waitForCompletion(MAX_WAIT_MILLIS)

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
        private const val DISCONNECT_TIMEOUT_MILLIS = 2000L

        private const val MAX_WAIT_MILLIS = 5000L
    }
}
