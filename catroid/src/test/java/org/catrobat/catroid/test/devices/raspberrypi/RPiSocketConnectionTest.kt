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

package org.catrobat.catroid.test.devices.raspberrypi

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.eventids.RaspiEventId
import org.catrobat.catroid.devices.raspberrypi.RPiSocketConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RPiSocketConnectionTest {

    companion object {
        private const val TEST_PIN = 3
    }

    private enum class QuitBehavior {
        ACKNOWLEDGE,
        END_STREAM,
        SILENT
    }

    private class FakeRaspberryPiServer(private val quitBehavior: QuitBehavior) : AutoCloseable {
        private val commandServer = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        private val interruptServer = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val interruptConnected = CountDownLatch(1)
        val readReceived = CountDownLatch(1)
        val quitReceived = CountDownLatch(1)

        @Volatile
        private var acceptedCommandSocket: Socket? = null

        @Volatile
        private var acceptedInterruptSocket: Socket? = null

        private val serverThread = Thread {
            try {
                val cmdSocket = commandServer.accept().also { acceptedCommandSocket = it }
                val out = cmdSocket.getOutputStream()
                val input = cmdSocket.getInputStream()

                out.write("hello\n".toByteArray(StandardCharsets.UTF_8))
                out.flush()

                val buffer = ByteArray(1024)
                val pending = StringBuilder()
                while (!Thread.currentThread().isInterrupted) {
                    val read = input.read(buffer)
                    if (read <= 0) {
                        break
                    }
                    pending.append(String(buffer, 0, read, StandardCharsets.UTF_8))
                    if (consumeCompleteCommands(pending, out, cmdSocket)) {
                        break
                    }
                }
            } catch (_: IOException) {
            }
        }.apply {
            isDaemon = true
            start()
        }

        private fun consumeCompleteCommands(
            pending: StringBuilder,
            out: OutputStream,
            cmdSocket: Socket
        ): Boolean {
            while (pending.isNotEmpty()) {
                val text = pending.toString()
                when {
                    text.startsWith("rev") -> {
                        pending.delete(0, "rev".length)
                        out.write("rev a02082\n".toByteArray(StandardCharsets.UTF_8))
                        out.flush()
                    }

                    text.startsWith("serverport") -> {
                        pending.delete(0, "serverport".length)
                        out.write("serverport ${interruptServer.localPort}\n".toByteArray(StandardCharsets.UTF_8))
                        out.flush()
                        acceptedInterruptSocket = interruptServer.accept()
                        interruptConnected.countDown()
                    }

                    text.startsWith("readint $TEST_PIN") -> {
                        pending.delete(0, "readint $TEST_PIN".length)
                        out.write("readint $TEST_PIN 1  \n".toByteArray(StandardCharsets.UTF_8))
                        out.flush()
                    }

                    text.startsWith("read $TEST_PIN") -> {
                        pending.delete(0, "read $TEST_PIN".length)
                        readReceived.countDown()
                    }

                    text.startsWith("quit") -> {
                        pending.delete(0, "quit".length)
                        quitReceived.countDown()
                        handleQuit(out, cmdSocket)
                        return true
                    }

                    else -> return false
                }
            }
            return false
        }

        private fun handleQuit(out: OutputStream, cmdSocket: Socket) {
            when (quitBehavior) {
                QuitBehavior.ACKNOWLEDGE -> {
                    out.write("quit\n".toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                }

                QuitBehavior.END_STREAM -> {
                    cmdSocket.shutdownOutput()
                }

                QuitBehavior.SILENT -> Unit
            }
        }

        val commandPort: Int get() = commandServer.localPort

        fun awaitCommandSocketEof(timeoutMs: Int): Int {
            val socket = acceptedCommandSocket ?: error("Command socket was not accepted")
            socket.soTimeout = timeoutMs
            return socket.getInputStream().read()
        }

        fun awaitInterruptSocketEof(timeoutMs: Int): Int {
            val socket = acceptedInterruptSocket ?: error("Interrupt socket was not accepted")
            socket.soTimeout = timeoutMs
            return socket.getInputStream().read()
        }

        fun sendInterruptLine(line: String) {
            val socket = acceptedInterruptSocket ?: error("Interrupt socket was not accepted")
            val out = socket.getOutputStream()
            out.write("$line\n".toByteArray(StandardCharsets.UTF_8))
            out.flush()
        }

        override fun close() {
            serverThread.interrupt()
            runCatching { acceptedCommandSocket?.close() }
            runCatching { acceptedInterruptSocket?.close() }
            runCatching { commandServer.close() }
            runCatching { interruptServer.close() }
        }
    }

    @Test
    fun disconnectClosesSocketsAndResetsStateWhenPiEndsStreamOnQuit() {
        FakeRaspberryPiServer(QuitBehavior.END_STREAM).use { server ->
            val connection = RPiSocketConnection()
            connection.connect("127.0.0.1", server.commandPort)
            assertTrue(connection.isConnected())
            assertTrue(server.interruptConnected.await(2, TimeUnit.SECONDS))

            assertThrows(IOException::class.java) {
                connection.disconnect()
            }

            assertFalse(connection.isConnected())
            assertEquals(-1, server.awaitCommandSocketEof(2000))
            assertEquals(-1, server.awaitInterruptSocketEof(2000))
        }
    }

    @Test
    fun disconnectTimesOutAndClosesSocketsWhenPiStaysSilentOnQuit() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            FakeRaspberryPiServer(QuitBehavior.SILENT).use { server ->
                val connection = RPiSocketConnection()
                connection.connect("127.0.0.1", server.commandPort)
                assertTrue(connection.isConnected())
                assertTrue(server.interruptConnected.await(2, TimeUnit.SECONDS))

                val future = executor.submit {
                    connection.disconnect()
                }
                assertTrue(server.quitReceived.await(2, TimeUnit.SECONDS))

                val exception = assertThrows(ExecutionException::class.java) {
                    future.get(5, TimeUnit.SECONDS)
                }
                assertTrue(exception.cause is SocketTimeoutException)
                assertFalse(connection.isConnected())
                assertEquals(-1, server.awaitCommandSocketEof(2000))
                assertEquals(-1, server.awaitInterruptSocketEof(2000))
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun disconnectWhenNotConnectedIsNoOp() {
        val connection = RPiSocketConnection()
        assertFalse(connection.isConnected())

        connection.disconnect()

        assertFalse(connection.isConnected())
    }

    @Test
    fun normalDisconnectSendsQuitAndClosesBothSockets() {
        FakeRaspberryPiServer(QuitBehavior.ACKNOWLEDGE).use { server ->
            val connection = RPiSocketConnection()
            connection.connect("127.0.0.1", server.commandPort)
            assertTrue(connection.isConnected())
            assertTrue(server.interruptConnected.await(2, TimeUnit.SECONDS))

            connection.disconnect()

            assertTrue(server.quitReceived.await(2, TimeUnit.SECONDS))
            assertFalse(connection.isConnected())
            assertEquals(-1, server.awaitCommandSocketEof(2000))
            assertEquals(-1, server.awaitInterruptSocketEof(2000))
        }
    }

    @Test
    fun disconnectClosesSocketsAndUnblocksWhenPendingReadWaitsOnSilentPi() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            FakeRaspberryPiServer(QuitBehavior.SILENT).use { server ->
                val connection = RPiSocketConnection()
                connection.connect("127.0.0.1", server.commandPort)
                assertTrue(connection.isConnected())
                assertTrue(server.interruptConnected.await(2, TimeUnit.SECONDS))

                val pendingReadFuture = executor.submit<Boolean> {
                    connection.getPin(3)
                }
                assertTrue(server.readReceived.await(2, TimeUnit.SECONDS))

                val disconnectFuture = executor.submit {
                    connection.disconnect()
                }

                val disconnectException = assertThrows(ExecutionException::class.java) {
                    disconnectFuture.get(5, TimeUnit.SECONDS)
                }
                assertTrue(disconnectException.cause is SocketTimeoutException)
                assertFalse(connection.isConnected())
                assertTrue(server.quitReceived.await(2, TimeUnit.SECONDS))
                assertEquals(-1, server.awaitCommandSocketEof(2000))
                assertEquals(-1, server.awaitInterruptSocketEof(2000))

                val readException = assertThrows(ExecutionException::class.java) {
                    pendingReadFuture.get(2, TimeUnit.SECONDS)
                }
                assertTrue(readException.cause is IOException)
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun activatePinInterruptAcceptsResponseWithTrailingSpaces() {
        FakeRaspberryPiServer(QuitBehavior.ACKNOWLEDGE).use { server ->
            val connection = RPiSocketConnection()
            connection.connect("127.0.0.1", server.commandPort)
            assertTrue(connection.isConnected())
            assertTrue(server.interruptConnected.await(2, TimeUnit.SECONDS))

            connection.activatePinInterrupt(3)
            connection.disconnect()

            assertFalse(connection.isConnected())
        }
    }

    @Test
    fun interruptNotificationWithTrailingSpacesFiresProjectEvent() {
        mockkStatic(ProjectManager::class)
        try {
            val projectManager = mockk<ProjectManager>()
            val project = mockk<Project>(relaxed = true)
            every { ProjectManager.getInstance() } returns projectManager
            every { projectManager.currentProject } returns project

            FakeRaspberryPiServer(QuitBehavior.ACKNOWLEDGE).use { server ->
                val connection = RPiSocketConnection()
                connection.connect("127.0.0.1", server.commandPort)
                assertTrue(server.interruptConnected.await(2, TimeUnit.SECONDS))

                server.sendInterruptLine("int 3 1  ")

                verify(timeout = 2000) {
                    project.fireToAllSprites(match { it.eventId == RaspiEventId("3", "1") })
                }
                connection.disconnect()
            }
        } finally {
            unmockkStatic(ProjectManager::class)
        }
    }
}
