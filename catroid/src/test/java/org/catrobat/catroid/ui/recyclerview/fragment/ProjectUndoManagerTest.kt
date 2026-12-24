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
import org.catrobat.catroid.io.DeviceVariableAccessor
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
import java.util.UUID

class ProjectUndoManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var projectDir: File
    private lateinit var historyDir: File
    private lateinit var undoManager: ProjectUndoManager

    @Before
    fun setUp() {
        projectDir = tempFolder.newFolder("testProject")
        File(projectDir, "code.xml").createNewFile()
        ProjectUndoManager.setHistoryRootForTesting(tempFolder.newFolder("history"))
        historyDir = ProjectUndoManager.historyDirectoryFor(projectDir)
        undoManager = ProjectUndoManager(projectDir)
    }

    @After
    fun tearDown() {
        ProjectUndoManager.setHistoryRootForTesting(null)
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
        historyDir.listFiles()!!.forEach { it.delete() }

        assertNull(undoManager.popUndo("scene", "sprite", emptySnapshot))
        assertEquals("code.xml must stay intact", "<xml>after</xml>", codeFile.readText())
        assertTrue("The undo entry must stay available", undoManager.canUndo())
        assertFalse("No redo entry may be left behind", undoManager.canRedo())
        assertFalse(File(projectDir, ProjectUndoManager.RESTORE_FILE_NAME).exists())
    }

    @Test
    fun testRevertRestoreAfterFailedLoad() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>before</xml>")
        undoManager.pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>after</xml>")

        assertNotNull(undoManager.popUndo("scene", "sprite", emptySnapshot))
        assertEquals("<xml>before</xml>", codeFile.readText())

        assertNotNull(undoManager.revertRestore())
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

        assertNull(undoManager.revertRestore())
        assertTrue(undoManager.canRedo())
        assertEquals(1, historyDir.listFiles()!!.size)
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
        historyDir.deleteRecursively()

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
    fun testInitDeletesOrphanedSnapshots() {
        val orphan = File(historyDir, "snap_orphan.xml")
        orphan.createNewFile()

        undoManager = ProjectUndoManager(projectDir)

        assertFalse("Snapshots without history metadata must be deleted", orphan.exists())
        assertTrue(historyDir.exists())
    }

    @Test
    fun testHistoryIsOutsideProjectDirectory() {
        undoManager.pushState("scene", "sprite", emptySnapshot)

        assertEquals(listOf("code.xml"), projectDir.list()!!.toList())
        assertEquals(1, historyDir.listFiles()!!.size)
    }

    @Test
    fun testDropInOriginalPlaceDoesNotClearRedo() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>a</xml>")
        undoManager.pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>b</xml>")
        undoManager.popUndo("scene", "sprite", emptySnapshot)
        assertTrue(undoManager.canRedo())

        val captured = undoManager.captureState("scene", "sprite", emptySnapshot)!!
        assertFalse(undoManager.pushCapturedIfChanged(captured))
        assertTrue("An unchanged script must keep Redo", undoManager.canRedo())

        val capturedAgain = undoManager.captureState("scene", "sprite", emptySnapshot)!!
        codeFile.writeText("<xml>c</xml>")
        assertTrue(undoManager.pushCapturedIfChanged(capturedAgain))
        assertFalse(undoManager.canRedo())
    }

    @Test
    fun testPushStateReportsFailure() {
        File(projectDir, "code.xml").delete()
        assertFalse(undoManager.pushState("scene", "sprite", emptySnapshot))
        assertFalse(undoManager.canUndo())
    }

    @Test
    fun testUndoBringsBackDeviceValuesRemovedSince() {
        val key = UUID.randomUUID()
        val accessor = DeviceVariableAccessor(projectDir)
        accessor.writeMapToJson(hashMapOf(key to "stored"))
        undoManager.pushState("scene", "sprite", emptySnapshot)

        accessor.writeMapToJson(hashMapOf<UUID, Any>())
        undoManager.popUndo("scene", "sprite", emptySnapshot)

        assertEquals("stored", accessor.readMapFromJson()[key])
    }

    @Test
    fun testUndoKeepsDeviceValuesStoredSince() {
        val key = UUID.randomUUID()
        val accessor = DeviceVariableAccessor(projectDir)
        accessor.writeMapToJson(hashMapOf(key to "old"))
        undoManager.pushState("scene", "sprite", emptySnapshot)

        accessor.writeMapToJson(hashMapOf(key to "new"))
        undoManager.popUndo("scene", "sprite", emptySnapshot)

        assertEquals("new", accessor.readMapFromJson()[key])
    }

    @Test
    fun testFailedDeviceValueRestoreKeepsCodeXmlAndSnapshot() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>before</xml>")
        DeviceVariableAccessor(projectDir).writeMapToJson(hashMapOf(UUID.randomUUID() to "stored"))
        undoManager.pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>after</xml>")
        File(projectDir, "DeviceVariables.json").writeText("not json")

        assertNull(undoManager.popUndo("scene", "sprite", emptySnapshot))
        assertEquals("<xml>after</xml>", codeFile.readText())
        assertEquals("not json", File(projectDir, "DeviceVariables.json").readText())
        assertTrue(undoManager.canUndo())
    }

    @Test
    fun testRevertReturnsValuesOfRevertedState() {
        val list = UserList("list", mutableListOf<Any>("before undo"))
        undoManager.pushState("scene", "sprite", emptySnapshot)
        undoManager.popUndo("scene", "sprite", snapshotWithList(list))

        val reverted = undoManager.revertRestore()

        assertNotNull(reverted)
        assertEquals(listOf<Any>("before undo"), reverted!!.variableSnapshot.savedUserLists[0].value)
    }

    @Test
    fun testPushCapturedClearsRedoWithoutComparing() {
        undoManager.pushState("scene", "sprite", emptySnapshot)
        undoManager.popUndo("scene", "sprite", emptySnapshot)
        assertTrue(undoManager.canRedo())

        val captured = undoManager.captureState("scene", "sprite", emptySnapshot)!!
        undoManager.pushCaptured(captured)

        assertTrue(undoManager.canUndo())
        assertFalse(undoManager.canRedo())
    }

    @Test
    fun testUndoRedoCycle() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>original</xml>")
        undoManager.pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>modified</xml>")

        val undone = undoManager.popUndo("scene", "sprite", emptySnapshot)
        assertEquals("<xml>original</xml>", codeFile.readText())
        assertEquals("scene", undone!!.sceneName)
        assertEquals("sprite", undone.spriteName)
        assertTrue(undoManager.canRedo())

        undoManager.popRedo("scene", "sprite", emptySnapshot)
        assertEquals("<xml>modified</xml>", codeFile.readText())
        assertTrue(undoManager.canUndo())
        assertFalse(undoManager.canRedo())
    }

    @Test
    fun testNewEditAfterUndoClearsRedo() {
        undoManager.pushState("scene", "sprite", emptySnapshot)
        undoManager.popUndo("scene", "sprite", emptySnapshot)
        assertTrue(undoManager.canRedo())

        undoManager.pushState("scene", "sprite", emptySnapshot)

        assertFalse(undoManager.canRedo())
    }

    @Test
    fun testUndoesStepsInReverseOrder() {
        val codeFile = File(projectDir, "code.xml")
        for (i in 1..3) {
            codeFile.writeText("<xml>state-$i</xml>")
            undoManager.pushState("scene", "sprite", emptySnapshot)
        }
        codeFile.writeText("<xml>state-4</xml>")

        for (i in 3 downTo 1) {
            undoManager.popUndo("scene", "sprite", emptySnapshot)
            assertEquals("<xml>state-$i</xml>", codeFile.readText())
        }
        assertFalse(undoManager.canUndo())
    }

    @Test
    fun testAbandonRestoreMovesStepBackWithoutTouchingCodeXml() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>before</xml>")
        undoManager.pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>after</xml>")
        undoManager.popUndo("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>written back</xml>")

        undoManager.abandonRestore()

        assertFalse(undoManager.isRestoring())
        assertTrue(undoManager.canUndo())
        assertFalse(undoManager.canRedo())
        assertEquals("<xml>written back</xml>", codeFile.readText())
    }

    @Test
    fun testChangeOfSameLengthIsRecorded() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>aaaa</xml>")
        val captured = undoManager.captureState("scene", "sprite", emptySnapshot)!!
        codeFile.writeText("<xml>bbbb</xml>")

        assertTrue(undoManager.pushCapturedIfChanged(captured))
        assertTrue(undoManager.canUndo())
    }

    @Test
    fun testFinishingUnchangedEditKeepsRedo() {
        undoManager.pushState("scene", "sprite", emptySnapshot)
        undoManager.popUndo("scene", "sprite", emptySnapshot)
        undoManager.confirmRestore()
        val filesBefore = historyDir.list()!!.toSet()
        val values = snapshotWithList(UserList("list", mutableListOf<Any>("a")))

        assertTrue(undoManager.beginEdit("scene", "sprite", values))
        assertTrue("Opening an editor must not touch Redo", undoManager.canRedo())
        assertFalse(undoManager.finishEdit(values))

        assertFalse(undoManager.canUndo())
        assertTrue(undoManager.canRedo())
        assertEquals(filesBefore, historyDir.list()!!.toSet())
    }

    @Test
    fun testFinishingChangedEditRecordsStep() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>before</xml>")
        undoManager.beginEdit("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>after</xml>")

        assertTrue(undoManager.finishEdit(emptySnapshot))
        assertFalse(undoManager.hasOpenEdit())

        undoManager.popUndo("scene", "sprite", emptySnapshot)
        assertEquals("<xml>before</xml>", codeFile.readText())
    }

    @Test
    fun testFinishingEditRecordsChangedValuesOnly() {
        val list = UserList("list", mutableListOf<Any>("a"))
        undoManager.beginEdit("scene", "sprite", snapshotWithList(list))
        list.value[0] = "b"

        assertTrue(undoManager.finishEdit(snapshotWithList(list)))

        val entry = undoManager.popUndo("scene", "sprite", snapshotWithList(list))
        assertEquals(listOf<Any>("a"), entry!!.variableSnapshot.savedUserLists[0].value)
    }

    @Test
    fun testLateEndOfOldSessionKeepsNewHistory() {
        val oldSession = ProjectUndoManager.startSession(projectDir)
        ProjectUndoManager.forProject(projectDir).pushState("scene", "sprite", emptySnapshot)

        val newSession = ProjectUndoManager.startSession(projectDir)
        assertFalse(ProjectUndoManager.forProject(projectDir).canUndo())
        ProjectUndoManager.forProject(projectDir).pushState("scene", "sprite", emptySnapshot)

        ProjectUndoManager.endSession(projectDir, oldSession)
        assertTrue(ProjectUndoManager.forProject(projectDir).canUndo())

        ProjectUndoManager.endSession(projectDir, newSession)
        assertFalse(ProjectUndoManager.forProject(projectDir).canUndo())
    }

    @Test
    fun testNewSessionKeepsStepThatIsStillRestoring() {
        val codeFile = File(projectDir, "code.xml")
        codeFile.writeText("<xml>before</xml>")
        val manager = ProjectUndoManager.forProject(projectDir)
        manager.pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText("<xml>after</xml>")
        manager.popUndo("scene", "sprite", emptySnapshot)

        ProjectUndoManager.startSession(projectDir)

        assertSame(manager, ProjectUndoManager.forProject(projectDir))
        assertNotNull(manager.revertRestore())
        assertEquals("<xml>after</xml>", codeFile.readText())
    }

    @Test
    fun testForProjectKeepsRestoringManagerWhoseFilesAreGone() {
        val manager = ProjectUndoManager.forProject(projectDir)
        manager.pushState("scene", "sprite", emptySnapshot)
        manager.popUndo("scene", "sprite", emptySnapshot)
        historyDir.deleteRecursively()

        assertSame(manager, ProjectUndoManager.forProject(projectDir))
        manager.confirmRestore()
        assertNotSame(manager, ProjectUndoManager.forProject(projectDir))
    }

    @Test
    fun testForProjectDropsOpenEditWhoseFileIsGone() {
        val manager = ProjectUndoManager.forProject(projectDir)
        manager.beginEdit("scene", "sprite", emptySnapshot)
        historyDir.deleteRecursively()

        assertFalse(ProjectUndoManager.forProject(projectDir).hasOpenEdit())
    }

    @Test
    fun testStepWithoutSnapshotIsNotRecorded() {
        val codeFile = File(projectDir, "code.xml")
        val compared = undoManager.captureState("scene", "sprite", emptySnapshot)!!
        val published = undoManager.captureState("scene", "sprite", emptySnapshot)!!
        historyDir.listFiles()!!.forEach { it.delete() }
        codeFile.writeText("<xml>changed</xml>")

        assertFalse(undoManager.pushCapturedIfChanged(compared))
        assertFalse(undoManager.pushCaptured(published))
        assertFalse(undoManager.canUndo())
    }

    @Test
    fun testForProjectDeletesHistoryOfOtherProjects() {
        val staleHistory = File(historyDir.parentFile, "otherProject").apply { mkdirs() }
        File(staleHistory, "snap_1.xml").createNewFile()

        ProjectUndoManager.forProject(projectDir)

        assertFalse(staleHistory.exists())
    }

    @Test
    fun testIsRestoringUntilConfirmed() {
        undoManager.pushState("scene", "sprite", emptySnapshot)
        undoManager.popUndo("scene", "sprite", emptySnapshot)
        assertTrue(undoManager.isRestoring())
        undoManager.confirmRestore()
        assertFalse(undoManager.isRestoring())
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
