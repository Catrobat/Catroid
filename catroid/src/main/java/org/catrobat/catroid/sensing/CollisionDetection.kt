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

package org.catrobat.catroid.sensing

import android.graphics.PointF
import com.badlogic.gdx.math.Intersector
import com.badlogic.gdx.math.Polygon
import com.badlogic.gdx.math.Rectangle
import com.badlogic.gdx.math.Vector2
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.content.Look
import org.catrobat.catroid.content.Project

object CollisionDetection {
    private fun Look.visibleForCollision() = isVisible && isLookVisible

    @JvmStatic
    fun checkCollisionBetweenLooks(firstLook: Look, secondLook: Look): Boolean {
        if (!firstLook.visibleForCollision() || !secondLook.visibleForCollision()) {
            return false
        }
        if (!firstLook.hitbox.overlaps(secondLook.hitbox)) {
            return false
        }
        return checkCollisionBetweenPolygons(firstLook.currentCollisionPolygon, secondLook.currentCollisionPolygon)
    }

    @JvmStatic
    fun checkCollisionBetweenPolygons(first: Array<Polygon>, second: Array<Polygon>): Boolean {
        val firstBoxes = Array(first.size) { first[it].boundingRectangle }
        val secondBoxes = Array(second.size) { second[it].boundingRectangle }
        for (i in first.indices) {
            for (j in second.indices) {
                if (firstBoxes[i].overlaps(secondBoxes[j]) && intersectPolygons(first[i], second[j])) {
                    return true
                }
            }
        }
        return checkCollisionForPolygonsInPolygons(first, second)
    }

    @JvmStatic
    fun intersectPolygons(first: Polygon, second: Polygon): Boolean {
        val vertices = first.transformedVertices
        val start = Vector2()
        val end = Vector2()
        for (i in vertices.indices step 2) {
            val next = (i + 2) % vertices.size
            start.set(vertices[i], vertices[i + 1])
            end.set(vertices[next], vertices[next + 1])
            if (Intersector.intersectSegmentPolygon(start, end, second)) {
                return true
            }
        }
        return false
    }

    @JvmStatic
    fun checkCollisionForPolygonsInPolygons(first: Array<Polygon>, second: Array<Polygon>): Boolean =
        first.any { it.startsInside(second) } || second.any { it.startsInside(first) }

    private fun Polygon.startsInside(polygons: Array<Polygon>): Boolean {
        val vertices = transformedVertices
        return polygons.count { it.contains(vertices[0], vertices[1]) } % 2 != 0
    }

    @JvmStatic
    fun getSecondSpriteNameFromCollisionFormulaString(formula: String, currentProject: Project): String? {
        var index = formula.length
        for (scene in currentProject.sceneList) {
            for (sprite in scene.spriteList) {
                val name = sprite.name
                val start = formula.lastIndexOf(name)
                if (start > 0 && start + name.length == formula.length && start < index) {
                    index = start
                }
            }
        }
        return if (index < formula.length) formula.substring(index) else null
    }

    @JvmStatic
    fun collidesWithEdge(currentCollisionPolygon: Array<Polygon>, screen: Rectangle?): Boolean {
        if (screen == null) {
            return false
        }
        val firstPoint = Vector2()
        val secondPoint = Vector2()
        for (polygon in currentCollisionPolygon) {
            val vertices = polygon.transformedVertices
            val last = vertices.size - 2
            for (i in 0 until last - 2 step 2) {
                val next = i + 2
                firstPoint.set(vertices[i], vertices[i + 1])
                secondPoint.set(vertices[next], vertices[next + 1])
                if (screen.contains(firstPoint) != screen.contains(secondPoint)) {
                    return true
                }
            }
        }
        return false
    }

    @JvmStatic
    @JvmOverloads
    fun collidesWithFinger(
        polygons: Array<Polygon>,
        touchingPoints: ArrayList<PointF>,
        scaleX: Float = 1f,
        scaleY: Float = scaleX
    ): Double {
        val radius = Constants.COLLISION_WITH_FINGER_TOUCH_RADIUS
        val radiusX = radius / scaleX
        val radiusY = radius / scaleY
        val start = Vector2()
        val end = Vector2()
        val center = Vector2()

        for (point in touchingPoints) {
            center.set(point.x * scaleX, point.y * scaleY)
            var containedIn = 0
            for (polygon in polygons) {
                if (!polygon.boundingRectangle.withinReach(point, radiusX, radiusY)) {
                    continue
                }

                if (polygon.intersectsFinger(center, scaleX, scaleY, start, end)) {
                    return 1.0
                }
                if (polygon.contains(point.x, point.y)) {
                    containedIn++
                }
            }
            // Nested polygons alternate between solid regions and transparent holes.
            if (containedIn % 2 != 0) {
                return 1.0
            }
        }
        return 0.0
    }

    private fun Polygon.intersectsFinger(
        center: Vector2,
        scaleX: Float,
        scaleY: Float,
        start: Vector2,
        end: Vector2
    ): Boolean {
        val radius = Constants.COLLISION_WITH_FINGER_TOUCH_RADIUS
        // Test in screen pixels so the finger stays circular even when the stage is stretched.
        val vertices = transformedVertices
        val last = vertices.size - 2
        start.set(vertices[last] * scaleX, vertices[last + 1] * scaleY)
        for (i in vertices.indices step 2) {
            end.set(vertices[i] * scaleX, vertices[i + 1] * scaleY)
            if (Intersector.intersectSegmentCircle(start, end, center, radius * radius)) {
                return true
            }
            start.set(end)
        }
        return false
    }

    private fun Rectangle.withinReach(point: PointF, radiusX: Float, radiusY: Float): Boolean =
        point.x >= x - radiusX && point.x <= x + width + radiusX &&
            point.y >= y - radiusY && point.y <= y + height + radiusY
}
