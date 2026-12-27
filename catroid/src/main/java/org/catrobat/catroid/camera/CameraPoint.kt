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
import kotlin.math.abs
import kotlin.math.min

private const val CENTER = 0.5
private const val FULL_TURN = 360
private const val QUARTER_TURN = 90
private const val MAX_REGION = 0.10

/** The visible stage rectangle in GL pixels, including any letterboxing. */
class CameraStage @JvmOverloads constructor(
    private val virtualWidth: Float,
    private val virtualHeight: Float,
    private val viewport: Resolution,
    private val screen: Resolution,
    private val rotateClockwise: Boolean = false
) {
    internal fun point(x: Double, y: Double, preview: PreviewGeometry): CameraPoint? {
        if (virtualWidth <= 0 || virtualHeight <= 0) return null
        if (abs(x) > virtualWidth / 2 || abs(y) > virtualHeight / 2) return null
        val u = (viewport.offsetX + (CENTER + x / virtualWidth) * viewport.width) / screen.width
        val v = 1.0 - (viewport.offsetY + (CENTER + y / virtualHeight) * viewport.height) / screen.height
        return if (rotateClockwise) preview.toBuffer(1 - v, u) else preview.toBuffer(u, v)
    }

    internal companion object {
        // Match the stage viewport before turning landscape coordinates into the portrait editor.
        fun forCompute(size: Resolution, display: Resolution, mode: ScreenModes): CameraStage {
            val screen = display.flipToFit(size)
            val viewport = if (mode == ScreenModes.MAXIMIZE) size.resizeToFit(screen) else screen
            return CameraStage(
                size.width.toFloat(), size.height.toFloat(), viewport, screen, rotateClockwise = size.width > size.height
            )
        }
    }
}

/** Transformed SurfaceView bounds relative to the stage view, in units of its width and height. */
internal data class PreviewGeometry(
    val left: Double,
    val top: Double,
    val width: Double,
    val height: Double,
    val rotation: Int,
    val mirrored: Boolean,
    val bufferAspect: Double
) {
    fun toBuffer(u: Double, v: Double): CameraPoint? {
        if (width <= 0 || height <= 0) return null
        if (u !in 0.0..1.0 || v !in 0.0..1.0) return null
        val horizontal = (u - left) / width
        val x = if (mirrored) 1 - horizontal else horizontal
        val y = (v - top) / height
        if (x !in 0.0..1.0 || y !in 0.0..1.0) return null
        return when (rotation) {
            0 -> CameraPoint(x, y)
            QUARTER_TURN -> CameraPoint(y, 1 - x)
            2 * QUARTER_TURN -> CameraPoint(1 - x, 1 - y)
            FULL_TURN - QUARTER_TURN -> CameraPoint(1 - y, x)
            else -> null
        }
    }
}

internal data class SensorRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

internal data class CameraPoint(val x: Double, val y: Double) {
    companion object {
        const val REGION_SIZE = 0.05f
    }
}

internal fun CameraPoint.near(other: CameraPoint) =
    abs(x - other.x) < CameraPoint.REGION_SIZE / 2 && abs(y - other.y) < CameraPoint.REGION_SIZE / 2

// The reported AF region lives in sensor coordinates, including CameraX's Samsung correction.
internal class FocusRegion(
    aspect: Double,
    private val crop: SensorRect,
    private val region: SensorRect,
    private val flipX: Boolean = false
) {
    private val width = min(crop.width.toDouble(), crop.height * aspect)
    private val height = min(crop.height.toDouble(), crop.width / aspect)

    operator fun contains(point: CameraPoint): Boolean {
        val x = if (flipX) 1 - point.x else point.x
        val sensorX = crop.left + crop.width / 2.0 + (x - CENTER) * width
        val sensorY = crop.top + crop.height / 2.0 + (point.y - CENTER) * height
        return region.width in 1..(crop.width * MAX_REGION).toInt() &&
            region.height in 1..(crop.height * MAX_REGION).toInt() &&
            sensorX >= region.left && sensorX < region.right && sensorY >= region.top && sensorY < region.bottom
    }
}
