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

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify

class RaspberryPiServiceTest {

    private val service = RaspberryPiService.getInstance()

    @After
    fun tearDown() {
        service.connection = null
        // Without a connection, disconnect() only clears the pin interrupts.
        service.disconnect()
    }

    @Test
    fun testConnectClosesTheConnectionOfAnEarlierStage() {
        // A stage that Android destroys only after a newer stage has started does not always disconnect.
        val earlierConnection = mock(RPiSocketConnection::class.java)
        service.connection = earlierConnection

        service.connect(HOST, PORT)

        verify(earlierConnection, timeout(CLOSE_TIMEOUT_MS)).disconnect()
    }

    @Test
    fun testConnectKeepsThePinInterruptsOfTheConnectingProject() {
        // The stage registers the pins of its project before it connects.
        service.connection = mock(RPiSocketConnection::class.java)
        service.addPinInterrupt(PIN)

        service.connect(HOST, PORT)

        assertEquals(setOf(PIN), service.pinInterrupts)
    }

    companion object {
        private const val HOST = "localhost"
        private const val PORT = 1
        private const val PIN = 3
        private const val CLOSE_TIMEOUT_MS = 1000L
    }
}
