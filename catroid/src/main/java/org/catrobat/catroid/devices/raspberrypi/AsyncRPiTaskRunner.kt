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

import android.os.AsyncTask
import android.util.Log
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class AsyncRPiTaskRunner {

    val connection = RPiSocketConnection()

    /**
     * Returns whether connecting finished in time. Whether the Raspberry Pi accepted the connection is up to
     * [RPiSocketConnection.isConnected].
     */
    @Suppress("TooGenericExceptionCaught")
    fun connect(host: String?, port: Int, interruptPins: Set<Int>, previousDisconnect: Thread? = null): Boolean {
        val task = AsyncConnectTask(connection, host, port, interruptPins, previousDisconnect)
        try {
            task.execute().get(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            return true
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: TimeoutException) {
            Log.e(TAG, "RPi connecting took too long", e)
        } catch (e: Exception) {
            // The service treats a connect that fails in any way as not connected instead of passing on an exception.
            Log.e(TAG, "RPi connecting failed", e)
        }
        task.cancel(true)
        return false
    }

    private class AsyncConnectTask(
        private val connection: RPiSocketConnection,
        private val host: String?,
        private val port: Int,
        private val interruptPins: Set<Int>,
        private val previousDisconnect: Thread?
    ) : AsyncTask<Unit, Unit, Boolean>() {

        override fun doInBackground(vararg params: Unit?): Boolean {
            val connected = connect()
            // A handshake already in socket I/O may finish after the caller timed out. Android runs these tasks one
            // after another, so the next connect waits until this one has released the Pi again.
            if (isCancelled) disconnectQuietly(connection)
            return connected
        }

        @Suppress("TooGenericExceptionCaught")
        private fun connect(): Boolean {
            try {
                // The Pi serves one client. The caller's timeout also bounds this wait.
                previousDisconnect?.join()
                if (isCancelled) return false
                connection.connect(host, port)
                interruptPins.forEach { pin -> connection.activatePinInterrupt(pin) }
                return true
            } catch (e: InterruptedException) {
                // The caller timed out and cancelled this task, so it does not connect any more.
                Thread.currentThread().interrupt()
            } catch (e: UnknownHostException) {
                Log.e(TAG, "RPi: Host not found!", e)
            } catch (e: ConnectException) {
                Log.e(TAG, "RPi: Could not connect!", e)
            } catch (e: SocketTimeoutException) {
                Log.e(TAG, "RPi: Connection timeout!", e)
            } catch (e: Exception) {
                // RPiSocketConnection.connect declares Exception, and an exception that leaves doInBackground
                // crashes the app.
                Log.e(TAG, "Exception during connect", e)
            }
            return false
        }

        override fun onCancelled(result: Boolean?) {
            // The caller may also time out right after the check in doInBackground.
            AsyncTask.THREAD_POOL_EXECUTOR.execute { disconnectQuietly(connection) }
        }
    }

    companion object {
        private val TAG: String = AsyncRPiTaskRunner::class.java.simpleName
        private const val CONNECT_TIMEOUT_MS = 2000L

        @Suppress("TooGenericExceptionCaught")
        internal fun disconnectQuietly(connection: RPiSocketConnection) {
            try {
                connection.disconnect()
            } catch (e: Exception) {
                // Besides IOException, disconnecting throws a NullPointerException after a handshake that failed
                // halfway, which would crash the app from a background thread.
                Log.e(TAG, "RPi: Exception during disconnect", e)
            }
        }
    }
}
