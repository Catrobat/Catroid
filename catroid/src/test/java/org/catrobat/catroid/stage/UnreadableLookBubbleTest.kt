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

import android.os.Build
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.scenes.scene2d.ui.Image
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.content.Look
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class UnreadableLookBubbleTest {

    private val look = mock(Look::class.java)
    private val sprite = Sprite("speaker").also { it.look = look }
    private val batch = mock(Batch::class.java)

    @Before
    fun setUp() {
        `when`(look.lookData).thenReturn(LookData("missing", File("missing-look.png")))
        `when`(look.yInUserInterfaceDimensionUnit).thenReturn(50f)
        `when`(look.widthInUserInterfaceDimensionUnit).thenReturn(20f)
        `when`(look.heightInUserInterfaceDimensionUnit).thenReturn(40f)
    }

    @Test
    fun drawsBubbleAtLookBoundsWhenTheImageIsMissing() = withProjectOfWidth(SCREEN_WIDTH) {
        `when`(look.xInUserInterfaceDimensionUnit).thenReturn(30f)

        val right = drawWithMockTextures()

        verify(right).setX(40f)
        verify(right).setY(70f)
        verify(right).draw(batch, 1f)
    }

    @Test
    fun drawsBubbleOnTheSideWithSpaceAfterTheLookVisitedBothEdges() = withProjectOfWidth(SCREEN_WIDTH) {
        withMockTextures {
            val bubble = ShowBubbleActor("Hello", sprite, Constants.SAY_BRICK)

            assertEquals(LEFT_OF_RIGHT_EDGE_LOOK, bubble.drawWithLookAt(RIGHT_EDGE))
            assertEquals(RIGHT_OF_LEFT_EDGE_LOOK, bubble.drawWithLookAt(LEFT_EDGE))
            assertEquals(LEFT_OF_RIGHT_EDGE_LOOK, bubble.drawWithLookAt(RIGHT_EDGE))
        }
    }

    @Test
    fun keepsTheRightBubbleThatEndsExactlyAtTheStageEdge() = withProjectOfWidth(SCREEN_WIDTH) {
        withMockTextures {
            val bubble = ShowBubbleActor("Hello", sprite, Constants.SAY_BRICK)

            assertEquals(92f, bubble.drawWithLookAt(82f))
        }
    }

    @Test
    fun switchesToTheLeftBubbleThatEndsExactlyAtTheStageEdge() = withProjectOfWidth(SCREEN_WIDTH) {
        `when`(look.widthInUserInterfaceDimensionUnit).thenReturn(200f)
        withMockTextures {
            val bubble = ShowBubbleActor("Hello", sprite, Constants.SAY_BRICK)

            assertEquals(-240f, bubble.drawWithLookAt(8f))
        }
    }

    /** Returns the x position of the first draw after the look moved to [x]. */
    private fun ShowBubbleActor.drawWithLookAt(x: Float): Float {
        `when`(look.xInUserInterfaceDimensionUnit).thenReturn(x)
        clearInvocations(batch)
        draw(batch, 1f)

        val bubbleX = ArgumentCaptor.forClass(Float::class.java)
        verify(batch).draw(any(TextureRegion::class.java), bubbleX.capture(), anyFloat(), anyFloat(), anyFloat())
        return bubbleX.value
    }

    private fun withProjectOfWidth(width: Int, test: () -> Unit) {
        val project = Project().apply { xmlHeader.virtualScreenWidth = width }
        val manager = mock(ProjectManager::class.java)
        `when`(manager.currentProject).thenReturn(project)
        mockStatic(ProjectManager::class.java).use { managers ->
            managers.`when`<ProjectManager> { ProjectManager.getInstance() }.thenReturn(manager)
            test()
        }
    }

    private fun drawWithMockTextures(): Image = withMockTextures {
        mockConstruction(Image::class.java).use { images ->
            ShowBubbleActor("Hello", sprite, Constants.SAY_BRICK).draw(batch, 1f)
            images.constructed().first()
        }
    }

    private fun <T> withMockTextures(block: () -> T): T =
        mockConstruction(Pixmap::class.java).use {
            mockConstruction(Texture::class.java) { texture, _ ->
                `when`(texture.width).thenReturn(BUBBLE_WIDTH)
                `when`(texture.height).thenReturn(BUBBLE_HEIGHT)
            }.use { block() }
        }

    companion object {
        private const val SCREEN_WIDTH = 480
        private const val BUBBLE_WIDTH = 148
        private const val BUBBLE_HEIGHT = 100
        private const val RIGHT_EDGE = 200f
        private const val LEFT_EDGE = -200f
        private const val LEFT_OF_RIGHT_EDGE_LOOK = 42f
        private const val RIGHT_OF_LEFT_EDGE_LOOK = -190f
    }
}
