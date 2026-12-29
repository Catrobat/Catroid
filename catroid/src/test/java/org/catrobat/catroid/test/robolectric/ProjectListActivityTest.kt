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
package org.catrobat.catroid.test.robolectric

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.common.ScreenValues
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.ui.ProjectListActivity
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.utils.Resolution
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class ProjectListActivityTest {

    private val previousResolution = ScreenValues.currentScreenResolution

    // SpriteActivity reads the static manager, which can differ from the one in a new test application.
    @Suppress("DEPRECATION")
    private val projectManager get() = ProjectManager.getInstance()

    @After
    fun tearDown() {
        ScreenValues.currentScreenResolution = previousResolution
        projectManager.resetProjectManager()
        projectManager.currentProject = null
    }

    @Test
    fun theScriptEditorOpensAfterStartingTheAppWithAProjectFile() {
        ScreenValues.currentScreenResolution = null
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("content://files/example.catrobat"))
        // Stop before the asynchronous import and supply the loaded project below.
        Robolectric.buildActivity(ProjectListActivity::class.java, intent).create().destroy()

        selectImportedSprite()
        Robolectric.buildActivity(SpriteActivity::class.java).setup().use { editor ->
            val display = editor.get().resources.displayMetrics
            assertEquals(display.heightPixels, ScreenValues.currentScreenResolution.height)
            val scripts = editor.get().findViewById<View>(android.R.id.list)
            assertTrue(scripts.paddingBottom > 0)
        }
    }

    @Test
    fun openingTheProjectListPreservesTheCurrentProjectOrientation() {
        val landscape = Resolution(1920, 1080)
        ScreenValues.currentScreenResolution = landscape

        Robolectric.buildActivity(ProjectListActivity::class.java).create().use {
            assertSame(landscape, ScreenValues.currentScreenResolution)
        }
    }

    private fun selectImportedSprite() {
        // Loading a saved project skips the constructor that measures the screen for new projects.
        val project = Project().apply { name = "Imported" }
        val scene = Scene("Scene", project)
        val sprite = Sprite("Background")
        project.addScene(scene)
        scene.addSprite(sprite)
        projectManager.currentProject = project
        projectManager.currentSprite = sprite
    }
}
