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
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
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
    }
}
