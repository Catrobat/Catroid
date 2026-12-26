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

package org.catrobat.catroid.test.content.sprite

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.DefaultProjectHandler
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.WhenBounceOffScript
import org.catrobat.catroid.io.XstreamSerializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RenameSpriteBounceOffTest {

    private val projectManager: ProjectManager get() = ProjectManager.getInstance()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val ball = Sprite("Ball")
    private val wall = Sprite("Wall")
    private lateinit var project: Project
    private lateinit var scene: Scene

    @Before
    fun setUp() {
        project = DefaultProjectHandler.createAndSaveEmptyProject("RenameSpriteBounceOffTest", context, false, false)
        scene = project.defaultScene
        scene.addSprite(ball)
        scene.addSprite(wall)
        projectManager.currentProject = project
        projectManager.setCurrentlyEditedScene(scene)
    }

    @After
    fun tearDown() {
        projectManager.currentProject = null
        projectManager.startScene = null
        projectManager.resetProjectManager()
        project.directory.deleteRecursively()
    }

    @Test
    fun `renaming an object updates the bounce off bricks that use it`() {
        val script = ball.addBounceOffScript("Wall")

        wall.rename("Fence")

        assertEquals("Fence", script.spriteToBounceOffName)
    }

    @Test
    fun `renaming an object keeps the bounce off bricks of other objects`() {
        val script = wall.addBounceOffScript("Ball")
        val anyObjectScript = wall.addBounceOffScript(null)

        wall.rename("Fence")

        assertEquals("Ball", script.spriteToBounceOffName)
        assertNull(anyObjectScript.spriteToBounceOffName)
    }

    @Test
    fun `renaming an imported object keeps the bricks that use an object with the same name`() {
        val script = ball.addBounceOffScript("Wall")

        Sprite("Wall").rename("Wall (1)")

        assertEquals("Wall", script.spriteToBounceOffName)
    }

    @Test
    fun `a bounce off brick keeps the background after a language change`() {
        scene.backgroundSprite.name = "Hintergrund"
        ball.addBounceOffScript("Hintergrund")
        XstreamSerializer.getInstance().saveProject(project)

        projectManager.loadProject(project.directory)

        val loadedBall = projectManager.currentProject.defaultScene.getSprite("Ball")
        val script = loadedBall.scriptList.single() as WhenBounceOffScript
        assertEquals(context.getString(R.string.background), script.spriteToBounceOffName)
    }

    private fun Sprite.addBounceOffScript(name: String?) = WhenBounceOffScript(name).also { addScript(it) }
}
