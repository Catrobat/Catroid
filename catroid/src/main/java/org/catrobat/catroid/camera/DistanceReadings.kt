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
package org.catrobat.catroid.camera

/** One AF scan at a time. Never refresh a reading from later frames of the same locked lens. */
internal class DistanceReadings {
    data class Request(val point: CameraPoint, val started: Long)
    private data class Sample(val cm: Double, val time: Long)
    private data class Frame(val number: Long, val time: Long)

    private val samples = linkedMapOf<CameraPoint, Sample>()
    @Volatile
    var pending: Request? = null
        private set
    private var focused: Request? = null
    private var firstFrame: Frame? = null

    @Synchronized
    fun reset() {
        pending = null
        focused = null
        firstFrame = null
        samples.clear()
    }

    fun poll(point: CameraPoint, now: Long, schedule: (Request) -> Unit): Double {
        val cm = read(point, now)
        begin(point, now)?.let(schedule)
        return cm
    }

    @Synchronized
    fun begin(point: CameraPoint, now: Long): Request? {
        pending?.let { if (now - it.started < TIMEOUT_MS) return null }
        // Give other points a turn, but leave time for autofocus before this sample expires.
        samples[point]?.let { if (now - it.time in 0 until REFRESH_AFTER_MS) return null }
        focused = null
        firstFrame = null
        return Request(point, now).also { pending = it }
    }

    @Synchronized
    fun focused(request: Request) {
        if (request === pending) focused = request
    }

    // For cameras whose sensor clock cannot be compared to elapsedRealtime.
    @Synchronized
    fun frameStarted(number: Long, now: Long) {
        if (focused != null && firstFrame == null) firstFrame = Frame(number, now)
    }

    @Synchronized
    fun frameTime(request: Request, number: Long): Long? =
        firstFrame?.takeIf { focused === request && number >= it.number }?.time

    @Synchronized
    fun complete(request: Request, diopters: Float, time: Long): Boolean {
        if (request !== focused || time - request.started !in 0..TIMEOUT_MS) return false
        if (!diopters.isFinite() || diopters <= 0f) return false
        samples[request.point] = Sample(CM_PER_METRE / diopters, time)
        if (samples.size > MAX_POINTS) samples.remove(samples.keys.first())
        pending = null
        focused = null
        return true
    }

    @Synchronized
    fun read(point: CameraPoint, now: Long): Double {
        val sample = samples[point] ?: return UNKNOWN
        return if (now - sample.time in 0..MAX_AGE_MS) sample.cm else UNKNOWN
    }

    companion object {
        private const val CM_PER_METRE = 100.0
        const val UNKNOWN = -1.0
        const val TIMEOUT_MS = 1500L
        private const val REFRESH_AFTER_MS = 50L
        const val MAX_AGE_MS = 500L
        private const val MAX_POINTS = 4
    }
}
