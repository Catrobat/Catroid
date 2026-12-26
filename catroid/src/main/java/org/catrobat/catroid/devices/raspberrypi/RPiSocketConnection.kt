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
import java.io.IOException
import java.io.InputStreamReader
import java.io.InterruptedIOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

class RPiSocketConnection {

    @Volatile
    var isConnected = false
        private set

    @Volatile
    private var link: Link? = null

    @Volatile
    private var receiverThread: Thread? = null

    @Volatile
    private var receiverSocket: Socket? = null

    @Volatile
    private var rpiVersion: String? = null

    @Volatile
    private var availableGPIOs: List<Int>? = null

    @Throws(IOException::class, NoConnectionException::class)
    fun connect(host: String, port: Int) {
        if (isConnected) {
            disconnect()
        }

        val socket = Socket()
        var handshakeCompleted = false
        try {
            socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_IN_MS)
            handshakeCompleted = shakeHands(Link(socket), host)
        } finally {
            if (!handshakeCompleted) {
                isConnected = false
                closeQuietly(socket)
            }
        }
    }

    /** Returns false if the Pi's greeting is unknown. */
    @Throws(IOException::class, NoConnectionException::class)
    private fun shakeHands(newLink: Link, host: String): Boolean {
        link = newLink

        val hello = newLink.readLine(HANDSHAKE_ANSWER_TIMEOUT_IN_MS)
            ?: throw IOException("Server closed the connection before greeting us!")

        if (hello.startsWith("quit")) {
            throw NoConnectionException("Server refused to accept our connection!")
        } else if (hello.startsWith("hello")) {
            isConnected = true

            respondVersion()
            startInterruptReceiver(host, readServerPort())
            return true
        }
        return false
    }

    /** Stores the thread and its socket before the thread starts, so disconnect() always closes the right ones. */
    private fun startInterruptReceiver(host: String, port: Int) {
        val socket = Socket()
        receiverSocket = socket
        val receiver = Thread { receiveInterrupts(socket, host, port) }
        receiverThread = receiver
        receiver.start()
    }

    @Throws(IOException::class)
    fun disconnect() {
        val currentLink = link
        if (!isConnected || currentLink == null) {
            return
        }

        try {
            processCommand("quit", QUIT_ANSWER_TIMEOUT_IN_MS)
        } catch (exception: NoConnectionException) {
            Log.d(TAG, "Error during quit, this should not happen!", exception)
        } finally {
            isConnected = false
            closeQuietly(currentLink.socket)
            receiverThread?.interrupt()
            receiverSocket?.let { closeQuietly(it) }
        }
    }

    @Throws(IOException::class, NoConnectionException::class)
    private fun respondVersion() {
        val revision = tokensOf(processCommand("rev", HANDSHAKE_ANSWER_TIMEOUT_IN_MS)).getOrNull(1)
            ?: throw IOException("revRequest: Error with response")
        rpiVersion = revision
        availableGPIOs = RaspberryPiService.getInstance().getGpioList(revision)
    }

    @Throws(IOException::class, NoConnectionException::class)
    private fun readServerPort(): Int =
        tokensOf(processCommand("serverport", HANDSHAKE_ANSWER_TIMEOUT_IN_MS)).getOrNull(1)?.toIntOrNull()
            ?: throw IOException("serverportRequest: Error with response")

    @Throws(IOException::class, NoConnectionException::class)
    private fun processCommand(command: String, answerTimeoutInMs: Int = NO_TIMEOUT): String {
        val currentLink = link
        if (!isConnected || currentLink == null) {
            throw NoConnectionException(NO_CONNECTION_MESSAGE)
        }

        Log.d(TAG, "Sending:  $command")

        currentLink.write(command)
        val receivedLine = currentLink.readLine(answerTimeoutInMs)

        Log.d(TAG, "Received: $receivedLine")

        if (receivedLine == null || !receivedLine.startsWith(command.substringBefore(' '))) {
            throw IOException("Error with response")
        }

        return receivedLine
    }

    private fun receiveInterrupts(newSocket: Socket, host: String, port: Int) {
        try {
            newSocket.use { socket ->
                // A disconnect() during the handshake came too early to close this socket.
                if (!isConnected) return
                // Needs no time limit, because disconnect() can close the socket while it is still connecting.
                socket.connect(InetSocketAddress(host, port))
                val receiverReader = BufferedReader(InputStreamReader(socket.getInputStream()))
                while (!Thread.interrupted()) {
                    val receivedLine = receiverReader.readLine() ?: break
                    Log.d(TAG, "Interrupt: $receivedLine")
                    callEvent(receivedLine)
                }
            }
            Log.d(TAG, "RPiSocketReceiver closed")
        } catch (exception: IOException) {
            if (isConnected) {
                Log.e(TAG, "Exception $exception")
            } else {
                Log.d(TAG, "RPiSocketReceiver closed by disconnect()")
            }
        }
    }

    private fun callEvent(broadcastMessage: String) {
        val messageSegments = tokensOf(broadcastMessage)
        if (messageSegments.size != INTERRUPT_MESSAGE_TOKEN_COUNT) {
            return
        }
        val project = ProjectManager.getInstance().currentProject ?: return
        val id = RaspiEventId(messageSegments[1], messageSegments[2])
        project.fireToAllSprites(EventWrapper(id, false))
    }

    @Throws(NoConnectionException::class, IOException::class, NoGpioException::class)
    fun setPin(pin: Int, value: Boolean) {
        if (!isConnected) {
            throw NoConnectionException(NO_CONNECTION_MESSAGE)
        }
        checkGpio(pin)

        val valueAsNumber = if (value) 1 else 0
        val receivedLine = processCommand("set $pin $valueAsNumber")

        if (tokensOf(receivedLine).size != PIN_ANSWER_TOKEN_COUNT) {
            throw IOException("setRequest: Error with response")
        }
    }

    @Throws(NoConnectionException::class, IOException::class, NoGpioException::class)
    fun getPin(pin: Int): Boolean {
        checkGpio(pin)

        val tokens = tokensOf(processCommand("read $pin"))
        val value = tokens.takeIf { it.size == PIN_ANSWER_TOKEN_COUNT }?.get(2)

        return when (value) {
            "1" -> true
            "0" -> false
            else -> throw IOException("readRequest: Error with response")
        }
    }

    @Throws(NoConnectionException::class, IOException::class, NoGpioException::class)
    fun activatePinInterrupt(pin: Int) {
        checkGpio(pin)

        val receivedLine = processCommand("readint $pin")

        if (tokensOf(receivedLine).size != PIN_ANSWER_TOKEN_COUNT) {
            throw IOException("readRequest: Error with response")
        }
    }

    @Throws(NoConnectionException::class, IOException::class, NoGpioException::class)
    fun setPWM(pin: Int, frequencyInHz: Double, dutyCycleInPercent: Double) {
        checkGpio(pin)

        val pwmRequestMessage = "pwm $pin $frequencyInHz $dutyCycleInPercent"
        val receivedLine = processCommand(pwmRequestMessage)

        if (pwmRequestMessage != receivedLine) {
            throw IOException("pwmRequest: Error with response")
        }
    }

    @Throws(NoConnectionException::class)
    fun getVersion(): String? {
        if (!isConnected) {
            throw NoConnectionException(NO_CONNECTION_MESSAGE)
        }

        return rpiVersion
    }

    @Throws(NoConnectionException::class, NoGpioException::class)
    private fun checkGpio(pin: Int) {
        val gpios = availableGPIOs ?: throw NoConnectionException(NO_CONNECTION_MESSAGE)
        if (pin !in gpios) {
            throw NoGpioException("Pin out of range on this model!")
        }
    }

    private class Link(val socket: Socket) {
        private val output = socket.getOutputStream()
        private val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        private val readLock = ReentrantLock()

        @Throws(IOException::class)
        fun write(command: String) = output.write(command.toByteArray())

        /**
         * Sets the timeout for this line only, so threads that share the link cannot change each other's.
         * It also limits the wait for a read of another thread, which may itself wait without a timeout.
         */
        @Throws(IOException::class)
        fun readLine(timeoutInMs: Int): String? {
            acquireReadLock(timeoutInMs)
            try {
                socket.soTimeout = timeoutInMs
                return reader.readLine()
            } finally {
                readLock.unlock()
            }
        }

        @Throws(IOException::class)
        private fun acquireReadLock(timeoutInMs: Int) {
            if (timeoutInMs == NO_TIMEOUT) {
                readLock.lock()
                return
            }
            try {
                // Like a socket read, the first tryLock() works on an interrupted thread; the one with a limit does not.
                if (!readLock.tryLock() && !readLock.tryLock(timeoutInMs.toLong(), TimeUnit.MILLISECONDS)) {
                    throw SocketTimeoutException("Another command still waits for its answer!")
                }
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Interrupted while another command waits for its answer!")
                    .apply { initCause(exception) }
            }
        }
    }

    class NoGpioException(message: String) : Exception(message) {
        companion object {
            private const val serialVersionUID = 1L
        }
    }

    class NoConnectionException(message: String) : Exception(message) {
        companion object {
            private const val serialVersionUID = 1L
        }
    }

    companion object {
        private val TAG = AsyncRPiTaskRunner::class.java.simpleName
        private const val NO_CONNECTION_MESSAGE = "No active connection!"
        private const val CONNECT_TIMEOUT_IN_MS = 2000
        private const val HANDSHAKE_ANSWER_TIMEOUT_IN_MS = 2000
        private const val QUIT_ANSWER_TIMEOUT_IN_MS = 2000
        private const val NO_TIMEOUT = 0
        private const val PIN_ANSWER_TOKEN_COUNT = 3
        private const val INTERRUPT_MESSAGE_TOKEN_COUNT = 3

        /** A socket that fails to close must not hide an earlier exception or keep the next one open. */
        private fun closeQuietly(socket: Socket) {
            try {
                socket.close()
            } catch (exception: IOException) {
                Log.e(TAG, "Could not close the socket", exception)
            }
        }

        /** Splits like Java's String.split(" "), which drops trailing empty tokens. */
        private fun tokensOf(line: String): List<String> =
            line.split(" ").dropLastWhile { it.isEmpty() }
    }
}
