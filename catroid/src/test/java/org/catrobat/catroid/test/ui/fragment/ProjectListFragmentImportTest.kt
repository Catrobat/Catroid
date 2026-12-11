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

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputLayout
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.common.ProjectData
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.io.ZipArchiver
import org.catrobat.catroid.ui.ProjectListActivity
import org.catrobat.catroid.ui.recyclerview.adapter.ProjectAdapter
import org.catrobat.catroid.ui.recyclerview.fragment.ProjectListFragment
import org.catrobat.catroid.ui.shortcut.ShortcutHelper
import org.catrobat.catroid.utils.FileMetaDataExtractor
import org.catrobat.catroid.utils.ToastUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowPopupMenu
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ProjectListFragmentImportTest {

    @get:Rule
    val sourceFolder = TemporaryFolder()

    private lateinit var activity: ProjectListActivity
    private lateinit var fragment: ProjectListFragment
    private val shownMessages = mutableListOf<String>()

    @Before
    fun setUp() {
        mockkObject(ShortcutHelper)
        every { ShortcutHelper.updateShortcutOnRename(any(), any(), any()) } just Runs
        mockkStatic(ToastUtil::class)
        every { ToastUtil.showSuccess(any(), any<String>()) } answers { shownMessages += secondArg<String>() }
        every { ToastUtil.showError(any(), any<Int>()) } answers {
            shownMessages += RuntimeEnvironment.getApplication().getString(secondArg<Int>())
        }

        saveProject(KEPT_PROJECT, File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, KEPT_PROJECT))
        activity = Robolectric.buildActivity(ProjectListActivity::class.java).setup().get()
        fragment = activity.supportFragmentManager
            .findFragmentByTag(ProjectListFragment.TAG) as ProjectListFragment
        waitUntil { KEPT_PROJECT in shownProjectNames() }
    }

    @After
    fun tearDown() {
        unmockkAll()
        listOf(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, Constants.CACHE_DIRECTORY).forEach { directory ->
            directory.listFiles { file -> file.name.startsWith(PROJECT_NAME_PREFIX) }
                ?.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun renamingAProjectAfterAnImportShowsTheRenamedMessage() {
        importProject(createCatrobatFile(FIRST_IMPORTED_PROJECT))
        waitUntil { FIRST_IMPORTED_PROJECT in shownProjectNames() }

        renameProject(KEPT_PROJECT, RENAMED_PROJECT)
        waitUntil { RENAMED_PROJECT in shownProjectNames() }

        assertEquals(
            listOf(importedProjectsMessage(1), activity.getString(R.string.renamed_project)),
            shownMessages
        )
    }

    @Test
    fun anImportStartedBeforeThePreviousOneFinishedImportsOnlyItsOwnProject() {
        importProject(createCatrobatFile(FIRST_IMPORTED_PROJECT))
        importProject(createCatrobatFile(SECOND_IMPORTED_PROJECT))
        waitUntil { shownMessages.size == 2 }

        assertEquals(listOf(importedProjectsMessage(1), importedProjectsMessage(1)), shownMessages)
        assertEquals(listOf(FIRST_IMPORTED_PROJECT), projectNamesOnDiskStartingWith(FIRST_IMPORTED_PROJECT))
        assertEquals(listOf(SECOND_IMPORTED_PROJECT), projectNamesOnDiskStartingWith(SECOND_IMPORTED_PROJECT))
        waitUntil { shownProjectNames().containsAll(listOf(FIRST_IMPORTED_PROJECT, SECOND_IMPORTED_PROJECT)) }
    }

    private fun saveProject(name: String, directory: File) {
        val project = Project(RuntimeEnvironment.getApplication(), name)
        project.directory = directory.apply { mkdirs() }
        XstreamSerializer.getInstance().saveProject(project)
    }

    private fun createCatrobatFile(projectName: String): File {
        val projectDirectory = File(sourceFolder.root, projectName)
        saveProject(projectName, projectDirectory)
        val catrobatFile = File(sourceFolder.root, projectName + Constants.CATROBAT_EXTENSION)
        ZipArchiver().zip(catrobatFile, projectDirectory.listFiles())
        return catrobatFile
    }

    private fun importProject(catrobatFile: File) {
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.import_project))
        val filePicker = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(
            filePicker.intent,
            Activity.RESULT_OK,
            Intent().setData(Uri.fromFile(catrobatFile))
        )
    }

    private fun renameProject(oldName: String, newName: String) {
        val project = shownProjects().first { it.name == oldName }
        fragment.onSettingsClick(project, fragment.requireView())
        val popupMenu = ShadowPopupMenu.getLatestPopupMenu()
        shadowOf(popupMenu).onMenuItemClickListener.onMenuItemClick(popupMenu.menu.findItem(R.id.rename))

        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        // The dialog fills in the current name once it is shown
        idleMainLooper()
        val nameInput = requireNotNull(dialog.findViewById<TextInputLayout>(R.id.input)) {
            "The rename dialog has no name input"
        }
        requireNotNull(nameInput.editText) { "The name input has no text field" }.setText(newName)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
    }

    private fun shownProjects(): List<ProjectData> {
        val recyclerView = fragment.requireView().findViewById<RecyclerView>(R.id.recycler_view)
        return (recyclerView.adapter as? ProjectAdapter)?.items.orEmpty()
    }

    private fun shownProjectNames(): List<String> = shownProjects().map { it.name }

    private fun projectNamesOnDiskStartingWith(prefix: String): List<String> =
        FileMetaDataExtractor.getProjectNames(FlavoredConstants.DEFAULT_ROOT_DIRECTORY)
            .filter { it.startsWith(prefix) }

    private fun importedProjectsMessage(count: Int): String =
        activity.resources.getQuantityString(R.plurals.imported_projects, count, count)

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        idleMainLooper()
        while (!condition()) {
            assertTrue("Timed out waiting for the project list", System.currentTimeMillis() < deadline)
            Thread.sleep(POLL_INTERVAL_MILLIS)
            idleMainLooper()
        }
    }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        const val PROJECT_NAME_PREFIX = "ImportTest"
        const val KEPT_PROJECT = "${PROJECT_NAME_PREFIX}Kept"
        const val RENAMED_PROJECT = "${PROJECT_NAME_PREFIX}Renamed"
        const val FIRST_IMPORTED_PROJECT = "${PROJECT_NAME_PREFIX}First"
        const val SECOND_IMPORTED_PROJECT = "${PROJECT_NAME_PREFIX}Second"
        const val TIMEOUT_MILLIS = 10_000L
        const val POLL_INTERVAL_MILLIS = 10L
    }
}
