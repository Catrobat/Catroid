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

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.PointF
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.util.Pair
import ar.com.hjg.pngj.PngjInputException
import com.badlogic.gdx.math.Polygon
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.utils.ImageEditing
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

class CollisionInformation(private val lookData: LookData) {

    /** Null until the polygons are loaded or calculated; empty if the look file can't be decoded. */
    @JvmField
    var collisionPolygons: Array<Polygon>? = null

    @JvmField
    var collisionPolygonCalculationThread: Thread? = null

    private var isCalculationThreadCancelled = true

    var leftBubblePos: Pair<Int, Int>? = null
        private set

    var rightBubblePos: Pair<Int, Int>? = null
        private set

    /** Also true for an image without bubble positions, so that its bubble does not decode it at every draw. */
    private var hasCalculatedBubblePositions = false

    fun calculate() {
        isCalculationThreadCancelled = false
        val thread = Thread(CollisionPolygonCreationTask(lookData))
        collisionPolygonCalculationThread = thread
        thread.start()
    }

    fun getNumberOfVertices(): Int = countVertices(collisionPolygons.orEmpty())

    fun calculateBubblePositions() {
        if (hasCalculatedBubblePositions) {
            return
        }
        val path = lookData.file?.absolutePath ?: return
        hasCalculatedBubblePositions = true
        val bitmap = BitmapFactory.decodeFile(path)
        if (bitmap == null) {
            Log.w(TAG, "Cannot decode the look file $path, so it has no bubble positions.")
            return
        }
        calculateBubblePositionsFromBitmap(bitmap)
    }

    /**
     * Puts the bubbles at the right-most and the left-most opaque pixel of the top-most row that
     * has one, relative to the image center. Column 0 is not checked.
     */
    @VisibleForTesting
    fun calculateBubblePositionsFromBitmap(bitmap: Bitmap) {
        if (rightBubblePos != null) {
            return
        }

        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        fun isOpaque(x: Int, y: Int) = !ImageEditing.isPixelTransparent(pixels, width, x, y)

        val centerX = width / 2
        val centerY = height / 2

        for (y in 0 until height) {
            val rightX = (width - 1 downTo 1).firstOrNull { isOpaque(it, y) } ?: continue
            val leftX = (1..rightX).firstOrNull { isOpaque(it, y) } ?: rightX
            rightBubblePos = Pair(rightX - centerX, centerY - y)
            leftBubblePos = Pair(leftX - centerX, centerY - y)
            return
        }
    }

    fun loadCollisionPolygon() {
        isCalculationThreadCancelled = false
        val path = lookData.file?.absolutePath
        val mimeType = path?.let { lookData.imageMimeType }

        if (path == null || mimeType == null) {
            Log.w(TAG, "Cannot decode the look file $path, so it has no collision polygons.")
            collisionPolygons = emptyArray()
            return
        }

        if (mimeType != PNG_MIME_TYPE) {
            collisionPolygons = createHitboxPolygonsFromFile(path)
            return
        }

        val polygonsFromMetadata = getCollisionPolygonFromPNGMeta(path)
        collisionPolygons = polygonsFromMetadata

        if (polygonsFromMetadata.isEmpty()) {
            createCollisionPolygon(path)
        }
    }

    private fun createCollisionPolygon(path: String) {
        Log.i(TAG, "No Collision information from PNG file, creating new one.")
        if (isCalculationThreadCancelled) {
            return
        }

        val boundingPolygons = createBoundingPolygonVertices(path, lookData)
        if (boundingPolygons.isEmpty()) {
            return
        }

        var epsilon = Constants.COLLISION_POLYGON_CREATION_EPSILON
        var polygons: Array<Polygon>
        do {
            if (isCalculationThreadCancelled) {
                return
            }
            polygons = simplifyPolygons(boundingPolygons, epsilon) ?: return
            collisionPolygons = polygons
            epsilon *= EPSILON_GROWTH_FACTOR
        } while (countVertices(polygons) > Constants.COLLISION_VERTEX_LIMIT)

        if (polygons.isEmpty()) {
            polygons = createHitboxPolygonsFromFile(path)
            collisionPolygons = polygons
        }

        if (isCalculationThreadCancelled || !lookData.isValid) {
            return
        }

        writeCollisionVerticesToPNGMeta(polygons, path)
        Log.i(TAG_COLLISION_POLYGON, "Polygon size of look ${lookData.name}: ${countVertices(polygons)}")
    }

    /** Returns null if the calculation was cancelled in between. */
    private fun simplifyPolygons(
        boundingPolygons: List<List<CollisionPolygonVertex>>,
        epsilon: Float
    ): Array<Polygon>? {
        val simplifiedPolygons = ArrayList<Polygon>()
        for (boundingPolygon in boundingPolygons) {
            if (isCalculationThreadCancelled) {
                return null
            }

            val points = getPointsFromPolygonVertices(boundingPolygon)
            val simplified = simplifyPolygon(points, 0, points.size - 1, epsilon)

            val dx = simplified[simplified.size - 1].x - simplified[0].x
            val dy = simplified[simplified.size - 1].y - simplified[0].y
            if (hypot(dx.toDouble(), dy.toDouble()) < epsilon) {
                simplified.removeAt(simplified.size - 1)
            }

            if (simplified.size >= MIN_POLYGON_POINTS) {
                simplifiedPolygons.add(createPolygonFromPoints(simplified))
            }
        }
        return simplifiedPolygons.toTypedArray()
    }

    fun printDebugCollisionPolygons() {
        collisionPolygons?.forEachIndexed { index, polygon ->
            Log.i(TAG, "Collision Polygon ${index + 1} :\n${polygon.transformedVertices.contentToString()}")
        }
    }

    companion object {
        private val TAG = CollisionInformation::class.java.simpleName
        private const val TAG_COLLISION_POLYGON = "CollisionPolygon"
        private const val PNG_MIME_TYPE = "image/png"
        private const val EPSILON_GROWTH_FACTOR = 1.2f
        private const val MIN_POLYGON_POINTS = 3

        private fun countVertices(polygons: Array<out Polygon>): Int =
            polygons.sumOf { it.vertices.size / 2 }

        private fun createHitboxPolygonsFromFile(path: String): Array<Polygon> {
            val bitmap = BitmapFactory.decodeFile(path)
            if (bitmap == null) {
                Log.w(TAG, "Cannot decode the look file $path, so it has no collision polygons.")
                return emptyArray()
            }
            return createCollisionPolygonByHitbox(bitmap)
        }

        /**
         * Checks the collision information the look data holds now, not the one that started the
         * calculation: [LookData.clearCollisionInformation] replaces it, which cancels a running
         * calculation for the old one.
         */
        private fun isCancelled(lookData: LookData): Boolean =
            lookData.collisionInformation.isCalculationThreadCancelled

        private fun createBoundingPolygonVertices(
            absoluteBitmapPath: String,
            lookData: LookData
        ): List<List<CollisionPolygonVertex>> {
            val decodedBitmap = BitmapFactory.decodeFile(absoluteBitmapPath)
            if (decodedBitmap == null) {
                Log.e(TAG_COLLISION_POLYGON, "bitmap $absoluteBitmapPath is null. Cannot create Collision polygon")
                return emptyList()
            }

            val flipVertically = Matrix().apply { preScale(1.0f, -1.0f) }
            val bitmap = Bitmap.createBitmap(
                decodedBitmap, 0, 0, decodedBitmap.width, decodedBitmap.height, flipVertically, true
            )

            val grid = createCollisionGrid(bitmap)

            if (isCancelled(lookData)) {
                return emptyList()
            }

            val vertical = createVerticalVertices(grid, bitmap.width, bitmap.height)
            val horizontal = createHorizontalVertices(grid, bitmap.width, bitmap.height)

            if (vertical.isEmpty() || horizontal.isEmpty()) {
                return emptyList()
            }

            if (isCancelled(lookData)) {
                return emptyList()
            }

            return joinIntoPolygons(vertical, horizontal, lookData, absoluteBitmapPath)
        }

        /**
         * Joins the edges into polygons: the end of the current polygon takes the connected horizontal
         * edge and then the connected vertical edge. When neither connects, a new polygon starts.
         */
        private fun joinIntoPolygons(
            vertical: ArrayList<CollisionPolygonVertex>,
            horizontal: ArrayList<CollisionPolygonVertex>,
            lookData: LookData,
            absoluteBitmapPath: String
        ): List<List<CollisionPolygonVertex>> {
            val polygons = ArrayList<ArrayList<CollisionPolygonVertex>>()
            polygons.add(arrayListOf(vertical.removeAt(0)))

            do {
                if (isCancelled(lookData)) {
                    return emptyList()
                }

                val currentPolygon = polygons[polygons.size - 1]
                val nextHorizontal = horizontal.removeFirstConnectedTo(currentPolygon[currentPolygon.size - 1])
                    ?.also { currentPolygon.add(it) }
                val nextVertical = vertical.removeFirstConnectedTo(currentPolygon[currentPolygon.size - 1])
                    ?.also { currentPolygon.add(it) }

                if (nextHorizontal == null && nextVertical == null) {
                    if (vertical.isEmpty()) {
                        Log.e(TAG_COLLISION_POLYGON, "Unconnected outline in $absoluteBitmapPath")
                        break
                    }
                    polygons.add(arrayListOf(vertical.removeAt(0)))
                }
            } while (horizontal.isNotEmpty())
            return polygons
        }

        private fun MutableList<CollisionPolygonVertex>.removeFirstConnectedTo(
            end: CollisionPolygonVertex
        ): CollisionPolygonVertex? {
            val index = indexOfFirst { end.isConnected(it) }
            return if (index >= 0) removeAt(index) else null
        }

        @JvmStatic
        fun createHorizontalVertices(
            grid: Array<BooleanArray>,
            gridWidth: Int,
            gridHeight: Int
        ): ArrayList<CollisionPolygonVertex> {
            val horizontal = ArrayList<CollisionPolygonVertex>()
            for (y in 0 until gridHeight) {
                for (x in 0 until gridWidth) {
                    if (!grid[x][y]) {
                        continue
                    }
                    val topEdge = y == 0 || !grid[x][y - 1]
                    if (topEdge) {
                        horizontal.addOrExtendHorizontalEdge(x.toFloat(), y.toFloat())
                    }
                    val bottomEdge = y == gridHeight - 1 || !grid[x][y + 1]
                    if (bottomEdge) {
                        horizontal.addOrExtendHorizontalEdge(x.toFloat(), (y + 1).toFloat())
                    }
                }
            }
            return horizontal
        }

        /** Extends the last or second-to-last edge if it ends at (x, y), else adds a new edge. */
        private fun ArrayList<CollisionPolygonVertex>.addOrExtendHorizontalEdge(x: Float, y: Float) {
            val edgeToExtend = getOrNull(size - 1)?.takeIf { it.endsAt(x, y) }
                ?: getOrNull(size - 2)?.takeIf { it.endsAt(x, y) }
            if (edgeToExtend != null) {
                edgeToExtend.extend(x + 1, y)
            } else {
                add(CollisionPolygonVertex(x, y, x + 1, y))
            }
        }

        @JvmStatic
        fun createVerticalVertices(
            grid: Array<BooleanArray>,
            gridWidth: Int,
            gridHeight: Int
        ): ArrayList<CollisionPolygonVertex> {
            val vertical = ArrayList<CollisionPolygonVertex>()
            for (x in 0 until gridWidth) {
                for (y in 0 until gridHeight) {
                    if (!grid[x][y]) {
                        continue
                    }
                    val leftEdge = x == 0 || !grid[x - 1][y]
                    if (leftEdge) {
                        vertical.addOrExtendVerticalEdge(x.toFloat(), y.toFloat())
                    }
                    val rightEdge = x == gridWidth - 1 || !grid[x + 1][y]
                    if (rightEdge) {
                        vertical.addOrExtendVerticalEdge((x + 1).toFloat(), y.toFloat())
                    }
                }
            }
            return vertical
        }

        /** Extends the last or second-to-last edge if it ends at (x, y), else adds a new edge. */
        private fun ArrayList<CollisionPolygonVertex>.addOrExtendVerticalEdge(x: Float, y: Float) {
            val edgeToExtend = getOrNull(size - 1)?.takeIf { it.endsAt(x, y) }
                ?: getOrNull(size - 2)?.takeIf { it.endsAt(x, y) }
            if (edgeToExtend != null) {
                edgeToExtend.extend(x, y + 1)
            } else {
                add(CollisionPolygonVertex(x, y, x, y + 1))
            }
        }

        private fun CollisionPolygonVertex.endsAt(x: Float, y: Float): Boolean = endX == x && endY == y

        private fun pointToLineDistance(lineStart: PointF, lineEnd: PointF, point: PointF): Float {
            val lineDx = lineEnd.x - lineStart.x
            val lineDy = lineEnd.y - lineStart.y
            val normalLength = sqrt((lineDx * lineDx + lineDy * lineDy).toDouble()).toFloat()
            return abs((point.x - lineStart.x) * lineDy - (point.y - lineStart.y) * lineDx) / normalLength
        }

        /** Ramer-Douglas-Peucker algorithm. */
        private fun simplifyPolygon(
            points: List<PointF>,
            start: Int,
            end: Int,
            epsilon: Float
        ): ArrayList<PointF> {
            var maxDistance = 0f
            var index = start

            for (i in start + 1 until end) {
                val distance = pointToLineDistance(points[start], points[end], points[i])
                if (distance > maxDistance) {
                    index = i
                    maxDistance = distance
                }
            }

            if (maxDistance > epsilon) {
                val firstPart = simplifyPolygon(points, start, index, epsilon)
                val secondPart = simplifyPolygon(points, index, end, epsilon)
                return ArrayList<PointF>(firstPart.size - 1 + secondPart.size).apply {
                    addAll(firstPart.subList(0, firstPart.size - 1))
                    addAll(secondPart)
                }
            }
            return arrayListOf(points[start], points[end])
        }

        private fun getPointsFromPolygonVertices(polygon: List<CollisionPolygonVertex>): List<PointF> =
            polygon.map { it.startPoint }

        private fun createPolygonFromPoints(points: List<PointF>): Polygon {
            val polygonNodes = FloatArray(points.size * 2)
            points.forEachIndexed { node, point ->
                polygonNodes[node * 2] = point.x
                polygonNodes[node * 2 + 1] = point.y
            }
            return Polygon(polygonNodes)
        }

        private fun createCollisionGrid(bitmap: Bitmap): Array<BooleanArray> {
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            return Array(width) { x ->
                BooleanArray(height) { y -> !ImageEditing.isPixelTransparent(pixels, width, x, y) }
            }
        }

        @JvmStatic
        fun writeCollisionVerticesToPNGMeta(collisionPolygons: Array<Polygon>, absolutePath: String) {
            val metadata = collisionPolygons.joinToString("|") { polygon ->
                polygon.vertices.joinToString(";")
            }
            if (metadata.isNotEmpty()) {
                ImageEditing.writeMetaDataStringToPNG(absolutePath, Constants.COLLISION_PNG_META_TAG_KEY, metadata)
            }
        }

        @JvmStatic
        fun getCollisionPolygonFromPNGMeta(absolutePath: String): Array<Polygon> {
            val metadata = try {
                ImageEditing.readMetaDataStringFromPNG(absolutePath, Constants.COLLISION_PNG_META_TAG_KEY)
            } catch (exception: PngjInputException) {
                Log.e(TAG, "Error reading metadata from png!", exception)
                return emptyArray()
            }

            if (!checkMetaDataString(metadata)) {
                return emptyArray()
            }

            val polygons = metadata.split('|').map { polygonString ->
                Polygon(polygonString.split(';').map { it.toFloat() }.toFloatArray())
            }
            Log.i(TAG, "Loaded CollisionPolygon from $absolutePath successfully!")
            return polygons.toTypedArray()
        }

        @JvmStatic
        fun checkMetaDataString(metadata: String?): Boolean {
            if (metadata.isNullOrEmpty()) {
                return false
            }
            val matcher = Pattern.compile(Constants.COLLISION_POLYGON_METADATA_PATTERN).matcher(metadata)
            if (matcher.find() && matcher.group() == metadata) {
                return true
            }
            Log.e(TAG_COLLISION_POLYGON, "Invalid Metadata, creating new Polygon")
            return false
        }

        @JvmStatic
        fun createCollisionPolygonByHitbox(bitmap: Bitmap): Array<Polygon> {
            val width = bitmap.width.toFloat()
            val height = bitmap.height.toFloat()
            return arrayOf(Polygon(floatArrayOf(0f, 0f, width, 0f, width, height, 0f, height)))
        }
    }
}
