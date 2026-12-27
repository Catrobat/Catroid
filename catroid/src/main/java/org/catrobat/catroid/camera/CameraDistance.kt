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

import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** Observes the same CameraX use case that supplies the stage. Never opens a camera. */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
internal class CameraDistance(private val main: Executor) : CameraCaptureSession.CaptureCallback() {
    private val handler = Handler(Looper.getMainLooper())
    private var camera: Camera? = null
    private var geometry: PreviewGeometry? = null
    val preview: Preview = Preview.Builder().also {
        Camera2Interop.Extender(it).setSessionCaptureCallback(this)
    }.build()

    @Volatile
    private var session: FocusSession? = null

    fun bind(value: Camera?) {
        camera = value
        refresh()
    }

    fun setGeometry(value: PreviewGeometry?) {
        if (value != geometry) {
            geometry = value
            refresh()
        }
    }

    private fun refresh() {
        val previous = session
        session = null
        previous?.close()
        val active = camera ?: return
        val mapping = geometry ?: return
        val info = Camera2CameraInfo.from(active.cameraInfo)
        val calibration = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION)
        if (calibration != CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED &&
            calibration != CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE
        ) {
            return
        }
        val limit = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: return
        if (!limit.isFinite() || limit <= 0 ||
            (info.getCameraCharacteristic(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) <= 0
        ) {
            return
        }
        val realtime = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) ==
            CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
        // CameraX 1.4 AfRegionFlipHorizontallyQuirk changes only the requested AF rectangle.
        val flipX = Build.BRAND.equals("samsung", ignoreCase = true) &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
            info.getCameraCharacteristic(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        session = FocusSession(active, mapping, Lens(info.cameraId, limit, realtime, flipX))
    }

    fun distanceAt(stage: CameraStage, x: Double, y: Double): Double =
        session?.read(stage, x, y) ?: DistanceReadings.UNKNOWN

    override fun onCaptureStarted(
        captureSession: CameraCaptureSession,
        request: CaptureRequest,
        timestamp: Long,
        frameNumber: Long
    ) {
        val active = session ?: return
        if (!active.lens.realtime && active.readings.pending != null &&
            captureSession.device.id == active.lens.cameraId
        ) {
            active.readings.frameStarted(frameNumber, SystemClock.elapsedRealtime())
        }
    }

    override fun onCaptureCompleted(
        captureSession: CameraCaptureSession,
        request: CaptureRequest,
        result: TotalCaptureResult
    ) {
        val active = session ?: return
        val pending = active.readings.pending ?: return
        if (captureSession.device.id != active.lens.cameraId) return
        active.capture(pending, result)
    }

    private data class Lens(val cameraId: String, val limit: Float, val realtime: Boolean, val flipX: Boolean)

    private inner class FocusSession(
        val active: Camera,
        val mapping: PreviewGeometry,
        val lens: Lens
    ) : Runnable {
        val readings = DistanceReadings()
        private var metering: DistanceReadings.Request? = null

        // While a script is interested, refresh independently of its polling interval.
        override fun run() {
            if (session !== this) return
            val now = SystemClock.elapsedRealtime()
            readings.pending?.let {
                if (now - it.started >= DistanceReadings.TIMEOUT_MS) fail(it)
            }
            readings.next(now)?.let { start(it) }
            if (readings.hasWork()) scheduleTick()
        }

        private fun scheduleTick() {
            handler.removeCallbacks(this)
            handler.postDelayed(this, DistanceReadings.REFRESH_AFTER_MS)
        }

        private fun fail(request: DistanceReadings.Request) {
            readings.finish(request)
            if (metering === request) releaseFocus()
        }

        fun close() {
            handler.removeCallbacks(this)
            readings.reset()
            releaseFocus()
        }

        private fun releaseFocus() {
            if (metering != null) active.cameraControl.cancelFocusAndMetering()
            metering = null
        }

        fun read(stage: CameraStage, x: Double, y: Double): Double {
            if (active.cameraInfo.cameraState.value?.type != CameraState.Type.OPEN) return DistanceReadings.UNKNOWN
            val point = stage.point(x, y, mapping) ?: return DistanceReadings.UNKNOWN
            val cm = readings.poll(point, SystemClock.elapsedRealtime()) { request ->
                main.execute {
                    if (session === this) {
                        request?.let { start(it) }
                        scheduleTick()
                    }
                }
            }
            return if (session === this) cm else DistanceReadings.UNKNOWN
        }

        private fun start(request: DistanceReadings.Request) {
            if (session !== this || readings.pending !== request) return
            val factory = SurfaceOrientedMeteringPointFactory(1f, 1f, preview)
            val point = factory.createPoint(
                request.point.x.toFloat(), request.point.y.toFloat(), CameraPoint.REGION_SIZE
            )
            val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
                .setAutoCancelDuration(DistanceReadings.TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
            if (active.cameraInfo.cameraState.value?.type != CameraState.Type.OPEN ||
                !active.cameraInfo.isFocusMeteringSupported(action)
            ) {
                fail(request)
                return
            }
            releaseFocus()
            metering = request
            val future = active.cameraControl.startFocusAndMetering(action)
            future.addListener({
                val success = try {
                    future.get().isFocusSuccessful
                } catch (_: CancellationException) {
                    false
                } catch (_: ExecutionException) {
                    false
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    false
                }
                if (success) readings.focused(request) else fail(request)
            }, main)
        }

        fun capture(request: DistanceReadings.Request, result: TotalCaptureResult) {
            if (result[CaptureResult.CONTROL_AF_STATE] != CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                result[CaptureResult.LENS_STATE] == CaptureResult.LENS_STATE_MOVING
            ) {
                return
            }
            val region = result[CaptureResult.CONTROL_AF_REGIONS]?.singleOrNull { it.meteringWeight > 0 } ?: return
            val crop = result[CaptureResult.SCALER_CROP_REGION] ?: return
            val area = FocusRegion(mapping.bufferAspect, crop.bounds(), region.rect.bounds(), lens.flipX)
            val diopters = result[CaptureResult.LENS_FOCUS_DISTANCE] ?: return
            if (diopters > lens.limit) return
            val time = if (lens.realtime) {
                val stamp = result[CaptureResult.SENSOR_TIMESTAMP] ?: return
                TimeUnit.NANOSECONDS.toMillis(stamp)
            } else {
                readings.frameTime(request, result.frameNumber) ?: return
            }
            if (readings.complete(request, diopters, time, area)) {
                // Release the lock between scans, even when the script keeps polling the same point.
                main.execute { if (metering === request) releaseFocus() }
            }
        }
    }

    private fun Rect.bounds() = SensorRect(left, top, right, bottom)
}
