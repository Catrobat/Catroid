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

import org.catrobat.catroid.common.ScreenModes
import org.catrobat.catroid.utils.Resolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraDistanceTest {
    private val stage = CameraStage(400f, 200f, Resolution(800, 400, 0, 100), Resolution(800, 600))
    private val preview = PreviewGeometry(0.0, 0.0, 1.0, 1.0, 0, false, 4.0 / 3)
    private val point = CameraPoint(0.25, 0.75)

    @Test
    fun stagePixelsRespectLetterboxingAndCenterCrop() {
        val cropped = preview.copy(left = -0.5, width = 2.0)
        assertEquals(CameraPoint(0.5, 0.5), stage.point(0.0, 0.0, cropped))
        assertEquals(CameraPoint(0.625, 0.25), stage.point(100.0, 75.0, cropped))
        assertEquals(point, stage.point(-100.0, -75.0, preview))
    }

    @Test
    fun undoesDisplayMirrorBeforeSensorRotation() {
        fun map(rotation: Int, mirror: Boolean = false) =
            stage.point(-100.0, -75.0, preview.copy(rotation = rotation, mirrored = mirror))

        assertEquals(CameraPoint(0.75, 0.75), map(90))
        assertEquals(CameraPoint(0.75, 0.25), map(180))
        assertEquals(CameraPoint(0.25, 0.25), map(270))
        assertEquals(CameraPoint(0.75, 0.25), map(90, true))
        assertEquals(point, map(270, true))
    }

    @Test
    fun centerCropUsesTheRotatedBufferAndNeverShrinksEitherAxis() {
        for (rotation in listOf(90, 270)) {
            assertEquals(4f / 3 to 1f, previewScale(640, 480, rotation, 270, 480))
            assertEquals(1f to 4f / 3, previewScale(640, 480, rotation, 300, 300))
        }
        assertEquals(1f to 4f / 3, previewScale(640, 480, 0, 480, 270))
        assertEquals(1f to 1f, previewScale(640, 480, 180, 400, 300))
    }

    @Test
    fun landscapeComputeMatchesTheStageForCroppedRearAndMirroredFrontCameras() {
        val size = Resolution(1920, 1080)
        val playing = CameraStage(1920f, 1080f, size, size)
        val dialog = CameraStage.forCompute(size, size.flipToPortrait(), ScreenModes.STRETCH)
        val landscape = preview.copy(top = -0.125, height = 1.25)
        val portrait = preview.copy(left = -0.125, width = 1.25)
        for (front in listOf(false, true)) {
            val upright = portrait.copy(rotation = if (front) 270 else 90, mirrored = front)
            val actual = checkNotNull(dialog.point(480.0, -270.0, upright))
            val expected = checkNotNull(playing.point(480.0, -270.0, landscape.copy(mirrored = front)))
            assertEquals(expected.x, actual.x, 0.00001)
            assertEquals(expected.y, actual.y, 0.00001)
        }
        assertNull(dialog.point(0.0, 541.0, portrait))
        val screen = Resolution(1080, 1920)
        val upright = CameraStage.forCompute(screen, screen, ScreenModes.STRETCH)
        assertEquals(point, upright.point(-270.0, -480.0, preview))
    }

    @Test
    fun computeMatchesTheFittedViewportOnALongerScreen() {
        val size = Resolution(1080, 1920)
        val screen = Resolution(1080, 2340)
        val playing = CameraStage(1080f, 1920f, Resolution(1080, 1920, 0, 210), screen)
        val dialog = CameraStage.forCompute(size, screen, ScreenModes.MAXIMIZE)
        val upright = preview.copy(rotation = 90, left = -0.3125, width = 1.625)
        assertEquals(playing.point(360.0, 480.0, upright), dialog.point(360.0, 480.0, upright))
    }

    @Test
    fun landscapeComputeMatchesBothScreenModesWithDifferentScreenAndProjectAspects() {
        val project = Resolution(1920, 1080)
        val screen = Resolution(2340, 1080)
        val fitted = Resolution(1920, 1080, 210, 0)
        val landscape = preview.copy(top = -0.3125, height = 1.625)
        val portrait = preview.copy(left = -0.3125, width = 1.625)
        for (mode in ScreenModes.values()) {
            val viewport = if (mode == ScreenModes.MAXIMIZE) fitted else screen
            val playing = CameraStage(1920f, 1080f, viewport, screen)
            val dialog = CameraStage.forCompute(project, screen.flipToPortrait(), mode)
            for (front in listOf(false, true)) {
                val upright = portrait.copy(rotation = if (front) 270 else 90, mirrored = front)
                val actual = checkNotNull(dialog.point(480.0, -360.0, upright))
                val expected = checkNotNull(playing.point(480.0, -360.0, landscape.copy(mirrored = front)))
                assertEquals(expected.x, actual.x, 0.00001)
                assertEquals(expected.y, actual.y, 0.00001)
            }
        }
    }

    @Test
    fun rejectsInvalidCoordinatesAndUncoveredPixels() {
        for (x in listOf(Double.NaN, Double.POSITIVE_INFINITY, -201.0, 200.01)) {
            assertNull(stage.point(x, 0.0, preview))
        }
        assertNull(stage.point(0.0, -101.0, preview))
        assertNull(stage.point(180.0, 0.0, preview.copy(width = 0.8)))
        assertNull(stage.point(0.0, 0.0, preview.copy(width = 0.0)))
        assertNull(stage.point(0.0, 0.0, preview.copy(rotation = 45)))
    }

    @Test
    fun verifiesReportedRegionAgainstPreviewCropWithinSensorCrop() {
        val crop = SensorRect(100, 200, 4100, 3200)
        // 16:9 preview discards 375 sensor rows at both top and bottom.
        val expected = SensorRect(1040, 2200, 1160, 2320)
        assertEquals(true, point in FocusRegion(16.0 / 9, crop, expected))
        assertEquals(false, point in FocusRegion(4.0 / 3, crop, expected))
        assertEquals(false, point in FocusRegion(16.0 / 9, crop, crop))
        assertEquals(false, point in FocusRegion(16.0 / 9, crop, SensorRect(0, 0, 100, 100)))
    }

    @Test
    fun onlyAConfirmedRequestCanSupplyOneFreshReadingForItsOwnPoint() {
        val readings = DistanceReadings()
        val request = checkNotNull(readings.begin(point, 1000))
        assertNull(readings.begin(point, 1100))
        readings.complete(request, 4f, 1200)
        assertEquals(-1.0, readings.read(point, 1200), 0.0)
        readings.focused(request)
        readings.complete(request, 4f, 1250)
        assertEquals(25.0, readings.read(point, 1300), 0.0)
        assertEquals(-1.0, readings.read(CameraPoint(0.75, 0.25), 1300), 0.0)
        readings.complete(request, 4f, 1800)
        assertEquals(-1.0, readings.read(point, 1800), 0.0)
    }

    @Test
    fun pollingDuringRepeatedScansKeepsReturningFreshMeasurements() {
        val readings = DistanceReadings()
        var scan: DistanceReadings.Request? = null
        fun poll(now: Long) = readings.poll(point, now) {
            assertNull("Only one scan may run", scan)
            scan = it
        }
        assertEquals(-1.0, poll(0), 0.0)
        // The script polls every 100 ms. Each successful scan takes 350 ms.
        var expected = -1.0
        for (now in 100L..3000L step 100L) {
            val request = scan
            if (request != null && now - request.started >= 350) {
                val diopters = if (expected == 25.0) 2f else 4f
                readings.focused(request)
                readings.complete(request, diopters, request.started + 350)
                expected = 100.0 / diopters
                scan = null
            }
            assertEquals("Reading at $now ms", expected, poll(now), 0.0)
        }
    }

    @Test
    fun anUnfinishedRefreshCannotExtendThePreviousMeasurement() {
        val readings = DistanceReadings()
        val request = checkNotNull(readings.begin(point, 0))
        readings.focused(request)
        readings.complete(request, 4f, 300)
        val scans = mutableListOf<DistanceReadings.Request>()
        for (now in listOf(300L, 400L, 800L)) {
            assertEquals(25.0, readings.poll(point, now) { it?.let(scans::add) }, 0.0)
        }
        assertEquals(400L, scans.single().started)
        assertEquals(-1.0, readings.poll(point, 801) { it?.let(scans::add) }, 0.0)
        assertEquals(1, scans.size)
    }

    @Test
    fun independentCameraClockUsesFirstFrameAfterFocusWithoutRenewingIt() {
        val readings = DistanceReadings()
        val request = checkNotNull(readings.begin(point, 0))
        readings.frameStarted(1, 200)
        readings.focused(request)
        assertNull(readings.frameTime(request, 1))
        readings.frameStarted(2, 400)
        readings.frameStarted(3, 440)
        assertNull(readings.frameTime(request, 1))
        val time = checkNotNull(readings.frameTime(request, 3))
        assertEquals(400L, time)
        readings.complete(request, 4f, time)
        assertEquals(25.0, readings.read(point, 800), 0.0)
        assertEquals(-1.0, readings.read(point, 901), 0.0)
        assertNull(readings.frameTime(request, 3))
    }

    @Test
    fun twoPointsReadInTheSameOrderBothReceiveMeasurements() {
        val readings = DistanceReadings()
        val other = CameraPoint(0.75, 0.25)
        val measured = mutableSetOf<CameraPoint>()
        for (now in 0L..3000L step 100L) {
            finishScan(readings, now)
            for (p in listOf(point, other)) {
                if (readings.poll(p, now) {} >= 0) measured += p
            }
        }
        assertEquals(setOf(point, other), measured)
    }

    @Test
    fun sixContinuouslyPolledPointsTakeTurnsEvenWithIdenticalReadTimes() {
        val readings = DistanceReadings()
        val points = (1..6).map { CameraPoint(it / 8.0, 0.5) }
        val scans = mutableListOf<CameraPoint>()
        for (now in 0L..4800L step 100L) {
            finishScan(readings, now)
            points.forEach { readings.poll(it, now) {} }
            readings.next(now)
            readings.pending?.takeIf { it.started == now }?.let { scans.add(it.point) }
        }
        assertEquals(points + points, scans.take(12))
    }

    @Test
    fun aStreamOfNewPointsCannotStarveAContinuouslyRequestedPoint() {
        // Also cover a swipe that loops back to old positions before they expire.
        for (positions in listOf(30, 16)) {
            val readings = DistanceReadings()
            val fixedScans = mutableListOf<Long>()
            for (now in 0L..10_000L step 100L) {
                finishScan(readings, now)
                readings.poll(point, now) {}
                val moving = CameraPoint(0.05 + (now / 100 % positions) * 0.03, 0.25)
                readings.poll(moving, now) {}
                val scan = readings.pending
                if (scan?.started == now && scan.point == point) fixedScans.add(now)
            }
            // Each scan takes four polling intervals. The fixed point should get every other turn.
            assertEquals((0L..10_000L step 800L).toList(), fixedScans)
        }
    }

    @Test
    fun aFreshFinalFrameDoesNotPreventRestartAfterIdle() {
        val readings = DistanceReadings()
        readings.finish(checkNotNull(readings.begin(point, 0)))
        val last = checkNotNull(readings.next(1800))
        readings.focused(last)
        readings.complete(last, 4f, 2020)
        assertNull(readings.next(2030))
        assertEquals(false, readings.hasWork())

        var restarts = 0
        assertEquals(25.0, readings.poll(point, 2040) { restarts++ }, 0.0)
        readings.poll(point, 2050) { restarts++ }
        assertEquals(1, restarts)
        assertEquals(point, readings.next(2090)?.point)
    }

    private fun finishScan(readings: DistanceReadings, now: Long) {
        val scan = readings.pending ?: return
        if (now - scan.started >= 350) {
            readings.focused(scan)
            readings.complete(scan, 4f, scan.started + 350)
        }
    }

    @Test
    fun glViewportOffsetIsMeasuredFromTheBottom() {
        val asymmetric = CameraStage(400f, 200f, Resolution(800, 400, 0, 50), Resolution(800, 800))
        assertEquals(CameraPoint(0.5, 0.6875), asymmetric.point(0.0, 0.0, preview))
    }

    @Test
    fun oncePerSecondStillGetsFreshResultsAndIdleScanningEnds() {
        val readings = DistanceReadings()
        assertEquals(-1.0, readings.poll(point, 0) {}, 0.0)
        for (now in 50L..5000L step 50L) {
            finishScan(readings, now)
            readings.next(now)
            if (now == 1000L || now == 2000L) {
                assertEquals(25.0, readings.poll(point, now) {}, 0.0)
            }
        }
        assertEquals(false, readings.hasWork())
        assertEquals(-1.0, readings.read(point, 5000), 0.0)
    }

    @Test
    fun failedFocusYieldsToTheWaitingPointAndLateFailureCannotCancelIt() {
        val readings = DistanceReadings()
        val other = CameraPoint(0.75, 0.25)
        val failed = checkNotNull(readings.begin(point, 0))
        assertNull(readings.begin(other, 10))
        readings.finish(failed)
        val second = checkNotNull(readings.next(50))
        assertEquals(other, second.point)
        readings.finish(failed)
        assertEquals(second, readings.pending)
        readings.reset()
        assertNull(readings.next(100))
    }

    @Test
    fun movingPointMustStayWithinTheReportedMeteringRegion() {
        val readings = DistanceReadings()
        val request = checkNotNull(readings.begin(point, 0))
        val crop = SensorRect(0, 0, 1000, 1000)
        val region = SensorRect(730, 730, 770, 770)
        readings.focused(request)
        assertEquals(false, readings.complete(request, 4f, 300, FocusRegion(1.0, crop, region)))
        assertEquals(true, readings.complete(request, 4f, 300, FocusRegion(1.0, crop, region, flipX = true)))
        assertEquals(25.0, readings.read(point.copy(x = 0.251), 310), 0.0)
        assertEquals(-1.0, readings.read(point.copy(x = 0.271), 310), 0.0)
        assertEquals(-1.0, readings.read(point.copy(x = 0.251), 801), 0.0)
    }

    @Test
    fun resettingDiscardsLateFramesEvenForTheSameCoordinate() {
        val readings = DistanceReadings()
        val old = checkNotNull(readings.begin(point, 1000))
        readings.reset()
        val current = checkNotNull(readings.begin(point, 1100))
        readings.focused(old)
        readings.complete(old, 2f, 1150)
        assertEquals(-1.0, readings.read(point, 1150), 0.0)
        readings.focused(current)
        readings.complete(current, 2f, 1200)
        assertEquals(50.0, readings.read(point, 1200), 0.0)
        readings.reset()
        assertEquals(-1.0, readings.read(point, 1201), 0.0)
    }

    @Test
    fun infinityInvalidLensValuesAndOldFramesGiveNoEstimate() {
        for (value in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, 2f)) {
            val readings = DistanceReadings()
            val request = checkNotNull(readings.begin(point, 1000))
            readings.focused(request)
            val time = if (value == 2f) 5000L else 1200L
            readings.complete(request, value, time)
            assertEquals(-1.0, readings.read(point, time), 0.0)
        }
    }
}
