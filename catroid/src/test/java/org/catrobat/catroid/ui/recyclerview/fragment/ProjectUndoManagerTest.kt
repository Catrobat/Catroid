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

package org.catrobat.catroid.ui.recyclerview.fragment

import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectUndoManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var projectDir: File
    private lateinit var undoManager: ProjectUndoManager

    @Before
    fun setUp() {
        projectDir = tempFolder.newFolder("testProject")
        File(projectDir, "code.xml").createNewFile()
        undoManager = ProjectUndoManager(projectDir)
    }

    @After
    fun tearDown() {
        ProjectUndoManager.resetForTesting()
    }

    private val emptySnapshot = ProjectUndoManager.VariableSnapshot(
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
    )

    private fun snapshotWithList(list: UserList) = ProjectUndoManager.VariableSnapshot(
        listOf(UserVariable("var", "1")), emptyList(), listOf(list), emptyList(), emptyList()
    )

    @Test
    fun testSavedListIsNotChangedByLaterMutation() {
        val liveList = UserList("list", mutableListOf<Any>("a"))
        undoManager.pushState("scene", "sprite", snapshotWithList(liveList))

        liveList.addListItem("b")

        val entry = undoManager.popUndo("scene", "sprite", emptySnapshot)
        assertNotNull(entry)
        assertEquals(listOf<Any>("a"), entry!!.variableSnapshot.savedUserLists[0].value)
    }

    @Test
    fun testRestoredListDoesNotShareStorageWithHistory() {
        val liveList = UserList("list", mutableListOf<Any>("a"))
        undoManager.pushState("scene", "sprite", emptySnapshot)
        val entry = undoManager.popUndo("scene", "sprite", snapshotWithList(liveList))
        assertNotNull(entry)

        // The redo entry recorded liveList's values; mutating the live list must not change it.
        liveList.addListItem("b")
        val redoEntry = undoManager.popRedo("scene", "sprite", emptySnapshot)
        assertNotNull(redoEntry)
        val restored = redoEntry!!.variableSnapshot.savedUserLists[0]
        assertEquals(listOf<Any>("a"), restored.value)
        assertNotSame(liveList.value, restored.value)
    }

    @Test
    fun testFailedRestoreKeepsCodeXmlAndHistory() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>before</xml>")
        undoManager.pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>after</xml>")

        // Make the restore fail by removing the snapshot it would copy from.
        File(projectDir, "undo_history").listFiles()!!.forEach { it.delete() }

        assertNull(undoManager.popUndo("scene", "sprite", emptySnapshot))
        assertEquals("code.xml must stay intact", "<xml>after</xml>", codeFile.readText())
        assertTrue("The undo entry must stay available", undoManager.canUndo())
        assertFalse("No redo entry may be left behind", undoManager.canRedo())
        assertFalse(File(projectDir, "code.xml.restore").exists())
    }

    @Test
    fun testRevertRestoreAfterFailedLoad() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>before</xml>")
        undoManager.pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>after</xml>")

        assertNotNull(undoManager.popUndo("scene", "sprite", emptySnapshot))
        assertEquals("<xml>before</xml>", codeFile.readText())

        assertTrue(undoManager.revertRestore())
        assertEquals("<xml>after</xml>", codeFile.readText())
        assertTrue(undoManager.canUndo())
        assertFalse(undoManager.canRedo())

        assertNotNull(undoManager.popUndo("scene", "sprite", emptySnapshot))
        assertEquals("<xml>before</xml>", codeFile.readText())
    }

    @Test
    fun testConfirmedRestoreCannotBeReverted() {
        undoManager.pushState("scene", "sprite", emptySnapshot)
        undoManager.popUndo("scene", "sprite", emptySnapshot)
        undoManager.confirmRestore()

        assertFalse(undoManager.revertRestore())
        assertTrue(undoManager.canRedo())
        assertEquals(1, File(projectDir, "undo_history").listFiles()!!.size)
    }

    @Test
    fun testForProjectReusesHistoryForSameProject() {
        val first = ProjectUndoManager.forProject(projectDir)
        first.pushState("scene", "sprite", emptySnapshot)

        val second = ProjectUndoManager.forProject(projectDir)

        assertSame(first, second)
        assertTrue(second.canUndo())
    }

    @Test
    fun testForProjectDropsHistoryOfOtherProject() {
        val first = ProjectUndoManager.forProject(projectDir)
        first.pushState("scene", "sprite", emptySnapshot)

        val otherDir = tempFolder.newFolder("otherProject")
        File(otherDir, "code.xml").createNewFile()
        val other = ProjectUndoManager.forProject(otherDir)

        assertNotSame(first, other)
        assertFalse(other.canUndo())
        assertFalse(first.canUndo())
    }

    @Test
    fun testForProjectDropsHistoryWhoseFilesAreGone() {
        val first = ProjectUndoManager.forProject(projectDir)
        first.pushState("scene", "sprite", emptySnapshot)
        File(projectDir, "undo_history").deleteRecursively()

        val second = ProjectUndoManager.forProject(projectDir)

        assertFalse(second.canUndo())
    }

    @Test
    fun testUndoStackLimit() {
        for (i in 0 until 25) {
            undoManager.pushState(
                "scene", "sprite",
                ProjectUndoManager.VariableSnapshot(
                    emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
                )
            )
        }

        assertTrue("Undo stack should be limited", undoManager.canUndo())

        var count = 0
        while (undoManager.popUndo(
                "scene", "sprite",
                ProjectUndoManager.VariableSnapshot(
                    emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
                )
            ) != null
        ) {
            count++
        }
        assertEquals(20, count)
    }

    @Test
    fun testInitPrunesOldHistoryOnly() {
        val undoDir = File(projectDir, "undo_history")
        if (!undoDir.exists()) {
            undoDir.mkdirs()
        }
        val oldFile = File(undoDir, "old_snap.xml")
        oldFile.createNewFile()
        // Set last modified to 2 hours ago
        oldFile.setLastModified(System.currentTimeMillis() - 2 * 60 * 60 * 1000L)

        val recentFile = File(undoDir, "recent_snap.xml")
        recentFile.createNewFile()
        // Recent file is current

        undoManager = ProjectUndoManager(projectDir)

        assertTrue("Recent file should NOT be deleted during initialization", recentFile.exists())
        assertFalse("Old file should be deleted during initialization", oldFile.exists())
        assertTrue("Undo directory should still exist after initialization", undoDir.exists())
    }

    @Test
    fun testClearHistory() {
        undoManager.pushState(
            "scene", "sprite",
            ProjectUndoManager.VariableSnapshot(
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
            )
        )
        assertTrue(undoManager.canUndo())

        undoManager.clearHistory()
        assertFalse("Undo stack should be empty after clearHistory", undoManager.canUndo())
        assertFalse("Redo stack should be empty after clearHistory", undoManager.canRedo())
    }

    @Test
    fun testUniqueFilenames() {
        undoManager.pushState(
            "scene", "sprite",
            ProjectUndoManager.VariableSnapshot(
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
            )
        )
        undoManager.pushState(
            "scene", "sprite",
            ProjectUndoManager.VariableSnapshot(
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
            )
        )

        val entry1 = undoManager.popUndo(
            "scene", "sprite",
            ProjectUndoManager.VariableSnapshot(
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
            )
        )
        val entry2 = undoManager.popUndo(
            "scene", "sprite",
            ProjectUndoManager.VariableSnapshot(
                emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
            )
        )

        assertTrue(
            "Snapshot names should be unique",
            entry1!!.snapshotFileName != entry2!!.snapshotFileName
        )
    }
}
