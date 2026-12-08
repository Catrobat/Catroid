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
import com.badlogic.gdx.scenes.scene2d.ui.Image
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.content.Look
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.junit.Test
import org.junit.runner.RunWith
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

    @Test
    fun drawsBubbleAtLookBoundsWhenTheImageIsMissing() {
        val sprite = Sprite("speaker")
        val look = mock(Look::class.java)
        sprite.look = look
        `when`(look.lookData).thenReturn(LookData("missing", File("missing-look.png")))
        `when`(look.xInUserInterfaceDimensionUnit).thenReturn(30f)
        `when`(look.yInUserInterfaceDimensionUnit).thenReturn(50f)
        `when`(look.widthInUserInterfaceDimensionUnit).thenReturn(20f)
        `when`(look.heightInUserInterfaceDimensionUnit).thenReturn(40f)
        val project = Project().apply { xmlHeader.virtualScreenWidth = 480 }
        val manager = mock(ProjectManager::class.java)
        `when`(manager.currentProject).thenReturn(project)
        val batch = mock(Batch::class.java)

        mockStatic(ProjectManager::class.java).use { managers ->
            managers.`when`<ProjectManager> { ProjectManager.getInstance() }.thenReturn(manager)

            val right = drawWithMockTextures(sprite, batch)

            verify(right).setX(40f)
            verify(right).setY(70f)
            verify(right).draw(batch, 1f)
        }
    }

    private fun drawWithMockTextures(sprite: Sprite, batch: Batch): Image =
        mockConstruction(Pixmap::class.java).use {
            mockConstruction(Texture::class.java).use {
                mockConstruction(Image::class.java).use { images ->
                    ShowBubbleActor("Hello", sprite, Constants.SAY_BRICK).draw(batch, 1f)
                    images.constructed().first()
                }
            }
        }
}
