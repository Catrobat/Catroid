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
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.io.XstreamSerializer.SaveResult
import org.catrobat.catroid.io.asynctask.saveProjectSerialWithResult
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.MatcherAssert.assertThat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * A downloaded project can only be uploaded after the user has changed it. An update to a newer
 * Catrobat language version is no such change, but an edit made after the update is.
 */
@RunWith(RobolectricTestRunner::class)
class DownloadedProjectChangeTest {

    private val projectManager: ProjectManager get() = ProjectManager.getInstance()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val directory = File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, PROJECT_NAME)
    private val codeXml = File(directory, Constants.CODE_XML_FILE_NAME)

    @After
    fun tearDown() {
        projectManager.deleteDownloadedProjectInformation(PROJECT_NAME)
        projectManager.currentProject = null
        projectManager.resetProjectManager()
        directory.deleteRecursively()
    }

    @Test
    fun `an edited project of an older language version is changed`() {
        val project = openDownloadedProject { it.withLanguageVersion(OLDER_VERSION) }

        assertTrue(isChangedAfterSaving(project.apply { addUserVariable(UserVariable("score")) }))
    }

    @Test
    fun `an unedited project of an older language version is unchanged`() {
        val project = openDownloadedProject { it.withLanguageVersion(OLDER_VERSION) }

        assertFalse(isChangedAfterSaving(project))
    }

    @Test
    fun `an edited project from the community website is changed`() {
        val project = openDownloadedProject { it.asSavedByAnotherDeviceAndTheWebsite() }

        assertTrue(isChangedAfterSaving(project.apply { addUserVariable(UserVariable("score")) }))
    }

    @Test
    fun `an unedited project from the community website is unchanged`() {
        val project = openDownloadedProject { it.asSavedByAnotherDeviceAndTheWebsite() }

        assertFalse(isChangedAfterSaving(project))
    }

    @Test
    fun `an unedited project with an object named like the translated background is unchanged`() {
        val project = openDownloadedProject { it.withObjectNamedLikeTheTranslatedBackground() }

        project.checkIfSpriteNameEqualBackground(context) // ProjectActivity does this when it opens

        assertFalse(isChangedAfterSaving(project))
    }

    @Test
    fun `an edited project with an object named like the translated background is changed`() {
        val project = openDownloadedProject { it.withObjectNamedLikeTheTranslatedBackground() }

        project.checkIfSpriteNameEqualBackground(context)

        assertTrue(isChangedAfterSaving(project.apply { addUserVariable(UserVariable("score")) }))
    }

    @Test
    fun `an edited project of the current language version is changed`() {
        val project = openDownloadedProject { it }

        assertTrue(isChangedAfterSaving(project.apply { addUserVariable(UserVariable("score")) }))
    }

    @Test
    fun `an edited project is changed when its language update could not be saved`() {
        createProject { it.withLanguageVersion(OLDER_VERSION) }
        projectManager.addNewDownloadedProject(PROJECT_NAME)
        val blocker = File(directory, "${Constants.TMP_CODE_XML_FILE_NAME}/blocker").apply { parentFile?.mkdirs() }
        blocker.writeText("The project cannot be saved while this folder has the name of the temporary file.")
        projectManager.loadProject(directory)
        assertThat(codeXml.readText(), containsString(versionTag(OLDER_VERSION)))
        blocker.parentFile?.deleteRecursively()

        val project = projectManager.currentProject.apply { addUserVariable(UserVariable("score")) }

        assertTrue(isChangedAfterSaving(project))
    }

    @Test
    fun `opening an own project of an older language version does not save it`() {
        createProject { it.withLanguageVersion(OLDER_VERSION) }
        val ownXml = codeXml.readText()

        projectManager.loadProject(directory)

        assertEquals(ownXml, codeXml.readText())
    }

    private fun openDownloadedProject(downloadedXml: (String) -> String): Project {
        createProject(downloadedXml)
        projectManager.addNewDownloadedProject(PROJECT_NAME)

        projectManager.loadProject(directory)

        val project = projectManager.currentProject
        assertFalse("opening the project is no change", projectManager.isChangedProject(project))
        return project
    }

    private fun createProject(codeXmlContent: (String) -> String) {
        directory.mkdirs()
        val project = Project(context, PROJECT_NAME)
        project.directory = directory
        project.defaultScene.addSprite(Sprite(OBJECT_NAME))
        assertTrue(XstreamSerializer.getInstance().saveProject(project))
        codeXml.writeText(codeXmlContent(codeXml.readText()))
    }

    private fun isChangedAfterSaving(project: Project): Boolean {
        assertNotEquals(SaveResult.FAILED, saveProjectSerialWithResult(project, context))
        assertThat(codeXml.readText(), containsString(versionTag(Constants.CURRENT_CATROBAT_LANGUAGE_VERSION.toString())))
        return projectManager.isChangedProject(project)
    }

    private fun String.withLanguageVersion(version: String) =
        replaceExisting(versionTag(Constants.CURRENT_CATROBAT_LANGUAGE_VERSION.toString()), versionTag(version))

    /** The website writes XML in its own style, and the author's app had another language and build type. */
    private fun String.asSavedByAnotherDeviceAndTheWebsite() = withLanguageVersion(OLDER_VERSION)
        .replaceExisting("standalone=\"yes\" ?>", "standalone=\"yes\"?>")
        .replaceExisting("<tags></tags>", "<tags/>")
        .withAnotherBuildType()
        .replaceExisting("name=\"Background\"", "name=\"Hintergrund\"")

    private fun String.withObjectNamedLikeTheTranslatedBackground() = withLanguageVersion(OLDER_VERSION)
        .replaceExisting("name=\"Background\"", "name=\"Hintergrund\"")
        .replaceExisting("name=\"$OBJECT_NAME\"", "name=\"Background\"")

    private fun String.withAnotherBuildType(): String {
        val buildType = substringAfter("<applicationBuildType>").substringBefore("<")
        val anotherBuildType = if (buildType == "signedRelease") "debug" else "signedRelease"
        return replaceExisting(buildTypeTag(buildType), buildTypeTag(anotherBuildType))
    }

    private fun String.replaceExisting(old: String, new: String): String {
        assertThat(this, containsString(old))
        return replace(old, new)
    }

    private fun versionTag(version: String) = "<catrobatLanguageVersion>$version</catrobatLanguageVersion>"

    private fun buildTypeTag(buildType: String) = "<applicationBuildType>$buildType</applicationBuildType>"

    private companion object {
        const val PROJECT_NAME = "DownloadedProject"
        const val OBJECT_NAME = "Cloud"
        const val OLDER_VERSION = "1.16"
    }
}
