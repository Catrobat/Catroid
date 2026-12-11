/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2025 The Catrobat Team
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

package org.catrobat.catroid.test.io.asynctask

import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.common.DefaultProjectHandler
import org.catrobat.catroid.io.asynctask.loadProject
import org.catrobat.catroid.io.asynctask.renameProject
import org.catrobat.catroid.test.utils.TestUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject
import org.junit.runners.Parameterized
import java.io.File

@RunWith(Parameterized::class)
class ProjectRenamerSpecialCharactersTest {
    private val projectManager: ProjectManager by inject(ProjectManager::class.java)


    @JvmField
    @Parameterized.Parameter
    var name: String = ""

    @JvmField
    @Parameterized.Parameter(1)
    var specialCharacterProjectName: String = ""

    @JvmField
    @Parameterized.Parameter(2)
    var specialCharacterEncodedProjectName: String = ""

    private val projectNameWithoutSpecialCharacter = "projectName"

    @Before
    fun setUp() {
        TestUtils.deleteProjects(specialCharacterEncodedProjectName, projectNameWithoutSpecialCharacter)
    }

    @After
    fun tearDown() {
        TestUtils.deleteProjects(specialCharacterEncodedProjectName, projectNameWithoutSpecialCharacter)
    }

    @Test
    fun testRenameFromSpecialCharacter() {
        val project = DefaultProjectHandler.createAndSaveDefaultProject(
            specialCharacterProjectName,
            ApplicationProvider.getApplicationContext(),
            false
        )

        val renamedDirectory = renameProject(project.directory, projectNameWithoutSpecialCharacter)
        assertNotNull(renamedDirectory)

        assertEquals(projectNameWithoutSpecialCharacter, renamedDirectory!!.name)

        assertTrue(loadProject(renamedDirectory, ApplicationProvider.getApplicationContext()))

        val loadedProject = projectManager.currentProject
        assertEquals(projectNameWithoutSpecialCharacter, loadedProject.name)
    }

    @Test
    fun testRenameToSpecialCharacter() {
        val project = DefaultProjectHandler.createAndSaveDefaultProject(
            projectNameWithoutSpecialCharacter,
            ApplicationProvider.getApplicationContext(),
            false
        )

        val renamedDirectory = renameProject(project.directory, specialCharacterProjectName)
        assertNotNull(renamedDirectory)

        val expectedDirectory = File(project.directory.parent, specialCharacterEncodedProjectName)

        assertEquals(expectedDirectory, renamedDirectory)

        assertTrue(loadProject(renamedDirectory, ApplicationProvider.getApplicationContext()))

        val loadedProject = projectManager.currentProject
        assertEquals(specialCharacterProjectName, loadedProject.name)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data(): Iterable<Array<Any>> = listOf(
            arrayOf("smallerThanTest", "test<Project", "test%3CProject"),
            arrayOf("greaterThanTest", "test>Project", "test%3EProject"),
            arrayOf("percentTest", "test%Project", "test%25Project"),
            arrayOf("slashTest", "test/Project", "test%2FProject"),
            arrayOf("quoteTest", "test\"Project", "test%22Project"),
            arrayOf("colonTest", "test:Project", "test%3AProject"),
            arrayOf("questionmarkTest", "test?Project", "test%3FProject"),
            arrayOf("backslashTest", "test\\Project", "test%5CProject"),
            arrayOf("pipeTest", "test|Project", "test%7CProject"),
            arrayOf("asteriskTest", "test*Project", "test%2AProject"),
            arrayOf("dotTest", "test.Project", "test.Project"),
            arrayOf("dotOnlyTest", ".", "%2E")
        )
    }
}
