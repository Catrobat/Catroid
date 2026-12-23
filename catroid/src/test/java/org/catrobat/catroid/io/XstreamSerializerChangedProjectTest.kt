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
package org.catrobat.catroid.io

import android.app.Activity
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.content.Project
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
class XstreamSerializerChangedProjectTest {

    private lateinit var activity: Activity
    private val projectDirectory get() = File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, PROJECT_NAME)

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        ProjectManager.getInstance().deleteDownloadedProjectInformation(PROJECT_NAME)
        ProjectManager.getInstance().saveDownloadedProjects()
        ProjectManager.getInstance().currentProject = null
        projectDirectory.deleteRecursively()
    }

    @Test
    fun `edited project is marked as changed without language version change`() {
        val project = createSavedProjectWithOldLanguageVersion()
        markAsUnchangedDownloadedProject(project)

        project.description = "edited"

        XstreamSerializer.getInstance().saveProject(project)

        assertTrue(ProjectManager.getInstance().isChangedProject(project))
    }

    @Test
    fun `edited project is marked as changed when language version also changes`() {
        val project = createSavedProjectWithOldLanguageVersion()
        markAsUnchangedDownloadedProject(project)
        updateToCurrentLanguageVersion(project)

        project.description = "edited"

        XstreamSerializer.getInstance().saveProject(project)

        assertSavedLanguageVersionIsCurrent(project)
        assertTrue(ProjectManager.getInstance().isChangedProject(project))
    }

    @Test
    fun `language version only save does not mark project as changed`() {
        val project = createSavedProjectWithOldLanguageVersion()
        markAsUnchangedDownloadedProject(project)
        updateToCurrentLanguageVersion(project)

        XstreamSerializer.getInstance().saveProject(project)

        assertSavedLanguageVersionIsCurrent(project)
        assertFalse(ProjectManager.getInstance().isChangedProject(project))
    }

    @Test
    @Config(qualifiers = "de")
    fun `unchanged old project stays unchanged after load-time localization`() {
        val project = createSavedProjectWithOldLanguageVersion()
        project.defaultScene.spriteList[0].name = "Background"
        XstreamSerializer.getInstance().saveProject(project)
        markAsUnchangedDownloadedProject(project)

        ProjectManager.getInstance().loadProject(projectDirectory, activity)
        val loadedProject = ProjectManager.getInstance().currentProject

        val localizedBackground = activity.getString(R.string.background)
        assertNotEquals("Background", localizedBackground)
        assertEquals(localizedBackground, loadedProject.defaultScene.spriteList[0].name)
        assertEquals(
            Constants.CURRENT_CATROBAT_LANGUAGE_VERSION,
            loadedProject.catrobatLanguageVersion,
            0.0
        )

        XstreamSerializer.getInstance().saveProject(loadedProject)

        assertSavedLanguageVersionIsCurrent(loadedProject)
        assertFalse(ProjectManager.getInstance().isChangedProject(loadedProject))
    }

    @Test
    @Config(qualifiers = "de")
    fun `edit after load-time localization is marked as changed`() {
        val project = createSavedProjectWithOldLanguageVersion()
        project.defaultScene.spriteList[0].name = "Background"
        XstreamSerializer.getInstance().saveProject(project)
        markAsUnchangedDownloadedProject(project)

        ProjectManager.getInstance().loadProject(projectDirectory, activity)
        val loadedProject = ProjectManager.getInstance().currentProject
        loadedProject.description = "edited"

        XstreamSerializer.getInstance().saveProject(loadedProject)

        assertTrue(ProjectManager.getInstance().isChangedProject(loadedProject))
    }

    private fun createSavedProjectWithOldLanguageVersion(): Project {
        val project = Project(activity, PROJECT_NAME)
        project.directory = projectDirectory.apply { mkdirs() }
        project.setCatrobatLanguageVersion(OLD_LANGUAGE_VERSION)
        XstreamSerializer.getInstance().saveProject(project)
        return project
    }

    private fun markAsUnchangedDownloadedProject(project: Project) {
        ProjectManager.getInstance().deleteDownloadedProjectInformation(project.name)
        ProjectManager.getInstance().addNewDownloadedProject(project.name)
        assertFalse(ProjectManager.getInstance().isChangedProject(project))
    }

    private fun updateToCurrentLanguageVersion(project: Project) {
        project.setCatrobatLanguageVersion(Constants.CURRENT_CATROBAT_LANGUAGE_VERSION)
    }

    private fun assertSavedLanguageVersionIsCurrent(project: Project) {
        val savedXml = File(project.directory, Constants.CODE_XML_FILE_NAME).readText()
        assertTrue(
            savedXml.contains(
                "<catrobatLanguageVersion>${Constants.CURRENT_CATROBAT_LANGUAGE_VERSION}" +
                    "</catrobatLanguageVersion>"
            )
        )
    }

    private companion object {
        const val PROJECT_NAME = "ChangedProjectAfterLanguageUpdate"
        val OLD_LANGUAGE_VERSION = Constants.CURRENT_CATROBAT_LANGUAGE_VERSION - 0.01
    }
}
