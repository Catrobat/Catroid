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
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.RaspiInterruptScript
import kotlin.concurrent.thread

class RaspberryPiService private constructor() {

    /**
     * Guards [connection], [connectionAddress], [pendingDisconnects] and [interruptPins]: stages also disconnect in
     * the background.
     */
    private val connectionLock = Any()

    @Volatile
    @JvmField
    var connection: RPiSocketConnection? = null

    private var connectionAddress: Pair<String, Int>? = null
    private val pendingDisconnects = mutableMapOf<Pair<String, Int>?, Thread>()
    private val interruptPins = HashSet<Int>()

    val pinInterrupts: Set<Int>
        get() = synchronized(connectionLock) { interruptPins.toSet() }

    private enum class GpioVersionType {
        SMALL_GPIO, BIG_GPIO, COMPUTE_MODULE
    }

    fun addPinInterrupt(pin: Int) {
        synchronized(connectionLock) { interruptPins.add(pin) }
    }

    fun connect(host: String?, port: Int): Boolean {
        if (host == null) {
            Log.e(TAG, "The settings have no Raspberry Pi host")
            return false
        }
        val address = host to port
        // The stage that was left may still disconnect in the background, which clears the registered pins.
        val pins = pinInterrupts
        val previousDisconnect = synchronized(connectionLock) {
            // The connection of an earlier stage is still open if Android destroyed that stage only after a newer
            // stage had started. The pin interrupts belong to the project that connects now, so they stay.
            closeCurrentConnection()
            pendingDisconnects.entries.removeAll { !it.value.isAlive }
            // A socket supplied directly through the public connection field has no recorded address.
            pendingDisconnects[address] ?: pendingDisconnects[null]
        }
        // Connecting can take until its timeout, so it must not keep a disconnect on the main thread waiting.
        // The runner catches the exceptions of connecting, so a connection that failed is not connected.
        val runner = AsyncRPiTaskRunner()
        if (!runner.connect(host, port, pins, previousDisconnect) || !runner.connection.isConnected) return false
        synchronized(connectionLock) {
            connection = runner.connection
            connectionAddress = address
        }
        return true
    }

    fun disconnect() {
        synchronized(connectionLock) {
            closeCurrentConnection()
            interruptPins.clear()
        }
    }

    fun getGpioList(revision: String?): ArrayList<Int> {
        // Compute modules and unknown revisions get the pins of the small header, as in the legacy mode.
        val hasBigHeader = revision != null && GPIO_VERSIONS[revision] == GpioVersionType.BIG_GPIO
        return ArrayList(if (hasBigHeader) BIG_GPIO_PINS else SMALL_GPIO_PINS)
    }

    fun enableRaspberryInterruptPinsForProject(project: Project) {
        // A replaced stage does not disconnect when the newer stage uses the Raspberry Pi too, so the pins of its
        // project are still registered.
        synchronized(connectionLock) { interruptPins.clear() }
        project.sceneList
            .flatMap { scene -> scene.spriteList }
            .flatMap { sprite -> sprite.scriptList }
            .filterIsInstance<RaspiInterruptScript>()
            .forEach { script ->
                val pin = script.pin?.toIntOrNull()
                if (pin == null) {
                    Log.e(TAG, "The interrupt script has no valid pin: ${script.pin}")
                } else {
                    addPinInterrupt(pin)
                }
            }
    }

    fun isValidPin(revision: String?, pinNumber: Int): Boolean = pinNumber in getGpioList(revision)

    /**
     * Closing sends a command to the Raspberry Pi, which Android does not allow on the main thread.
     * Callers hold [connectionLock].
     */
    private fun closeCurrentConnection() {
        // A stage may already have started closing this socket in disconnect().
        val openConnection = connection ?: return
        connection = null
        pendingDisconnects[connectionAddress] = thread(name = DISCONNECT_THREAD_NAME) {
            AsyncRPiTaskRunner.disconnectQuietly(openConnection)
        }
        connectionAddress = null
    }

    companion object {
        private val TAG = RaspberryPiService::class.java.simpleName
        private const val DISCONNECT_THREAD_NAME = "RaspberryPiDisconnect"

        private val SMALL_GPIO_PINS = listOf(3, 5, 7, 8, 10, 11, 12, 13, 15, 16, 18, 19, 21, 22, 23, 24, 26)
        private val BIG_GPIO_PINS = SMALL_GPIO_PINS + listOf(29, 31, 32, 33, 35, 36, 37, 38, 40)

        private val GPIO_VERSIONS = mapOf(
            "900021" to GpioVersionType.BIG_GPIO,
            "900032" to GpioVersionType.BIG_GPIO,
            "900092" to GpioVersionType.BIG_GPIO,
            "900093" to GpioVersionType.BIG_GPIO,
            "9000c1" to GpioVersionType.BIG_GPIO,
            "9020e0" to GpioVersionType.BIG_GPIO,
            "920092" to GpioVersionType.BIG_GPIO,
            "920093" to GpioVersionType.BIG_GPIO,
            "900061" to GpioVersionType.COMPUTE_MODULE,
            "a01040" to GpioVersionType.BIG_GPIO,
            "a01041" to GpioVersionType.BIG_GPIO,
            "a02082" to GpioVersionType.BIG_GPIO,
            "a020a0" to GpioVersionType.COMPUTE_MODULE,
            "a020d3" to GpioVersionType.BIG_GPIO,
            "a02042" to GpioVersionType.BIG_GPIO,
            "a21041" to GpioVersionType.BIG_GPIO,
            "a22042" to GpioVersionType.BIG_GPIO,
            "a22082" to GpioVersionType.BIG_GPIO,
            "a220a0" to GpioVersionType.COMPUTE_MODULE,
            "a32082" to GpioVersionType.BIG_GPIO,
            "a52082" to GpioVersionType.BIG_GPIO,
            "a22083" to GpioVersionType.BIG_GPIO,
            "a02100" to GpioVersionType.COMPUTE_MODULE,
            "a03111" to GpioVersionType.BIG_GPIO,
            "b03111" to GpioVersionType.BIG_GPIO,
            "b03112" to GpioVersionType.BIG_GPIO,
            "b03114" to GpioVersionType.BIG_GPIO,
            "c03111" to GpioVersionType.BIG_GPIO,
            "c03112" to GpioVersionType.BIG_GPIO,
            "c03114" to GpioVersionType.BIG_GPIO,
            "d03114" to GpioVersionType.BIG_GPIO,
            "c03130" to GpioVersionType.BIG_GPIO,
            "0015" to GpioVersionType.BIG_GPIO,
            "0014" to GpioVersionType.BIG_GPIO,
            "0013" to GpioVersionType.BIG_GPIO,
            "0012" to GpioVersionType.BIG_GPIO,
            "0011" to GpioVersionType.COMPUTE_MODULE,
            "0010" to GpioVersionType.BIG_GPIO,
            "000f" to GpioVersionType.SMALL_GPIO,
            "000e" to GpioVersionType.SMALL_GPIO,
            "000d" to GpioVersionType.SMALL_GPIO,
            "0009" to GpioVersionType.SMALL_GPIO,
            "0008" to GpioVersionType.SMALL_GPIO,
            "0007" to GpioVersionType.SMALL_GPIO,
            "0006" to GpioVersionType.SMALL_GPIO,
            "0005" to GpioVersionType.SMALL_GPIO,
            "0004" to GpioVersionType.SMALL_GPIO,
            "0003" to GpioVersionType.SMALL_GPIO,
            "0002" to GpioVersionType.SMALL_GPIO,
            "Beta" to GpioVersionType.SMALL_GPIO
        )

        private val sharedInstance by lazy { RaspberryPiService() }

        @JvmStatic
        fun getInstance(): RaspberryPiService = sharedInstance
    }
}
