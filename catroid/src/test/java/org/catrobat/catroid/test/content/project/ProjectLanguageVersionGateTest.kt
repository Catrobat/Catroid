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
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.backwardcompatibility.ProjectMetaDataParser
import org.catrobat.catroid.exceptions.OutdatedVersionProjectException
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.io.ZipArchiver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ProjectLanguageVersionGateTest {

    private val projectManager: ProjectManager
        get() = KoinJavaComponent.get(ProjectManager::class.java)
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
    fun `new project stamps language version above 1_16 and loads cleanly`() {
        assertTrue(
            "Expected CURRENT_CATROBAT_LANGUAGE_VERSION to advance past 1.16",
            Constants.CURRENT_CATROBAT_LANGUAGE_VERSION > 1.16
        )

        val savedProject = createSavedProject("CurrentVersionProject", Constants.CURRENT_CATROBAT_LANGUAGE_VERSION)
        val metadata = ProjectMetaDataParser(File(savedProject.directory, Constants.CODE_XML_FILE_NAME))
            .projectMetaData

        assertEquals(Constants.CURRENT_CATROBAT_LANGUAGE_VERSION, metadata.languageVersion, 0.0)

        projectManager.loadProject(savedProject.directory)

        assertSame(projectManager.currentProject.defaultScene, projectManager.currentlyPlayingScene)
        assertEquals(
            Constants.CURRENT_CATROBAT_LANGUAGE_VERSION,
            projectManager.currentProject.catrobatLanguageVersion,
            0.0
        )
    }

    @Test
    fun `loading project with newer language version throws OutdatedVersionProjectException and preserves current project`() {
        val existingProject = createSavedProject(
            "ExistingGateProject",
            Constants.CURRENT_CATROBAT_LANGUAGE_VERSION
        )
        projectManager.loadProject(existingProject.directory)
        val loadedExistingProject = projectManager.currentProject

        val newerProject = createSavedProject(
            "FutureGateProject",
            Constants.CURRENT_CATROBAT_LANGUAGE_VERSION + 0.01
        )

        assertThrows(OutdatedVersionProjectException::class.java) {
            projectManager.loadProject(newerProject.directory)
        }

        assertSame(loadedExistingProject, projectManager.currentProject)
        assertSame(loadedExistingProject.defaultScene, projectManager.currentlyPlayingScene)
    }

    @Test
    fun `testModuloEdgeCases archive carries bumped compatibility version and loads`() {
        val archive = resolveModuloEdgeCasesArchive()
        val projectDir = File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, "testModuloEdgeCasesGateCheck")
        createdDirs += projectDir
        projectDir.mkdirs()

        ZipArchiver().unzip(archive, projectDir)

        val metadata = ProjectMetaDataParser(File(projectDir, Constants.CODE_XML_FILE_NAME)).projectMetaData
        assertTrue(
            "Expected testModuloEdgeCases.catrobat to require language version > 1.16",
            metadata.languageVersion > 1.16
        )
        assertEquals(Constants.CURRENT_CATROBAT_LANGUAGE_VERSION, metadata.languageVersion, 0.0)

        projectManager.loadProject(projectDir)
        assertEquals("testModuloEdgeCases", projectManager.currentProject.name)
        assertEquals(
            Constants.CURRENT_CATROBAT_LANGUAGE_VERSION,
            projectManager.currentProject.catrobatLanguageVersion,
            0.0
        )
    }

    private fun createSavedProject(name: String, languageVersion: Double): Project {
        val directory = File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, name)
        createdDirs += directory
        directory.mkdirs()
        val project = Project(context, name)
        project.directory = directory
        project.setCatrobatLanguageVersion(languageVersion)
        XstreamSerializer.getInstance().saveProject(project)
        return project
    }

    private fun resolveModuloEdgeCasesArchive(): File {
        val relativePath = "src/androidTest/assets/catrobatTests/formula/testModuloEdgeCases.catrobat"
        val candidates = listOf(File(relativePath), File("catroid", relativePath))
        return candidates.firstOrNull { it.isFile }
            ?: throw AssertionError("Could not find $relativePath")
    }
}
