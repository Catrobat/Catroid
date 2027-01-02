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
import android.util.Log
import org.catrobat.catroid.BuildConfig
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class MqttManager(
    private val clientFactory: MqttClientFactory = DefaultMqttClientFactory,
    private val publishExecutor: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "MqttPublish").apply { isDaemon = true }
    },
    private val teardownExecutor: Executor = Executor { runnable ->
        Thread(runnable, "MqttDisconnect").apply { isDaemon = true }.start()
    }
) {

    @Volatile
    private var mqttClient: MqttClientInterface? = null

    // Different addresses or listeners can share a broker's client IDs. A connection
    // carrying a Will reserves its ID across endpoints until its local cleanup finishes.
    private data class ClientKey(val id: String, val endpoint: String? = null)

    private var activeClientKey: ClientKey? = null
    private val pendingTeardowns = ConcurrentHashMap<ClientKey, FutureTask<Unit>>()

    // Cleared by disconnect() so a connect still in flight cannot revive a stage
    // the user has already left.
    @Volatile
    private var sessionOpen = true

    // Bumped by disconnect(). Work started in an earlier session (a queued publish, a
    // subscribe waiting on the broker) checks it under sessionLock before touching
    // shared state, so it cannot leak into the next project. Never held across network I/O.
    private val sessionLock = Any()
    private var sessionGeneration = 0

    private val subscriptions = ConcurrentHashMap<String, Int>()

    // Survives dropped connections, unlike subscriptions, so a failed reconnect
    // still knows what to restore.
    private val desiredSubscriptions = ConcurrentHashMap<String, Int>()

    internal val activeSubscriptions: Set<String> get() = subscriptions.keys.toSet()

    private val incomingMessages = MqttMessageQueue()

    private val outgoingMessages = MqttPublishQueue()

    private var lastConfig: MqttConnectionConfig? = null
    private var reconnectAttempt = 0

    private val reconnectExecutor: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "MqttReconnect").apply { isDaemon = true }
        }

    internal val pendingMessageCount: Int get() = incomingMessages.size

    internal val pendingPublishCount: Int get() = outgoingMessages.size

    // Must run on the render thread: this is where scripts and variables are touched.
    fun dispatchPendingMessages() {
        incomingMessages.drain().forEach { dispatchMessage(it.topic, it.payload) }
    }

    private val listeners = ConcurrentHashMap<String, CopyOnWriteArraySet<MqttListener>>()

    private val wildcardFilters = CopyOnWriteArraySet<String>()

    internal val registeredTopics: Set<String> get() = listeners.keys.toSet()

    fun register(topic: String, listener: MqttListener) {
        if (topic.isBlank()) {
            Log.e(TAG, "Cannot register listener: topic is blank")
            return
        }
        val added = listeners.computeIfAbsent(topic) { CopyOnWriteArraySet() }.add(listener)
        if (MqttTopicMatcher.containsWildcard(topic)) {
            wildcardFilters.add(topic)
        }
        if (added) {
            Log.d(TAG, "Listener registered for '$topic'")
        }
    }

    fun unregister(topic: String, listener: MqttListener) {
        val topicListeners = listeners[topic] ?: return
        if (topicListeners.remove(listener)) {
            Log.d(TAG, "Listener unregistered from '$topic'")
        }
        if (topicListeners.isEmpty()) {
            listeners.remove(topic, topicListeners)
            wildcardFilters.remove(topic)
        }
    }

    internal fun dispatchMessage(topic: String, payload: String) {
        var delivered = false
        listeners[topic]?.forEach { listener ->
            notifyListener(listener, topic, payload)
            delivered = true
        }
        wildcardFilters.forEach { filter ->
            if (MqttTopicMatcher.matches(filter, topic)) {
                listeners[filter]?.forEach { listener ->
                    notifyListener(listener, topic, payload)
                    delivered = true
                }
            }
        }
        if (!delivered) {
            Log.d(TAG, "No listener registered for '$topic', ignoring message")
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun notifyListener(listener: MqttListener, topic: String, payload: String) {
        try {
            listener.onMessageReceived(topic, payload)
        } catch (e: Exception) {
            Log.e(TAG, "Listener failed handling message on '$topic'", e)
        }
    }

    val isConnected: Boolean
        get() = mqttClient?.isConnected == true

    companion object {
        private val TAG = MqttManager::class.java.simpleName
        private const val CONNECTION_TIMEOUT = 5
        private const val MIN_QOS = 0
        private const val MAX_QOS = 2
        const val DEFAULT_QOS = 0
        private const val MULTI_LEVEL_WILDCARD = '#'
        private const val SINGLE_LEVEL_WILDCARD = '+'
        private const val INITIAL_BACKOFF_MILLIS = 1000L
        private const val MAX_BACKOFF_MILLIS = 60_000L
        private const val MAX_BACKOFF_EXPONENT = 6
        private const val MAX_RECONNECT_ATTEMPTS = 10
    }

    fun connectFromContext(context: Context) = currentSession().connect(MqttConnectionConfig.fromContext(context))

    fun connect(config: MqttConnectionConfig) = currentSession().connect(config)

    // Capture ownership before starting the stage worker. The worker may start after
    // this stage has already been replaced, even if both projects use the same client ID.
    fun currentSession() = Session(currentGeneration())

    inner class Session internal constructor(internal val generation: Int) {
        val isCurrent get() = generation == currentGeneration()

        fun connect(config: MqttConnectionConfig): Boolean {
            if (!inSession(generation) { sessionOpen = true }) return false
            return establishConnection(config, generation)
        }

        fun disconnect(transport: MqttMultiplayerTransport) = retireSession(generation, transport)

        internal fun ifCurrent(block: () -> Unit) = inSession(generation, block)

        internal fun subscribe(config: MqttConnectionConfig, topic: String, qos: Int = DEFAULT_QOS): Boolean =
            subscribeInSession(config, topic, qos, generation)

        internal fun register(topic: String, listener: MqttListener): Boolean =
            ifCurrent { this@MqttManager.register(topic, listener) }
    }

    internal fun establishConnection(
        config: MqttConnectionConfig,
        generation: Int = currentGeneration()
    ): Boolean {
        if (generation != currentGeneration() || !sessionOpen) return false
        if (isConnected) return true
        if (config.host.isBlank()) {
            Log.e(TAG, "Cannot connect: host is blank")
            return false
        }
        // A broker can evict the old socket and publish its Will on client ID reuse.
        // Wait outside both locks so a different stage can still connect.
        if (!awaitTeardowns(config)) return false
        return synchronized(this) {
            val stale = synchronized(sessionLock) {
                if (generation != sessionGeneration) return false
                if (isConnected) return true
                val previous = mqttClient
                mqttClient = null
                activeClientKey = null
                subscriptions.clear()
                previous
            }
            closeQuietly(stale)
            tryConnect(config, generation)
        }
    }

    private fun tryConnect(config: MqttConnectionConfig, generation: Int): Boolean {
        val brokerUrl = buildServerUri(config.host, config.port, config.useTls)
        val resolvedClientId = config.clientId.ifBlank { MqttClient.generateClientId() }
        var pending: MqttClientInterface? = null
        return try {
            val client = clientFactory.create(brokerUrl, resolvedClientId)
            pending = client
            client.setCallback(callback(client, generation))
            val options = connectionOptionsFor(config)
            if (generation != currentGeneration()) return false
            client.connect(options)
            val topics = synchronized(sessionLock) {
                if (generation != sessionGeneration || !client.isConnected) return false
                mqttClient = client
                val endpoint = if (options.willMessage == null) brokerUrl.lowercase() else null
                activeClientKey = ClientKey(resolvedClientId, endpoint)
                pending = null
                lastConfig = config
                reconnectAttempt = 0
                desiredSubscriptions.toMap()
            }
            Log.d(TAG, "Connected to $brokerUrl")
            restoreSubscriptions(client, generation, topics)
            flushOutgoingMessages(client, generation)
            generation == currentGeneration()
        } catch (e: MqttException) {
            Log.e(TAG, "Failed to connect to ${config.host}:${config.port}", e)
            false
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Broker address '${config.host}:${config.port}' is not usable", e)
            false
        } finally {
            // The worker owns this client until the broker accepts it and the stage
            // takes ownership. Only the worker can retire a late acknowledgement.
            pending?.let { client ->
                if (client.isConnected) disconnectAndClose(client) else closeQuietly(client)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun closeQuietly(client: MqttClientInterface?) {
        try {
            client?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to close client", e)
        }
    }

    // Publishing never initiates a connection. Keep the existing entry points without
    // loading credentials or encoding a Will on the render thread for every message.
    @Suppress("UNUSED_PARAMETER")
    fun publishFromContext(
        context: Context,
        topic: String,
        payload: String,
        qos: Int = DEFAULT_QOS,
        retained: Boolean = false
    ) = publishMessage(topic, payload, qos, retained)

    @Suppress("UNUSED_PARAMETER")
    fun publish(
        config: MqttConnectionConfig,
        topic: String,
        payload: String,
        qos: Int = DEFAULT_QOS,
        retained: Boolean = false
    ) = publishMessage(topic, payload, qos, retained)

    internal fun publishMessage(
        topic: String,
        payload: String,
        qos: Int = DEFAULT_QOS,
        retained: Boolean = false
    ): Boolean {
        if (topic.isBlank()) {
            Log.e(TAG, "Cannot publish: topic is blank")
            return false
        }
        if (!MqttTopicMatcher.isValidTopicName(topic)) {
            Log.e(TAG, "Cannot publish: '$topic' is not a valid topic name")
            return false
        }
        if (qos !in MIN_QOS..MAX_QOS) {
            Log.e(TAG, "Cannot publish: invalid QoS value $qos")
            return false
        }
        if (!sessionOpen) {
            Log.d(TAG, "Stage session ended, dropping message for '$topic'")
            return false
        }
        val pending = PendingPublish(topic, payload, qos, retained)
        val generation = currentGeneration()
        val client = mqttClient
        if (!isConnected || client == null) {
            Log.w(TAG, "Broker unreachable, queueing message for '$topic'")
            inSession(generation) { outgoingMessages.enqueue(pending) }
            return true
        }
        // Off the caller's thread: a QoS 1 or 2 publish waits for the broker, and the
        // publish brick runs on the render thread.
        publishExecutor.execute { sendOrQueue(client, pending, generation) }
        return true
    }

    private fun sendOrQueue(client: MqttClientInterface, pending: PendingPublish, generation: Int) {
        if (currentGeneration() != generation) {
            Log.d(TAG, "Stage session ended, dropping message for '${pending.topic}'")
            return
        }
        try {
            client.publish(pending.topic, pending.payloadBytes(), pending.qos, pending.retained)
            Log.d(TAG, "Published message to '${pending.topic}'")
        } catch (e: MqttException) {
            Log.e(TAG, "Failed to publish to '${pending.topic}', queueing for retry", e)
            inSession(generation) { outgoingMessages.enqueue(pending) }
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Broker rejected the topic '${pending.topic}', dropping message", e)
        }
    }

    private fun restoreSubscriptions(client: MqttClientInterface, generation: Int, topics: Map<String, Int>) {
        if (topics.isEmpty()) {
            return
        }
        Log.d(TAG, "Restoring ${topics.size} subscription(s)")
        topics.forEach { (topic, qos) ->
            if (generation != currentGeneration()) return
            try {
                client.subscribe(topic, qos)
                inSession(generation) { subscriptions[topic] = qos }
            } catch (e: MqttException) {
                Log.e(TAG, "Failed to restore subscription '$topic'", e)
            }
        }
    }

    private fun flushOutgoingMessages(client: MqttClientInterface, generation: Int) {
        val pending = synchronized(sessionLock) {
            if (generation != sessionGeneration || outgoingMessages.isEmpty()) return
            outgoingMessages.drain()
        }
        Log.d(TAG, "Flushing ${pending.size} queued message(s)")
        pending.forEachIndexed { index, message ->
            if (generation != currentGeneration()) return
            try {
                client.publish(message.topic, message.payloadBytes(), message.qos, message.retained)
            } catch (e: MqttException) {
                Log.e(TAG, "Flush interrupted at '${message.topic}', requeueing remainder", e)
                inSession(generation) { outgoingMessages.requeueAll(pending.drop(index)) }
                return
            }
        }
    }

    fun subscribeFromContext(context: Context, topic: String, qos: Int = DEFAULT_QOS) =
        currentSession().subscribe(MqttConnectionConfig.fromContext(context), topic, qos)

    fun subscribe(config: MqttConnectionConfig, topic: String, qos: Int = DEFAULT_QOS) =
        subscribeInSession(config, topic, qos, currentGeneration())

    private fun subscribeInSession(config: MqttConnectionConfig, topic: String, qos: Int, generation: Int): Boolean {
        if (generation != currentGeneration()) return false
        if (topic.isBlank()) {
            Log.e(TAG, "Cannot subscribe: topic is blank")
            return false
        }
        if (!MqttTopicMatcher.isValidFilter(topic)) {
            Log.e(TAG, "Cannot subscribe: '$topic' is not a valid topic filter")
            return false
        }
        if (qos !in MIN_QOS..MAX_QOS) {
            Log.e(TAG, "Cannot subscribe: invalid QoS value $qos")
            return false
        }
        subscriptions[topic]?.takeIf { isConnected }?.let { existingQos ->
            if (existingQos >= qos) {
                Log.d(TAG, "Already subscribed to '$topic' with QoS $existingQos, ignoring duplicate")
                return true
            }
            Log.d(TAG, "Upgrading '$topic' from QoS $existingQos to $qos")
        }
        if (!isConnected && !establishConnection(config, generation)) {
            Log.e(TAG, "Cannot subscribe: connection failed")
            return false
        }
        val client = mqttClient ?: run {
            Log.e(TAG, "Cannot subscribe: client is null")
            return false
        }
        if (generation != currentGeneration()) return false
        return try {
            client.subscribe(topic, qos)
            val recorded = inSession(generation) {
                subscriptions[topic] = qos
                desiredSubscriptions[topic] = qos
            }
            Log.d(TAG, "Subscribed to '$topic' with QoS $qos, recorded=$recorded")
            recorded
        } catch (e: MqttException) {
            Log.e(TAG, "Failed to subscribe to '$topic'", e)
            false
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Broker rejected the topic filter '$topic'", e)
            false
        }
    }

    fun unsubscribe(topic: String): Boolean {
        if (topic.isBlank()) {
            Log.e(TAG, "Cannot unsubscribe: topic is blank")
            return false
        }
        if (!subscriptions.containsKey(topic)) {
            Log.d(TAG, "Not subscribed to '$topic', ignoring")
            return true
        }
        val client = mqttClient ?: run {
            Log.e(TAG, "Cannot unsubscribe: client is null")
            return false
        }
        return try {
            client.unsubscribe(topic)
            desiredSubscriptions.remove(topic)
            val qos = subscriptions.remove(topic)
            Log.d(TAG, "Unsubscribed from '$topic' (was QoS $qos)")
            true
        } catch (e: MqttException) {
            Log.e(TAG, "Failed to unsubscribe from '$topic'", e)
            false
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Broker rejected the topic filter '$topic'", e)
            false
        }
    }

    fun disconnect() = retireSession(null, null)

    private fun retireSession(expectedGeneration: Int?, transport: MqttMultiplayerTransport?) {
        val teardown = synchronized(sessionLock) {
            // Stage exit can race the next stage's connection and room registration.
            if (expectedGeneration != null && expectedGeneration != sessionGeneration) return
            transport?.stop()
            sessionOpen = false
            sessionGeneration++
            val key = activeClientKey
            activeClientKey = null
            lastConfig = null
            reconnectAttempt = 0
            listeners.clear()
            wildcardFilters.clear()
            subscriptions.clear()
            desiredSubscriptions.clear()
            outgoingMessages.clear()
            incomingMessages.clear()
            val client = mqttClient ?: return
            mqttClient = null
            val task = object : FutureTask<Unit>({ disconnectAndClose(client) }) {
                override fun done() {
                    if (key != null) pendingTeardowns.remove(key, this)
                }
            }
            if (key != null) pendingTeardowns[key] = task
            task
        }
        teardownExecutor.execute(teardown)
    }

    private fun awaitTeardowns(config: MqttConnectionConfig): Boolean {
        if (config.clientId.isBlank()) return true
        val pending = listOfNotNull(
            pendingTeardowns[ClientKey(config.clientId)],
            pendingTeardowns[ClientKey(config.clientId, config.broker.uri.lowercase())]
        )
        if (pending.isEmpty()) return true
        // Start queued tasks once and share one deadline, even when returning to an earlier endpoint.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(CONNECTION_TIMEOUT.toLong())
        pending.forEach { CompletableFuture.runAsync(it) }
        return try {
            pending.forEach { it.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) }
            true
        } catch (e: TimeoutException) {
            Log.w(TAG, "Previous MQTT client is still disconnecting", e)
            false
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (e: ExecutionException) {
            Log.w(TAG, "Previous MQTT client failed to disconnect", e.cause)
            false
        }
    }

    private fun disconnectAndClose(client: MqttClientInterface) {
        try {
            client.disconnect()
        } catch (e: MqttException) {
            Log.e(TAG, "Error during disconnect", e)
        } finally {
            closeQuietly(client)
        }
    }

    private fun currentGeneration() = synchronized(sessionLock) { sessionGeneration }

    private inline fun inSession(generation: Int, block: () -> Unit): Boolean =
        synchronized(sessionLock) {
            (generation == sessionGeneration).also { current -> if (current) block() }
        }

    private fun PendingPublish.payloadBytes() = payload.toByteArray(Charsets.UTF_8)

    internal fun buildServerUri(host: String, port: Int, useTls: Boolean) =
        MqttBroker(host, port, useTls).uri

    private fun connectionOptionsFor(config: MqttConnectionConfig): MqttConnectOptions {
        val options = buildConnectOptions(config.username, config.password)
        val will = config.lastWill?.current()
        if (BuildConfig.FEATURE_MQTT_ENABLED && will != null && will.isValidFor(config.broker)) {
            options.setWill(will.topic, will.message.toByteArray(Charsets.UTF_8), DEFAULT_QOS, false)
        }
        return options
    }

    internal fun buildConnectOptions(username: String, password: String) = MqttConnectOptions().apply {
        isCleanSession = true
        connectionTimeout = CONNECTION_TIMEOUT
        if (username.isNotBlank()) {
            this.userName = username
            this.password = password.toCharArray()
        }
    }

    internal fun backoffDelayMillis(attempt: Int): Long {
        val exponent = attempt.coerceAtLeast(0).coerceAtMost(MAX_BACKOFF_EXPONENT)
        val delay = INITIAL_BACKOFF_MILLIS shl exponent
        return delay.coerceAtMost(MAX_BACKOFF_MILLIS)
    }

    internal fun reconnectNow(): Boolean = reconnectSession(currentGeneration())

    private fun reconnectSession(generation: Int): Boolean {
        val config = synchronized(sessionLock) {
            if (generation != sessionGeneration) return false
            lastConfig ?: return false
        }
        return establishConnection(config, generation)
    }

    private fun scheduleReconnect(generation: Int) {
        val attempt = synchronized(sessionLock) {
            if (generation != sessionGeneration) return
            reconnectAttempt++
        }
        if (attempt >= MAX_RECONNECT_ATTEMPTS) {
            Log.e(TAG, "Giving up reconnecting after $attempt attempts")
            return
        }
        val delay = backoffDelayMillis(attempt)
        Log.d(TAG, "Scheduling reconnect attempt ${attempt + 1} in ${delay}ms")
        reconnectExecutor.schedule({
            if (generation == currentGeneration() && !isConnected && !reconnectSession(generation)) {
                scheduleReconnect(generation)
            }
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun callback(client: MqttClientInterface, generation: Int) = object : MqttCallback {
        override fun connectionLost(cause: Throwable?) {
            synchronized(sessionLock) {
                if (mqttClient !== client || generation != sessionGeneration) return
                // Clean session: desiredSubscriptions still knows what to restore.
                subscriptions.clear()
            }
            Log.e(TAG, "Connection lost: ${cause?.message}")
            scheduleReconnect(generation)
        }
        override fun messageArrived(topic: String, message: MqttMessage) {
            val received = ReceivedMqttMessage(topic, String(message.payload, Charsets.UTF_8))
            inSession(generation) {
                if (mqttClient === client) incomingMessages.enqueue(received)
            }
        }
        override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
    }
}
