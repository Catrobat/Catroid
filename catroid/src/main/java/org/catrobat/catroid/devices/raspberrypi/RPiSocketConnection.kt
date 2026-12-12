/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2026 The Catrobat Team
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
package org.catrobat.catroid.devices.raspberrypi

import android.util.Log
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.EventWrapper
import org.catrobat.catroid.content.eventids.RaspiEventId
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

class RPiSocketConnection {

    @Volatile
    private var clientSocket: Socket? = null

    @Volatile
    private var receiverSocket: Socket? = null
    private val receiverSocketLock = Any()
    private val commandLock = ReentrantLock()

    private var rpiVersion: String = ""
    private var host: String? = null

    @Volatile
    private var connected = false

    @Volatile
    private var disconnecting = false

    @Volatile
    private var outStream: DataOutputStream? = null

    @Volatile
    private var reader: BufferedReader? = null
    private var availableGPIOs: ArrayList<Int> = ArrayList()
    private var interruptReceiverPort = 0
    private var receiverThread: Thread? = null

    companion object {
        private val TAG = RPiSocketConnection::class.java.simpleName
        private const val CONNECT_TIMEOUT_MS = 2000
        private const val QUIT_READ_TIMEOUT_MS = 2000
        private const val EXPECTED_TOKEN_COUNT = 3
    }

    @Throws(IOException::class, NoConnectionException::class)
    fun connect(host: String, port: Int) {
        if (connected) {
            disconnect()
        }

        this.host = host
        val socket = Socket()
        socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        clientSocket = socket

        outStream = DataOutputStream(socket.getOutputStream())
        val bufferedReader = BufferedReader(InputStreamReader(socket.getInputStream()))
        reader = bufferedReader

        val hello = bufferedReader.readLine()
            ?: throw IOException("Connection closed before hello")

        if (hello.startsWith("quit")) {
            throw NoConnectionException("Server refused to accept our connection!")
        } else if (hello.startsWith("hello")) {
            connected = true

            respondVersion()
            readServerPort()

            receiverThread = Thread(RPiSocketReceiver()).also { it.start() }
        }
    }

    @Throws(IOException::class)
    fun disconnect() {
        if (!connected) {
            return
        }

        disconnecting = true
        var lockAcquired = false
        try {
            lockAcquired = commandLock.tryLock(QUIT_READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            if (!lockAcquired) {
                sendBestEffortQuit()
                throw SocketTimeoutException("Timed out waiting for pending command before quit")
            }
            if (connected) {
                clientSocket?.soTimeout = QUIT_READ_TIMEOUT_MS
                processCommand("quit")
            }
        } catch (e: NoConnectionException) {
            Log.d(TAG, "Error during quit, this should not happen!", e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted while disconnecting", e)
        } finally {
            cleanupConnection()
            if (lockAcquired) {
                commandLock.unlock()
            }
        }
    }

    private fun sendBestEffortQuit() {
        try {
            outStream?.write("quit".toByteArray())
        } catch (ignored: IOException) {
            Log.d(TAG, "Failed to send quit while closing blocked connection", ignored)
        }
    }

    private fun cleanupConnection() {
        connected = false
        disconnecting = false
        receiverThread?.interrupt()
        val commandSocketToClose = clientSocket
        clientSocket = null
        closeQuietly(commandSocketToClose)
        val socketToClose = synchronized(receiverSocketLock) {
            receiverSocket.also { receiverSocket = null }
        }
        closeQuietly(socketToClose)
    }

    private fun splitProtocolTokens(line: String): List<String> =
        line.trimEnd(' ').split(" ")

    @Throws(IOException::class, NoConnectionException::class)
    private fun respondVersion() {
        val receivedLine = processCommand("rev")
        val tokens = splitProtocolTokens(receivedLine)
        if (tokens.size < 2) {
            throw IOException("revRequest: Error with response")
        }
        rpiVersion = tokens[1]
        availableGPIOs = RaspberryPiService.getInstance().getGpioList(rpiVersion)
    }

    @Throws(IOException::class, NoConnectionException::class)
    private fun readServerPort() {
        val receivedLine = processCommand("serverport")
        val tokens = splitProtocolTokens(receivedLine)
        if (tokens.size < 2) {
            throw IOException("serverportRequest: Error with response")
        }
        interruptReceiverPort = tokens[1].toIntOrNull()
            ?: throw IOException("serverportRequest: Invalid port in response")
    }

    @Throws(IOException::class, NoConnectionException::class)
    private fun processCommand(command: String): String {
        commandLock.lock()
        try {
            val activeOutStream = outStream
            val activeReader = reader
            if (!connected ||
                (disconnecting && command != "quit") ||
                activeOutStream == null ||
                activeReader == null
            ) {
                throw NoConnectionException("No active connection!")
            }

            Log.d(TAG, "Sending:  $command")

            activeOutStream.write(command.toByteArray())
            val receivedLine = activeReader.readLine()

            Log.d(TAG, "Received: $receivedLine")

            val commandPrefix = splitProtocolTokens(command)[0]
            if (receivedLine == null || !receivedLine.startsWith(commandPrefix)) {
                throw IOException("Error with response")
            }

            return receivedLine
        } finally {
            commandLock.unlock()
        }
    }

    private fun callEvent(broadcastMessage: String) {
        val messageSegments = splitProtocolTokens(broadcastMessage)
        val currentProject = ProjectManager.getInstance()?.currentProject
        if (messageSegments.size == EXPECTED_TOKEN_COUNT && currentProject != null) {
            val id = RaspiEventId(messageSegments[1], messageSegments[2])
            currentProject.fireToAllSprites(EventWrapper(id, false))
        }
    }

    @Throws(NoConnectionException::class, NoGpioException::class)
    private fun requireValidPin(pin: Int) {
        if (!connected) {
            throw NoConnectionException("No active connection!")
        }
        if (!availableGPIOs.contains(pin)) {
            throw NoGpioException("Pin out of range on this model!")
        }
    }

    @Throws(NoConnectionException::class, IOException::class, NoGpioException::class)
    fun setPin(pin: Int, value: Boolean) {
        requireValidPin(pin)

        val valueShort = if (value) 1 else 0
        val setRequestMessage = "set $pin $valueShort"
        val receivedLine = processCommand(setRequestMessage)
        val tokens = splitProtocolTokens(receivedLine)

        if (tokens.size != EXPECTED_TOKEN_COUNT) {
            throw IOException("setRequest: Error with response")
        }
    }

    @Throws(NoConnectionException::class, IOException::class, NoGpioException::class)
    fun getPin(pin: Int): Boolean {
        requireValidPin(pin)

        val readRequestMsg = "read $pin"
        val receivedLine = processCommand(readRequestMsg)
        val tokens = splitProtocolTokens(receivedLine)

        if (tokens.size != EXPECTED_TOKEN_COUNT) {
            throw IOException("readRequest: Error with response")
        }

        return when (tokens[2]) {
            "1" -> true
            "0" -> false
            else -> throw IOException("readRequest: Error with response")
        }
    }

    @Throws(NoConnectionException::class, IOException::class, NoGpioException::class)
    fun activatePinInterrupt(pin: Int) {
        requireValidPin(pin)

        val readRequestMsg = "readint $pin"
        val receivedLine = processCommand(readRequestMsg)
        val tokens = splitProtocolTokens(receivedLine)

        if (tokens.size != EXPECTED_TOKEN_COUNT) {
            throw IOException("readRequest: Error with response")
        }
    }

    @Throws(NoConnectionException::class, IOException::class, NoGpioException::class)
    fun setPWM(pin: Int, frequencyInHz: Double, dutyCycleInPercent: Double) {
        requireValidPin(pin)

        val pwmRequestMessage = "pwm $pin $frequencyInHz $dutyCycleInPercent"
        val receivedLine = processCommand(pwmRequestMessage)

        if (pwmRequestMessage != receivedLine) {
            throw IOException("pwmRequest: Error with response")
        }
    }

    private fun closeQuietly(socket: Socket?) {
        try {
            socket?.close()
        } catch (ignored: IOException) {
            Log.d(TAG, "Failed to close Raspberry Pi socket", ignored)
        }
    }

    private fun releaseReceiverSocketIfCurrent(target: Socket?) {
        if (target == null) {
            return
        }
        synchronized(receiverSocketLock) {
            if (receiverSocket === target) {
                receiverSocket = null
            }
        }
        closeQuietly(target)
    }

    private fun shouldStopReceiver(): Boolean =
        !connected || disconnecting || Thread.currentThread().isInterrupted

    private inner class RPiSocketReceiver : Runnable {

        override fun run() {
            val targetHost = host ?: return
            var socket: Socket? = null
            try {
                socket = openReceiverSocket(targetHost) ?: return
                val receiverReader = BufferedReader(InputStreamReader(socket.getInputStream()))
                while (!shouldStopReceiver()) {
                    val receivedLine = receiverReader.readLine() ?: break
                    Log.d(TAG, "Interrupt: $receivedLine")
                    callEvent(receivedLine)
                }
                Log.d(TAG, "RPiSocketReceiver closed")
            } catch (e: IOException) {
                if (connected) {
                    Log.e(TAG, "Exception $e")
                } else {
                    Log.d(TAG, "RPiSocketReceiver closed during disconnect")
                }
            } finally {
                releaseReceiverSocketIfCurrent(socket)
            }
        }

        private fun openReceiverSocket(targetHost: String): Socket? {
            val createdSocket = Socket()
            synchronized(receiverSocketLock) {
                if (shouldStopReceiver()) {
                    closeQuietly(createdSocket)
                    return null
                }
                receiverSocket = createdSocket
            }
            var connectedSuccessfully = false
            try {
                createdSocket.connect(InetSocketAddress(targetHost, interruptReceiverPort))
                connectedSuccessfully = !shouldStopReceiver()
                return if (connectedSuccessfully) createdSocket else null
            } finally {
                if (!connectedSuccessfully) {
                    releaseReceiverSocketIfCurrent(createdSocket)
                }
            }
        }
    }

    @Throws(NoConnectionException::class)
    fun getVersion(): String {
        if (!connected) {
            throw NoConnectionException("No active connection!")
        }

        return rpiVersion
    }

    class NoGpioException(msg: String) : Exception(msg) {
        companion object {
            private const val serialVersionUID = 1L
        }
    }

    class NoConnectionException(msg: String) : Exception(msg) {
        companion object {
            private const val serialVersionUID = 1L
        }
    }

    fun isConnected(): Boolean = connected
}
