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
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.mockito.AdditionalAnswers.delegatesTo
import org.mockito.Mockito.`when`
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockConstructionWithAnswer
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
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
private const val LONGER_THAN_A_CONNECT_MAY_TAKE_IN_MS = 2500L
private const val PI_TIMEOUT_IN_MS = 5000
private const val CLOSE_WAIT_IN_MS = 1000
private const val POLL_INTERVAL_IN_MS = 10L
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
        awaitACommandThatReadsItsAnswer()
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

    /** The Pi receives a command shortly before the app starts to read the answer. */
    private fun awaitACommandThatReadsItsAnswer() {
        while (Thread.getAllStackTraces().values.none { it.readsAnAnswer() }) Thread.sleep(POLL_INTERVAL_IN_MS)
    }

    private fun Array<StackTraceElement>.readsAnAnswer(): Boolean =
        any { it.methodName == "getPin" && it.className == RPiSocketConnection::class.java.name } &&
            any { it.methodName == "readLine" && it.className == BufferedReader::class.java.name }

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

/** Checks that no connection stays open, or opens late, when closing or connecting goes wrong. */
class RPiSocketConnectionCleanupTest {

    @get:Rule
    val timeout: Timeout = Timeout.seconds(TEST_TIMEOUT_IN_SECONDS)

    private val connection = RPiSocketConnection()
    private val closeFailure = IOException("The socket fails to close")
    private val defaultProxySelector: ProxySelector? = ProxySelector.getDefault()
    private lateinit var pi: FakeRaspberryPi
    private lateinit var appThread: ExecutorService

    @Before
    fun setUp() {
        pi = FakeRaspberryPi()
        appThread = Executors.newSingleThreadExecutor()
    }

    @After
    fun tearDown() {
        ProxySelector.setDefault(defaultProxySelector)
        appThread.shutdownNow()
        pi.close()
    }

    @Test
    fun disconnectClosesTheInterruptConnectionEvenIfTheCommandConnectionFailsToClose() {
        connectOverASocketThatFailsToClose(piSays("hello", "rev $REVISION", pi.interruptPortAnswer))
        pi.acceptInterrupts()
        pi.awaitSteps()

        disconnectAndWait()

        assertTrue("the app keeps the interrupt connection open", pi.appClosedInterruptConnection())
    }

    @Test
    fun disconnectReportsTheMissingAnswerEvenIfTheCommandConnectionFailsToClose() {
        connectOverASocketThatFailsToClose(piSays("hello", "rev $REVISION", pi.interruptPortAnswer))

        val failure = disconnectAndWait()

        assertTrue("disconnect() reports the missing answer, got $failure", failure is IOException)
        assertNotSame("the failed close hides the missing answer", closeFailure, failure)
    }

    @Test
    fun connectReportsTheRefusalEvenIfTheConnectionFailsToClose() {
        assertThrows(RPiSocketConnection.NoConnectionException::class.java) {
            connectOverASocketThatFailsToClose(piSays("quit"))
        }
    }

    @Test
    fun aDisconnectBeforeTheInterruptReceiverStartsKeepsItFromConnecting() {
        val lastAnswer = BeforeItIsRead(piSays(pi.interruptPortAnswer)) { disconnectAndWait() }

        connectOverASocketThatFailsToClose(
            SequenceInputStream(piSays("hello", "rev $REVISION"), lastAnswer)
        )

        assertFalse("the app still reports a connection", connection.isConnected)
        assertFalse("the app opens an interrupt connection", pi.receivesAnInterruptConnection())
    }

    @Test
    fun disconnectEndsAnInterruptReceiverThatIsStillConnecting() {
        val connecting = CountDownLatch(1)
        val disconnected = CountDownLatch(1)
        beforeTheReceiverConnects {
            connecting.countDown()
            // disconnect() interrupts the receiver, which would end any wait on the latch.
            while (disconnected.count > 0) Thread.yield()
        }
        try {
            pi.greet()
            connection.connect(LOOPBACK, pi.port)
            connecting.await()
            pi.answer("quit", "quit")

            assertNull(disconnectAndWait())
        } finally {
            disconnected.countDown()
        }

        assertFalse("the app opens an interrupt connection", pi.receivesAnInterruptConnection())
    }

    @Test
    fun theInterruptReceiverGivesUpIfConnectingTakesTooLong() {
        val slowConnectIsOver = CountDownLatch(1)
        beforeTheReceiverConnects {
            Thread.sleep(LONGER_THAN_A_CONNECT_MAY_TAKE_IN_MS)
            slowConnectIsOver.countDown()
        }
        pi.greet()

        connection.connect(LOOPBACK, pi.port)
        slowConnectIsOver.await()

        assertFalse("the app opens an interrupt connection", pi.receivesAnInterruptConnection())
    }

    @Test
    fun aReceiverThatStartsLateDoesNotKeepDisconnectFromClosingTheNextInterruptConnection() {
        pi.greet()
        val lateReceiver = connectWithoutStartingTheReceiver()
        pi.answer("quit", "quit")
        assertNull(disconnectAndWait())

        FakeRaspberryPi().use { nextPi ->
            nextPi.acceptAndGreet()
            connection.connect(LOOPBACK, nextPi.port)
            nextPi.awaitSteps()
            appThread.failureOf("the late receiver") {
                // disconnect() has interrupted its thread.
                Thread.currentThread().interrupt()
                lateReceiver.run()
            }
            nextPi.answer("quit", "quit")

            assertNull(disconnectAndWait())

            assertTrue("the app keeps the interrupt connection open", nextPi.appClosedInterruptConnection())
        }
    }

    private fun disconnectAndWait(): Throwable? =
        appThread.failureOf("disconnect()") { connection.disconnect() }

    /** Returns what the receiver's thread would run, as if the system had not let the thread run yet. */
    private fun connectWithoutStartingTheReceiver(): Runnable {
        val receivers = mutableListOf<Runnable>()
        mockConstruction(Thread::class.java) { _, context ->
            receivers.add(context.arguments().single() as Runnable)
        }.use { connection.connect(LOOPBACK, pi.port) }
        return receivers.single()
    }

    /** The first socket that the connecting thread creates is for the commands. The next one is a normal socket. */
    private fun connectOverASocketThatFailsToClose(input: InputStream) {
        val commandSocket = mock(Socket::class.java)
        `when`(commandSocket.getInputStream()).thenReturn(input)
        `when`(commandSocket.getOutputStream()).thenReturn(ByteArrayOutputStream())
        doThrow(closeFailure).`when`(commandSocket).close()

        mockConstructionWithAnswer(
            Socket::class.java,
            delegatesTo<Any>(commandSocket),
            delegatesTo<Any>(Socket())
        ).use { connection.connect(LOOPBACK, pi.port) }
    }

    /** Java asks for a proxy at the start of each connect, also for the sockets of other threads. */
    private fun beforeTheReceiverConnects(action: () -> Unit) {
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                if (uri.port == pi.interruptPort) action()
                return listOf(Proxy.NO_PROXY)
            }

            override fun connectFailed(uri: URI, address: SocketAddress, failure: IOException) = Unit
        })
    }

    private fun piSays(vararg lines: String): InputStream =
        ByteArrayInputStream(lines.joinToString("") { "$it\n" }.toByteArray(Charsets.UTF_8))

    private class BeforeItIsRead(input: InputStream, private val action: () -> Unit) : FilterInputStream(input) {
        private var isFirstRead = true

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            if (isFirstRead) {
                isFirstRead = false
                action()
            }
            return super.read(bytes, offset, length)
        }
    }

    companion object {
        /** On a busy machine, Mockito's first mock takes many seconds, which must not count as time of a test. */
        @BeforeClass
        @JvmStatic
        fun prepareMockito() =
            listOf(Socket::class.java, Thread::class.java).forEach { mockConstruction(it).close() }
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
    val interruptPort: Int = interruptServer.localPort
    val interruptPortAnswer = "serverport $interruptPort"

    init {
        commandServer.soTimeout = PI_TIMEOUT_IN_MS
        interruptServer.soTimeout = PI_TIMEOUT_IN_MS
    }

    fun acceptAndGreet() {
        greet()
        acceptInterrupts()
    }

    fun greet() {
        accept()
        send("hello")
        answer("rev", "rev $REVISION")
        answer("serverport", interruptPortAnswer)
    }

    fun acceptInterrupts() = step { interruptConnection = interruptServer.accept() }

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

    fun receivesAnInterruptConnection(): Boolean = ask {
        interruptServer.soTimeout = CLOSE_WAIT_IN_MS
        try {
            interruptServer.accept().close()
            true
        } catch (expectedWithoutAConnection: SocketTimeoutException) {
            false
        }
    }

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
