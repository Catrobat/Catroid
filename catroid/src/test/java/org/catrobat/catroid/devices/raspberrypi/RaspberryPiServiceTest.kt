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

import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.RaspiInterruptScript
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.mockito.Mockito.withSettings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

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

    @Test
    fun testDisconnectClosesTheConnectionOnAnotherThread() {
        // Closing sends "quit" and waits for the answer of the Raspberry Pi, and stages disconnect on the main thread.
        val callingThread = Thread.currentThread()
        val closingThread = AtomicReference<Thread>()
        val closed = CountDownLatch(1)
        val openConnection = mock(RPiSocketConnection::class.java)
        doAnswer {
            closingThread.set(Thread.currentThread())
            closed.countDown()
            null
        }.`when`(openConnection).disconnect()
        service.connection = openConnection
        service.addPinInterrupt(PIN)

        service.disconnect()

        assertTrue(closed.await(CLOSE_TIMEOUT_MS, TimeUnit.MILLISECONDS))
        assertNotSame(callingThread, closingThread.get())
        assertNull(service.connection)
        assertEquals(emptySet<Int>(), service.pinInterrupts)
    }

    @Test
    fun testDisconnectsAtTheSameTimeCloseTheConnectionOnce() {
        // Leaving the stage through its menu disconnects on a background thread and, when Android destroys the stage,
        // on the main thread too. The overlap cannot be forced, so many rounds give it many chances to happen.
        val closes = AtomicInteger()
        val openConnection = mock(RPiSocketConnection::class.java, withSettings().stubOnly())
        doAnswer { closes.incrementAndGet() }.`when`(openConnection).disconnect()

        repeat(OVERLAP_ROUNDS) {
            service.connection = openConnection
            val ready = AtomicInteger()
            val disconnects = List(2) {
                thread {
                    ready.incrementAndGet()
                    while (ready.get() < 2) Thread.yield()
                    service.disconnect()
                }
            }
            disconnects.forEach { it.join() }
        }
        joinDisconnectThreads()

        assertEquals(OVERLAP_ROUNDS, closes.get())
    }

    @Test
    fun testAConnectionWhoseHandshakeFailedHalfwayDoesNotCrashTheAppWhenItCloses() {
        // Such a connection counts as connected but has no receiver thread yet, which disconnecting expects.
        val openConnection = mock(RPiSocketConnection::class.java)
        doThrow(NullPointerException()).`when`(openConnection).disconnect()
        service.connection = openConnection
        val uncaughtException = AtomicReference<Throwable>()
        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, exception -> uncaughtException.set(exception) }

        try {
            service.disconnect()
            joinDisconnectThreads()
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(originalHandler)
        }

        verify(openConnection).disconnect()
        assertNull(uncaughtException.get())
    }

    @Test
    fun testEnablingThePinInterruptsOfAProjectDropsThePinsOfAnEarlierProject() {
        // A replaced stage does not disconnect when the newer stage uses the Raspberry Pi too, so its pins stay.
        service.addPinInterrupt(EARLIER_PROJECT_PIN)

        service.enableRaspberryInterruptPinsForProject(createProjectWithInterruptPin(PIN))

        assertEquals(setOf(PIN), service.pinInterrupts)
    }

    private fun joinDisconnectThreads() {
        Thread.getAllStackTraces().keys
            .filter { it.name == DISCONNECT_THREAD_NAME }
            .forEach { it.join(CLOSE_TIMEOUT_MS) }
    }

    private fun createProjectWithInterruptPin(pin: Int): Project {
        val project = Project()
        val sprite = Sprite("sprite")
        sprite.addScript(RaspiInterruptScript(pin.toString(), PIN_EVENT))
        val scene = Scene("scene", project)
        scene.addSprite(sprite)
        project.addScene(scene)
        return project
    }

    companion object {
        private const val HOST = "localhost"
        private const val PORT = 1
        private const val PIN = 3
        private const val EARLIER_PROJECT_PIN = 29
        private const val PIN_EVENT = "pressed"
        private const val CLOSE_TIMEOUT_MS = 1000L
        private const val OVERLAP_ROUNDS = 500
        private const val DISCONNECT_THREAD_NAME = "RaspberryPiDisconnect"
    }
}
