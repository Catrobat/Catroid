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

import android.os.Build
import android.os.Looper
import android.util.Log
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class RaspberryPiReconnectTest {
    private val service = RaspberryPiService.getInstance()

    @After
    fun tearDown() {
        service.disconnect()
    }

    @Test
    fun connectWaitsForTheConnectionItReplaces() = checkReconnect(disconnectFirst = false)

    @Test
    fun connectWaitsForAnAlreadyStartedDisconnect() = checkReconnect(disconnectFirst = true)

    @Test
    fun withoutAHostInTheSettingsNothingIsConnected() {
        mockConstruction(RPiSocketConnection::class.java) { socket, _ ->
            `when`(socket.isConnected).thenReturn(true)
        }.use { sockets ->
            assertFalse(service.connect(null, PORT))

            assertEquals(emptyList<RPiSocketConnection>(), sockets.constructed())
        }
    }

    @Test
    fun aPiThatDoesNotFinishDisconnectingDoesNotBlockAnotherPi() {
        val release = CountDownLatch(1)
        mockConstruction(RPiSocketConnection::class.java) { socket, _ ->
            `when`(socket.isConnected).thenReturn(true)
        }.use { sockets ->
            assertTrue(service.connect(HOST, PORT))
            val previous = sockets.constructed().single()
            doAnswer {
                release.await()
                null
            }.`when`(previous).disconnect()
            try {
                service.disconnect()
                assertTrue(service.connect("other-pi", PORT))
                verify(sockets.constructed().last()).connect("other-pi", PORT)
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun aConnectThatGivesUpWaitingForTheDisconnectDoesNotLogTheInterruptAsAnError() {
        val release = CountDownLatch(1)
        val cancelledSocketClosed = CountDownLatch(1)
        mockConstruction(RPiSocketConnection::class.java) { socket, context ->
            `when`(socket.isConnected).thenReturn(true)
            doAnswer {
                // The first socket never finishes disconnecting, so the second connect times out waiting for it.
                if (context.count == 1) release.await() else cancelledSocketClosed.countDown()
                null
            }.`when`(socket).disconnect()
        }.use { sockets ->
            assertTrue(service.connect(HOST, PORT))
            try {
                service.disconnect()
                ShadowLog.clear()

                assertFalse(service.connect(HOST, PORT))

                awaitOnMainLooper(cancelledSocketClosed)
                verify(sockets.constructed().last(), never()).connect(HOST, PORT)
                val interruptErrors = ShadowLog.getLogsForTag(AsyncRPiTaskRunner::class.java.simpleName)
                    .filter { it.type == Log.ERROR && "Interrupted" in it.msg }
                    .map { it.msg }
                assertEquals(emptyList<String>(), interruptErrors)
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun connectWaitsForTheLateHandshakeOfAConnectThatTimedOut() {
        val finishLateHandshake = CountDownLatch(1)
        val lateConnectionClosed = CountDownLatch(1)
        val connectedWhileBusy = AtomicBoolean()
        mockConstruction(RPiSocketConnection::class.java) { socket, context ->
            `when`(socket.isConnected).thenReturn(true)
            val isLate = context.count == 1
            doAnswer {
                if (isLate) {
                    awaitLikeSocketInput(finishLateHandshake)
                } else {
                    connectedWhileBusy.set(lateConnectionClosed.count > 0)
                }
                null
            }.`when`(socket).connect(HOST, PORT)
            doAnswer {
                if (isLate) lateConnectionClosed.countDown()
                null
            }.`when`(socket).disconnect()
        }.use {
            assertFalse(service.connect(HOST, PORT))
            finishLateHandshake.countDown()

            assertTrue(service.connect(HOST, PORT))

            assertFalse("The Raspberry Pi was still serving the connect that timed out", connectedWhileBusy.get())
        }
    }

    @Test
    fun aDisconnectOfTheLeftStageWhileConnectingKeepsTheNewStageConnectedWithItsPins() {
        // Leaving a stage through its menu disconnects in the background, which can overlap with the next stage.
        service.addPinInterrupt(PIN)
        mockConstruction(RPiSocketConnection::class.java) { socket, _ ->
            `when`(socket.isConnected).thenReturn(true)
            doAnswer {
                service.disconnect()
                null
            }.`when`(socket).connect(HOST, PORT)
        }.use { sockets ->
            assertTrue(service.connect(HOST, PORT))

            val newConnection = sockets.constructed().single()
            assertSame(newConnection, service.connection)
            verify(newConnection).activatePinInterrupt(PIN)
        }
    }

    /** Waits like a blocking socket read, which an interrupt does not end. */
    private fun awaitLikeSocketInput(latch: CountDownLatch) {
        var interrupted = false
        while (latch.count > 0) {
            try {
                latch.await()
            } catch (e: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
    }

    /** The cancelled connect task closes its socket from the main thread once it has stopped waiting. */
    private fun awaitOnMainLooper(latch: CountDownLatch) {
        repeat(MAX_MAIN_LOOPER_POLLS) {
            shadowOf(Looper.getMainLooper()).idle()
            if (latch.await(MAIN_LOOPER_POLL_MS, TimeUnit.MILLISECONDS)) return
        }
        fail("The cancelled connect did not close its socket")
    }

    private fun checkReconnect(disconnectFirst: Boolean) {
        val handshake = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val accepted = AtomicBoolean()
        val previous = mock(RPiSocketConnection::class.java)
        doAnswer {
            // Keep the Pi busy long enough to reject an overlapping handshake.
            handshake.await(500, TimeUnit.MILLISECONDS)
            closed.countDown()
            null
        }.`when`(previous).disconnect()

        mockConstruction(RPiSocketConnection::class.java) { socket, _ ->
            doAnswer {
                accepted.set(closed.count == 0L)
                handshake.countDown()
                null
            }.`when`(socket).connect(HOST, PORT)
            `when`(socket.isConnected).thenAnswer { accepted.get() }
        }.use { sockets ->
            service.connection = previous
            if (disconnectFirst) service.disconnect()

            val connected = service.connect(HOST, PORT)

            verify(sockets.constructed().single()).connect(HOST, PORT)
            assertTrue("The Raspberry Pi was still serving the previous stage", connected)
        }
    }

    companion object {
        private const val HOST = "localhost"
        private const val PORT = 12_345
        private const val PIN = 3
        private const val MAX_MAIN_LOOPER_POLLS = 500
        private const val MAIN_LOOPER_POLL_MS = 10L
    }
}
