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

package org.catrobat.catroid.stage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.createBitmap
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.ui.Image
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.content.Sprite
import java.io.ByteArrayOutputStream
import java.util.regex.Pattern
import kotlin.math.max

class ShowBubbleActor(val text: String, private val sprite: Sprite, val type: Int) : Actor() {
    private val lines = formatStringForBubbleBricks(text)
    private val pixmaps = createBubblePixmaps()
    private val pixmapRight = pixmaps.first
    private val textureRight = Texture(pixmapRight)
    private val imageRight = Image(textureRight)
    private val pixmapLeft = pixmaps.second
    private val textureLeft = Texture(pixmapLeft)
    private val imageLeft = Image(textureLeft)
    private var drawRight = true

    override fun draw(batch: Batch, parentAlpha: Float) {
        placeImages()
        switchSideIfNeeded()
        val image = if (drawRight) imageRight else imageLeft
        image.draw(batch, parentAlpha)
    }

    fun close() {
        pixmapRight.dispose()
        textureRight.dispose()
        pixmapLeft.dispose()
        textureLeft.dispose()
    }

    private fun switchSideIfNeeded() {
        if (drawRight && !fitsOnTheRight()) {
            drawRight = false
        }
        if (!drawRight && !fitsOnTheLeft()) {
            drawRight = true
        }
    }

    private fun fitsOnTheRight() = imageRight.x + imageRight.width <= halfScreenWidth()

    private fun fitsOnTheLeft() = imageLeft.x >= -halfScreenWidth()

    private fun halfScreenWidth() = ProjectManager.getInstance().currentProject.xmlHeader.virtualScreenWidth / 2

    /** Places both sides, because [switchSideIfNeeded] compares both of them with the screen. */
    private fun placeImages() {
        val look = sprite.look
        val collisionInformation = look.lookData?.collisionInformation
        if (collisionInformation?.leftBubblePos == null || collisionInformation.rightBubblePos == null) {
            collisionInformation?.calculateBubblePositions()
        }
        val leftBubblePos = collisionInformation?.leftBubblePos
        val rightBubblePos = collisionInformation?.rightBubblePos

        if (leftBubblePos != null && rightBubblePos != null) {
            imageLeft.x = calculateLeftImageX(leftBubblePos.first)
            imageLeft.y = calculateImageY(leftBubblePos.second)
            imageRight.x = calculateRightImageX(rightBubblePos.first)
            imageRight.y = calculateImageY(rightBubblePos.second)
        } else {
            // Without a look, or with one whose image cannot be read, the bubble sits at the bounds of the object.
            val halfWidth = look.widthInUserInterfaceDimensionUnit / 2
            val top = look.yInUserInterfaceDimensionUnit + look.heightInUserInterfaceDimensionUnit / 2
            imageLeft.x = look.xInUserInterfaceDimensionUnit - halfWidth - imageLeft.width
            imageLeft.y = top
            imageRight.x = look.xInUserInterfaceDimensionUnit + halfWidth
            imageRight.y = top
        }
    }

    @VisibleForTesting
    fun calculateRightImageX(bubblePosX: Int): Float =
        sprite.look.xInUserInterfaceDimensionUnit + bubblePosX * sprite.look.scaleX

    @VisibleForTesting
    fun calculateLeftImageX(bubblePosX: Int): Float =
        sprite.look.xInUserInterfaceDimensionUnit - (imageLeft.width - bubblePosX * sprite.look.scaleX)

    @VisibleForTesting
    fun calculateImageY(bubblePosY: Int): Float =
        sprite.look.yInUserInterfaceDimensionUnit + bubblePosY * sprite.look.scaleY

    private fun createBubblePixmaps(): Pair<Pixmap, Pixmap> {
        val textBox = drawTextBox()
        return try {
            Pair(drawBubble(right = true, textBox = textBox), drawBubble(right = false, textBox = textBox))
        } finally {
            textBox.recycle()
        }
    }

    private fun drawBubble(right: Boolean, textBox: Bitmap): Pixmap {
        val bubble = createBitmap(textBox.width, textBox.height + TAIL_HEIGHT)
        try {
            val canvas = Canvas(bubble)
            canvas.drawBitmap(textBox, 0f, 0f, null)
            if (type == Constants.SAY_BRICK) {
                drawSayTriangles(canvas, bubble.width, bubble.height, right)
            } else {
                val startX = if (right) 0 else bubble.width - 2 * TAIL_HEIGHT
                val thinkBubbles = drawThinkBubbles(right)
                try {
                    canvas.drawBitmap(thinkBubbles, startX.toFloat(), textBox.height.toFloat(), null)
                } finally {
                    thinkBubbles.recycle()
                }
            }

            val stream = ByteArrayOutputStream()
            bubble.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, stream)
            val bytes = stream.toByteArray()
            return Pixmap(bytes, 0, bytes.size)
        } finally {
            bubble.recycle()
        }
    }

    private fun drawTextBox(): Bitmap {
        val paint = Paint().apply {
            textSize = Constants.TEXT_SIZE_BUBBLE.toFloat()
            isAntiAlias = true
            style = Paint.Style.FILL
            color = Color.BLACK
        }
        val lineBounds = lines.map { line -> Rect().also { paint.getTextBounds(line, 0, line.length, it) } }
        val width = max(lineBounds.maxOf { it.width() } + HORIZONTAL_PADDING, MIN_WIDTH)
        val textHeight = lineBounds.sumOf { it.height() + Constants.LINE_SPACING_BUBBLES }
        val height = textHeight + VERTICAL_PADDING

        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        val box = RectF(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, OUTER_CORNER_RADIUS, OUTER_CORNER_RADIUS, paint)
        box.inset(Constants.BORDER_THICKNESS_BUBBLES.toFloat(), Constants.BORDER_THICKNESS_BUBBLES.toFloat())
        paint.color = Color.WHITE
        canvas.drawRoundRect(box, INNER_CORNER_RADIUS, INNER_CORNER_RADIUS, paint)

        paint.color = Color.BLACK
        val lineHeight = textHeight / lines.size
        lines.forEachIndexed { index, line ->
            val x = (width - paint.measureText(line)) / 2
            canvas.drawText(line, x, (Constants.PADDING_TOP + index * lineHeight).toFloat(), paint)
        }
        return bitmap
    }

    private fun drawSayTriangles(canvas: Canvas, width: Int, height: Int, right: Boolean) {
        val paint = Paint().apply {
            color = Color.BLACK
            style = Paint.Style.FILL_AND_STROKE
            strokeWidth = TRIANGLE_STROKE_WIDTH
        }

        fun drawTriangle(tip: Pair<Int, Int>, baseStart: Int, baseEnd: Int, baseY: Int) {
            fun mirrored(x: Int) = (if (right) x else width - x).toFloat()
            val path = Path()
            path.moveTo(mirrored(tip.first), tip.second.toFloat())
            path.lineTo(mirrored(baseStart), baseY.toFloat())
            path.lineTo(mirrored(baseEnd), baseY.toFloat())
            path.close()
            canvas.drawPath(path, paint)
        }

        val baseY = height - TAIL_HEIGHT
        drawTriangle(tip = 0 to height, baseStart = 28, baseEnd = 118, baseY = baseY)
        paint.color = Color.WHITE
        drawTriangle(tip = 12 to height - 9, baseStart = 37, baseEnd = 116, baseY = baseY - 5)
    }

    private fun drawThinkBubbles(right: Boolean): Bitmap {
        val bitmap = createBitmap(THINK_BUBBLES_WIDTH, TAIL_HEIGHT)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { style = Paint.Style.FILL }
        repeat(THINK_BUBBLES) { i ->
            val distance = i * THINK_BUBBLES_STEP_X + THINK_BUBBLE_RADIUS
            val x = (if (right) THINK_BUBBLES_WIDTH - distance else distance).toFloat()
            val y = (i * THINK_BUBBLES_STEP_Y).toFloat()
            paint.color = Color.BLACK
            canvas.drawCircle(x, y, (THINK_BUBBLE_RADIUS - i).toFloat(), paint)
            paint.color = Color.WHITE
            canvas.drawCircle(x, y, (THINK_BUBBLE_INNER_RADIUS - i).toFloat(), paint)
        }
        return bitmap
    }

    companion object {
        private const val PNG_QUALITY = 100
        private const val TAIL_HEIGHT = Constants.OFFSET_FOR_THINK_BUBBLES_AND_ARROW

        private const val MIN_WIDTH = 148
        private const val HORIZONTAL_PADDING = 55
        private const val VERTICAL_PADDING = 30
        private const val OUTER_CORNER_RADIUS = 20f
        private const val INNER_CORNER_RADIUS = 15f
        private const val TRIANGLE_STROKE_WIDTH = 2f

        private const val THINK_BUBBLES = 4
        private const val THINK_BUBBLES_WIDTH = TAIL_HEIGHT + 30
        private const val THINK_BUBBLES_STEP_X = 15
        private const val THINK_BUBBLES_STEP_Y = 10
        private const val THINK_BUBBLE_RADIUS = 10
        private const val THINK_BUBBLE_INNER_RADIUS = 7

        // Line breaks stay words of their own. Unlike Kotlin's split(), a Pattern drops trailing empty words.
        private val WORD_SEPARATOR = Pattern.compile(" |((?<=\\n)|(?=\\n))")

        @JvmStatic
        fun formatStringForBubbleBricks(text: String): List<String> {
            val words = WORD_SEPARATOR.split(text.trim { it <= ' ' }).flatMap { word ->
                word.chunked(Constants.MAX_STRING_LENGTH_BUBBLES).ifEmpty { listOf(word) }
            }
            return concatWordsIntoLines(words)
        }

        private fun concatWordsIntoLines(words: List<String>): List<String> {
            val lines = mutableListOf<String>()
            var line = words.first()
            for (word in words.drop(1)) {
                if (word == "\n") {
                    lines.add(line)
                    line = ""
                } else if (line.length + word.length < Constants.MAX_STRING_LENGTH_BUBBLES) {
                    line += " $word"
                } else {
                    lines.add(line)
                    line = word
                }
            }
            return lines + line
        }
    }
}
