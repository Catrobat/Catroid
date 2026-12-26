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

package org.catrobat.catroid.test.ui.fragment

import android.os.Bundle
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import io.mockk.verify
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.ProjectData
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.io.ProjectAndSceneScreenshotLoader
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.ui.fragment.ProjectDetailsFragment
import org.catrobat.catroid.ui.recyclerview.ProjectListener
import org.catrobat.catroid.ui.recyclerview.adapter.HorizontalProjectsAdapter
import org.catrobat.catroid.utils.FileMetaDataExtractor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric

@RunWith(ParameterizedRobolectricTestRunner::class)
class ProjectFolderNameTest(private val projectName: String, private val folderName: String) {

    private lateinit var activity: AppCompatActivity
    private lateinit var project: Project
    private lateinit var projectData: ProjectData

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        project = Project(activity, projectName)
        assertTrue(XstreamSerializer.getInstance().saveProject(project))
        projectData = ProjectData(projectName, project.directory, 1.0, false)

        mockkConstructor(ProjectAndSceneScreenshotLoader::class)
        every {
            anyConstructed<ProjectAndSceneScreenshotLoader>().loadAndShowScreenshot(any(), any(), any(), any())
        } returns Unit
    }

    @After
    fun tearDown() {
        unmockkAll()
        project.directory.deleteRecursively()
        ProjectManager.getInstance().currentProject = null
    }

    @Test
    fun `project details show the size of the project folder`() {
        val expectedSize = FileMetaDataExtractor.getSizeAsString(project.directory, activity)

        val details = showProjectDetails()

        assertTrue(FileMetaDataExtractor.getSizeOfFileOrDirectoryInByte(project.directory) > 0)
        assertEquals(
            expectedSize,
            details.requireView().findViewById<TextView>(R.id.size_value).text.toString()
        )
    }

    @Test
    fun `project details load the picture from the project folder`() {
        showProjectDetails()

        verifyPictureIsLoadedFromProjectFolder()
    }

    @Test
    fun `project list on the main menu loads the picture from the project folder`() {
        val adapter = HorizontalProjectsAdapter(mockk<ProjectListener>())
        adapter.setItems(listOf(projectData))

        adapter.onBindViewHolder(adapter.onCreateViewHolder(FrameLayout(activity), 0), 0)

        verifyPictureIsLoadedFromProjectFolder()
    }

    private fun showProjectDetails(): ProjectDetailsFragment {
        val fragment = ProjectDetailsFragment().apply {
            arguments = Bundle().apply {
                putSerializable(ProjectDetailsFragment.SELECTED_PROJECT_KEY, projectData)
            }
        }
        activity.supportFragmentManager.beginTransaction()
            .add(android.R.id.content, fragment)
            .commitNow()
        return fragment
    }

    private fun verifyPictureIsLoadedFromProjectFolder() {
        assertEquals(folderName, project.directory.name)
        verify(exactly = 1) {
            anyConstructed<ProjectAndSceneScreenshotLoader>()
                .loadAndShowScreenshot(folderName, any(), false, any())
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun projectNames() = listOf(
            arrayOf("My project", "My project"),
            arrayOf("What now?", "What now%3F"),
            arrayOf("100% fun", "100%25 fun"),
            arrayOf("cats/dogs", "cats%2Fdogs")
        )
    }
}
