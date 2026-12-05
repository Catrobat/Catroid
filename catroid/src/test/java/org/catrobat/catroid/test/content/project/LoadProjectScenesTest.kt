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

package org.catrobat.catroid.test.content.project

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.io.XstreamSerializer
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class LoadProjectScenesTest {

    private val projectManager: ProjectManager get() = ProjectManager.getInstance()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val createdDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        projectManager.currentProject = null
        projectManager.resetProjectManager()
        projectManager.startScene = null
        createdDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun `loading a project makes its default scene the edited, playing and start scene`() {
        projectManager.loadProject(createSavedProject("LoadScenesFirst").directory)
        projectManager.startScene = projectManager.currentlyEditedScene

        projectManager.loadProject(createSavedProject("LoadScenesSecond").directory)

        val defaultScene = projectManager.currentProject.defaultScene
        assertSame("edited scene", defaultScene, projectManager.currentlyEditedScene)
        assertSame("playing scene", defaultScene, projectManager.currentlyPlayingScene)
        assertSame("start scene", defaultScene, projectManager.startScene)
    }

    private fun createSavedProject(name: String): Project {
        val directory = File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, name)
        createdDirs += directory
        val project = Project(context, name)
        project.directory = directory.apply { mkdirs() }
        XstreamSerializer.getInstance().saveProject(project)
        return project
    }
}
