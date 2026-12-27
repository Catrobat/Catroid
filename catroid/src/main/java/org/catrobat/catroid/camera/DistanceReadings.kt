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
    private data class Sample(val cm: Double, val time: Long, val region: FocusRegion?)
    private data class Target(
        var point: CameraPoint,
        var lastRead: Long,
        var lastScan: Long = -1L,
        var previousRead: Long = -1L
    )
    private data class Frame(val number: Long, val time: Long)

    private val targets = ArrayDeque<Target>()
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
        targets.clear()
    }

    @Synchronized
    fun poll(point: CameraPoint, now: Long, schedule: (Request?) -> Unit): Double {
        val value = read(point, now)
        val idle = !hasWork()
        val request = begin(point, now)
        // The last frame can still be fresh after the refresh loop stopped.
        if (idle || request != null) schedule(request)
        return value
    }

    @Synchronized
    fun begin(point: CameraPoint, now: Long): Request? {
        // Nearby motion updates the scan target. Only a verified region permits sharing a result.
        val target = targets.firstOrNull { it.point.near(point) }
        if (target != null) {
            target.point = point
            if (target.lastRead != now) target.previousRead = target.lastRead
            target.lastRead = now
        } else {
            targets.add(Target(point, now))
        }
        return next(now)
    }

    @Synchronized
    fun next(now: Long): Request? {
        if (pending != null) return null
        targets.removeAll { now - it.lastRead >= INTEREST_MS }
        // New positions join the tail. Keep the active point at the head until its scan finishes.
        repeat(targets.size) {
            val target = targets.first()
            if (target.ready(now)) {
                target.lastScan = now
                return Request(target.point, now).also { pending = it }
            }
            rotateTargets()
        }
        return null
    }

    private fun Target.ready(now: Long): Boolean {
        if (lastScan >= 0 && now - lastScan < RETRY_MS) return false
        val sample = samples[point] ?: return true
        return now - sample.time !in 0 until REFRESH_AFTER_MS
    }

    private fun rotateTargets() {
        targets.addLast(targets.removeFirst())
    }

    @Synchronized
    fun hasWork() = targets.isNotEmpty() || pending != null

    @Synchronized
    fun finish(request: Request) {
        if (pending !== request) return
        val scanned = targets.first()
        rotateTargets()
        // A swipe can queue many transient positions, even revisiting old ones. After one
        // such scan, let the first point polled twice during that scan take its turn.
        if (scanned.previousRead <= request.started) {
            val waiting = targets.indexOfFirst { it.previousRead > request.started }
            if (waiting > 0) targets.addFirst(targets.removeAt(waiting))
        }
        pending = null
        focused = null
        firstFrame = null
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
    fun complete(request: Request, diopters: Float, time: Long, region: FocusRegion? = null): Boolean {
        if (request !== focused || time - request.started !in 0..TIMEOUT_MS) return false
        if (!diopters.isFinite() || diopters <= 0f) return false
        if (region != null && request.point !in region) return false
        samples.remove(request.point)
        samples[request.point] = Sample(CM_PER_METRE / diopters, time, region)
        if (samples.size > MAX_SAMPLES) samples.remove(samples.keys.first())
        finish(request)
        return true
    }

    @Synchronized
    fun read(point: CameraPoint, now: Long): Double {
        return samples.entries.lastOrNull { (target, sample) ->
            now - sample.time in 0..MAX_AGE_MS && (target == point || sample.region?.contains(point) == true)
        }?.value?.cm ?: UNKNOWN
    }

    companion object {
        private const val CM_PER_METRE = 100.0
        const val UNKNOWN = -1.0
        const val TIMEOUT_MS = 1500L
        const val REFRESH_AFTER_MS = 50L
        private const val RETRY_MS = 150L
        private const val INTEREST_MS = 2000L
        const val MAX_AGE_MS = 500L
        private const val MAX_SAMPLES = 4
    }
}
