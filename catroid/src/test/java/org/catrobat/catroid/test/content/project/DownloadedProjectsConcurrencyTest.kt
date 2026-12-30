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

import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.Project
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class DownloadedProjectsConcurrencyTest {

    private val projectManager: ProjectManager get() = ProjectManager.getInstance()
    private val projectNames = (1..PROJECT_COUNT).map { "copy $it" }
    private val executor = Executors.newFixedThreadPool(THREAD_COUNT)

    @After
    fun tearDown() {
        executor.shutdownNow()
        projectNames.forEach { projectManager.deleteDownloadedProjectInformation(it) }
        projectManager.saveDownloadedProjects()
    }

    @Test
    fun `projects added at the same time are all saved as unchanged`() {
        projectNames
            .map { executor.submit { projectManager.addNewDownloadedProject(it) } }
            .forEach { it.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) }

        projectManager.loadDownloadedProjects()

        val missing = projectNames.filter { projectManager.isChangedProject(Project().apply { name = it }) }
        assertEquals(emptyList<String>(), missing)
    }

    companion object {
        private const val PROJECT_COUNT = 200
        private const val THREAD_COUNT = 8
        private const val TIMEOUT_SECONDS = 60L
    }
}
