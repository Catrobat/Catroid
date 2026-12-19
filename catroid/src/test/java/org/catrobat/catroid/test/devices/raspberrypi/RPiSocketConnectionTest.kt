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

import org.catrobat.catroid.devices.raspberrypi.RPiSocketConnection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val LOOPBACK = "127.0.0.1"
private const val REVISION = "a02082"
private const val PIN = 3
private const val PIN_THE_MODEL_DOES_NOT_HAVE = 4
private const val TEST_TIMEOUT_IN_SECONDS = 30L
private const val CALL_LIMIT_IN_SECONDS = 10L
private const val LATE_ANSWER_DELAY_IN_MS = 3000L
private const val PI_TIMEOUT_IN_MS = 5000
private const val CLOSE_WAIT_IN_MS = 1000
private const val END_OF_STREAM = -1

/**
 * Talks to a fake Raspberry Pi on the loopback interface that speaks the protocol of the Catroid
 * Raspberry Pi server: the app writes a command without a line break, and the Pi answers with a
 * line that starts with the command. A second connection carries the Pi's pin interrupts.
 */
class RPiSocketConnectionTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(TEST_TIMEOUT_IN_SECONDS)

    private val connection = RPiSocketConnection()
    private lateinit var pi: FakeRaspberryPi
    private lateinit var appThreads: ExecutorService

    @Before
    fun setUp() {
        pi = FakeRaspberryPi()
        appThreads = Executors.newCachedThreadPool()
        pi.acceptAndGreet()
        connection.connect(LOOPBACK, pi.port)
        pi.awaitSteps()
    }

    @After
    fun tearDown() {
        appThreads.shutdownNow()
        pi.close()
    }

    @Test
    fun connectReadsTheRevisionOfThePi() {
        assertTrue(connection.isConnected)
        assertEquals(REVISION, connection.getVersion())
    }

    @Test
    fun setPinSendsTheNewValueOfThePin() {
        pi.answer("set $PIN 1", "set $PIN 1")

        connection.setPin(PIN, true)

        pi.awaitSteps()
    }

    @Test
    fun getPinReadsTheValueOfThePin() {
        pi.answer("read $PIN", "read $PIN 1")

        assertTrue(connection.getPin(PIN))
        pi.awaitSteps()
    }

    @Test
    fun getPinWaitsForAPiThatTakesItsTimeToAnswer() {
        pi.answerLate("read $PIN", "read $PIN 1")

        assertTrue(connection.getPin(PIN))
        pi.awaitSteps()
    }

    @Test
    fun setPwmSendsFrequencyAndDutyCycle() {
        pi.answer("pwm $PIN 100.0 50.0", "pwm $PIN 100.0 50.0")

        connection.setPWM(PIN, 100.0, 50.0)

        pi.awaitSteps()
    }

    @Test
    fun activatePinInterruptAsksThePiToReportChangesOfThePin() {
        pi.answer("readint $PIN", "readint $PIN 0")

        connection.activatePinInterrupt(PIN)

        pi.awaitSteps()
    }

    @Test
    fun aPinTheModelDoesNotHaveIsRejected() {
        assertThrows(RPiSocketConnection.NoGpioException::class.java) {
            connection.setPin(PIN_THE_MODEL_DOES_NOT_HAVE, true)
        }
    }

    @Test
    fun disconnectAfterAnAnsweredQuitClosesBothConnections() {
        pi.answer("quit", "quit")

        assertNull(disconnectAndWait())

        assertDisconnected()
    }

    @Test
    fun disconnectClosesBothConnectionsWhenThePiEndsTheStreamInsteadOfAnsweringQuit() {
        pi.receiveAndEndTheStream("quit")

        val failure = disconnectAndWait()

        assertTrue("disconnect() reports the missing answer, got $failure", failure is IOException)
        assertDisconnected()
    }

    @Test
    fun disconnectStopsWaitingForASilentPiAndClosesBothConnections() {
        pi.receiveAndStaySilent("quit")

        val failure = disconnectAndWait()

        assertTrue(
            "disconnect() reports that the Pi did not answer in time, got $failure",
            failure is SocketTimeoutException
        )
        assertDisconnected()
    }

    @Test
    fun disconnectEndsACommandThatWaitsForASilentPi() {
        pi.receiveAndStaySilent("read $PIN")
        val waitingCommand = appThreads.submit(Callable { connection.getPin(PIN) })
        pi.awaitSteps()
        pi.receiveAndStaySilent("quit")

        val failure = disconnectAndWait()

        assertTrue(
            "disconnect() reports that the Pi did not answer in time, got $failure",
            failure is SocketTimeoutException
        )
        assertDisconnected()
        val commandFailure = assertThrows(ExecutionException::class.java) {
            waitingCommand.get(CALL_LIMIT_IN_SECONDS, TimeUnit.SECONDS)
        }.cause
        assertTrue(
            "the waiting command reports the closed connection, got $commandFailure",
            commandFailure is IOException
        )
    }

    @Test
    fun disconnectOnAnInterruptedThreadStillWaitsForTheAnswerToQuit() {
        pi.answer("quit", "quit")

        val failure = appThreads.failureOf("disconnect()") {
            Thread.currentThread().interrupt()
            connection.disconnect()
        }

        assertNull(failure)
        assertDisconnected()
    }

    @Test
    fun commandsAfterDisconnectAreRejected() {
        pi.answer("quit", "quit")
        disconnectAndWait()

        assertThrows(RPiSocketConnection.NoConnectionException::class.java) {
            connection.setPin(PIN, true)
        }
        assertThrows(RPiSocketConnection.NoConnectionException::class.java) {
            connection.getVersion()
        }
    }

    private fun disconnectAndWait(): Throwable? =
        appThreads.failureOf("disconnect()") { connection.disconnect() }

    private fun assertDisconnected() {
        assertFalse("the app still reports a connection", connection.isConnected)
        assertTrue(
            "the app keeps the command connection open",
            pi.appClosedCommandConnection()
        )
        assertTrue(
            "the app keeps the interrupt connection open",
            pi.appClosedInterruptConnection()
        )
    }
}

/** Connects to a fake Raspberry Pi that does not complete the handshake: greeting, rev, serverport. */
class RPiSocketConnectionHandshakeTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(TEST_TIMEOUT_IN_SECONDS)

    private val connection = RPiSocketConnection()
    private lateinit var pi: FakeRaspberryPi
    private lateinit var appThread: ExecutorService

    @Before
    fun setUp() {
        pi = FakeRaspberryPi()
        appThread = Executors.newSingleThreadExecutor()
        pi.accept()
    }

    @After
    fun tearDown() {
        appThread.shutdownNow()
        pi.close()
    }

    @Test
    fun connectGivesUpOnAPiThatNeverGreets() {
        assertTimedOut(connectAndWait())

        assertNotConnected()
    }

    @Test
    fun connectGivesUpOnAPiThatFallsSilentAfterTheGreeting() {
        pi.send("hello")
        pi.receiveAndStaySilent("rev")

        assertTimedOut(connectAndWait())

        assertNotConnected()
    }

    @Test
    fun connectGivesUpOnAPiThatDoesNotTellItsInterruptPort() {
        pi.send("hello")
        pi.answer("rev", "rev $REVISION")
        pi.receiveAndStaySilent("serverport")

        assertTimedOut(connectAndWait())

        assertNotConnected()
    }

    @Test
    fun connectClosesTheConnectionThePiRefuses() {
        pi.send("quit")

        val failure = connectAndWait()

        assertTrue(
            "connect() reports that the Pi refused the connection, got $failure",
            failure is RPiSocketConnection.NoConnectionException
        )
        assertNotConnected()
    }

    @Test
    fun connectClosesTheConnectionAfterAnUnknownGreeting() {
        pi.send("welcome")

        assertNull(connectAndWait())

        assertNotConnected()
    }

    private fun connectAndWait(): Throwable? =
        appThread.failureOf("connect()") { connection.connect(LOOPBACK, pi.port) }

    private fun assertTimedOut(failure: Throwable?) {
        assertTrue(
            "connect() reports that the Pi did not answer in time, got $failure",
            failure is SocketTimeoutException
        )
    }

    private fun assertNotConnected() {
        pi.awaitSteps()
        assertFalse("the app reports a connection", connection.isConnected)
        assertTrue("the app keeps the connection open", pi.appClosedCommandConnection())
    }
}

/** Runs a call of the app and returns what it threw, or null; fails if it does not return in time. */
private fun ExecutorService.failureOf(name: String, call: () -> Unit): Throwable? {
    val runningCall = submit(Callable(call))
    return try {
        runningCall.get(CALL_LIMIT_IN_SECONDS, TimeUnit.SECONDS)
        null
    } catch (exception: ExecutionException) {
        exception.cause
    } catch (exception: TimeoutException) {
        throw AssertionError("$name still waits after $CALL_LIMIT_IN_SECONDS s", exception)
    }
}

/**
 * Plays the Raspberry Pi. Its steps run on its own thread, in the order the test gives them, while
 * the app under test runs on the test thread.
 */
private class FakeRaspberryPi : Closeable {
    private val commandServer = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val interruptServer = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val piThread = Executors.newSingleThreadExecutor()
    private val steps = mutableListOf<Future<*>>()

    @Volatile
    private var commandConnection: Socket? = null

    @Volatile
    private var interruptConnection: Socket? = null

    val port: Int = commandServer.localPort

    init {
        commandServer.soTimeout = PI_TIMEOUT_IN_MS
        interruptServer.soTimeout = PI_TIMEOUT_IN_MS
    }

    fun acceptAndGreet() {
        accept()
        send("hello")
        answer("rev", "rev $REVISION")
        answer("serverport", "serverport ${interruptServer.localPort}")
        step { interruptConnection = interruptServer.accept() }
    }

    fun accept() = step {
        commandConnection = commandServer.accept().apply { soTimeout = PI_TIMEOUT_IN_MS }
    }

    fun send(line: String) = step { commands().send(line) }

    fun answer(command: String, answer: String) = step { commands().answer(command, answer) }

    fun answerLate(command: String, answer: String) = step {
        commands().receive(command)
        Thread.sleep(LATE_ANSWER_DELAY_IN_MS)
        commands().send(answer)
    }

    fun receiveAndEndTheStream(command: String) = step {
        commands().receive(command)
        commands().shutdownOutput()
    }

    fun receiveAndStaySilent(command: String) = step { commands().receive(command) }

    fun appClosedCommandConnection(): Boolean = ask { commands().readsEndOfStream() }

    fun appClosedInterruptConnection(): Boolean = ask { interrupts().readsEndOfStream() }

    /** Waits until all steps so far have run, and fails with what went wrong in them. */
    fun awaitSteps() {
        steps.forEach { it.get(PI_TIMEOUT_IN_MS.toLong(), TimeUnit.MILLISECONDS) }
    }

    override fun close() {
        piThread.shutdownNow()
        listOfNotNull(commandConnection, interruptConnection, commandServer, interruptServer)
            .forEach { it.close() }
    }

    private fun step(action: () -> Unit) {
        steps.add(piThread.submit(Callable(action)))
    }

    private fun <T> ask(question: () -> T): T =
        piThread.submit(Callable(question)).get(PI_TIMEOUT_IN_MS.toLong(), TimeUnit.MILLISECONDS)

    private fun commands(): Socket = checkNotNull(commandConnection) { "the app has not connected" }

    private fun interrupts(): Socket =
        checkNotNull(interruptConnection) { "the app has not opened the interrupt connection" }

    private fun Socket.answer(command: String, answer: String) {
        receive(command)
        send(answer)
    }

    private fun Socket.receive(command: String) {
        val received = ByteArray(command.length)
        DataInputStream(getInputStream()).readFully(received)
        assertEquals(command, String(received, Charsets.UTF_8))
    }

    private fun Socket.send(line: String) {
        getOutputStream().apply {
            write("$line\n".toByteArray(Charsets.UTF_8))
            flush()
        }
    }

    private fun Socket.readsEndOfStream(): Boolean {
        soTimeout = CLOSE_WAIT_IN_MS
        return try {
            getInputStream().read() == END_OF_STREAM
        } catch (expectedWhileTheAppKeepsItOpen: SocketTimeoutException) {
            false
        } catch (expectedWhenTheAppResetsIt: SocketException) {
            true
        }
    }
}
