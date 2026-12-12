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

import android.util.Log
import androidx.annotation.VisibleForTesting
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.io.DeviceListAccessor
import org.catrobat.catroid.io.DeviceUserDataAccessor
import org.catrobat.catroid.io.DeviceVariableAccessor
import org.catrobat.catroid.io.StorageOperations
import org.catrobat.catroid.io.XstreamSerializer
import java.io.File
import java.io.IOException

/**
 * Undo/redo history of one project. Snapshots live in the app cache, outside the project
 * directory, so they never end up in copies, exports or uploads and cannot collide with scenes.
 */
class ProjectUndoManager @JvmOverloads constructor(
    private val projectDir: File,
    private val undoDir: File = historyDirectoryFor(projectDir)
) {

    private val undoStack = mutableListOf<UndoEntry>()
    private val redoStack = mutableListOf<UndoEntry>()
    private var pendingRestore: PendingRestore? = null

    private data class PendingRestore(
        val entry: UndoEntry,
        val counterpart: UndoEntry,
        val isUndo: Boolean
    )

    data class VariableSnapshot(
        @JvmField val savedUserVariables: List<UserVariable>,
        @JvmField val savedMultiplayerVariables: List<UserVariable>,
        @JvmField val savedUserLists: List<UserList>,
        @JvmField val savedLocalUserVariables: List<UserVariable>,
        @JvmField val savedLocalLists: List<UserList>
    )

    data class UndoEntry(
        @JvmField val snapshotFileName: String,
        @JvmField val sceneName: String,
        @JvmField val spriteName: String,
        @JvmField val variableSnapshot: VariableSnapshot
    )

    init {
        // History metadata is kept in memory only, so files left by an earlier process are orphans.
        undoDir.listFiles()?.forEach { file ->
            if (!file.deleteRecursively()) {
                Log.w(TAG, "Failed to delete stale snapshot on init: ${file.absolutePath}")
            }
        }
        if (!undoDir.exists() && !undoDir.mkdirs()) {
            Log.e(TAG, "Failed to create undo history directory: ${undoDir.absolutePath}")
        }
    }

    /** Records the current code.xml as a new undo step. Returns false if nothing was recorded. */
    fun pushState(
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): Boolean {
        val entry = captureState(sceneName, spriteName, variableSnapshot) ?: return false
        addUndoStep(entry)
        return true
    }

    /** Takes a snapshot without publishing it; see [pushCapturedIfChanged] and [discardCaptured]. */
    fun captureState(
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): UndoEntry? = createEntry(SNAPSHOT_PREFIX, sceneName, spriteName, variableSnapshot)

    /** Publishes [entry] only if code.xml has changed since it was captured. */
    fun pushCapturedIfChanged(entry: UndoEntry): Boolean {
        val snapshot = File(undoDir, entry.snapshotFileName)
        val currentCodeFile = File(projectDir, Constants.CODE_XML_FILE_NAME)
        val changed = try {
            !snapshot.readBytes().contentEquals(currentCodeFile.readBytes())
        } catch (e: IOException) {
            Log.e(TAG, "Cannot compare snapshot with code.xml", e)
            true
        }
        if (!changed) {
            discardCaptured(entry)
            return false
        }
        addUndoStep(entry)
        return true
    }

    fun discardCaptured(entry: UndoEntry) = deleteSnapshotFile(entry)

    /** Publishes [entry] without comparing, for an edit that is applied but could not be saved. */
    fun pushCaptured(entry: UndoEntry) = addUndoStep(entry)

    private fun addUndoStep(entry: UndoEntry) {
        confirmRestore()
        undoStack.add(entry)
        redoStack.forEach { deleteSnapshotFile(it) }
        redoStack.clear()
        trim(undoStack)
    }

    fun peekUndo(): UndoEntry? = undoStack.lastOrNull()

    fun peekRedo(): UndoEntry? = redoStack.lastOrNull()

    fun popUndo(
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): UndoEntry? = pop(true, sceneName, spriteName, variableSnapshot)

    fun popRedo(
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): UndoEntry? = pop(false, sceneName, spriteName, variableSnapshot)

    /**
     * Writes the newest entry of one stack to code.xml and records the current state on the
     * other. On failure nothing changes. Until [confirmRestore] the step can be taken back with
     * [revertRestore], for example when the restored project fails to load.
     */
    private fun pop(
        isUndo: Boolean,
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): UndoEntry? {
        confirmRestore()
        val from = if (isUndo) undoStack else redoStack
        val to = if (isUndo) redoStack else undoStack
        val counterpartPrefix = if (isUndo) REDO_PREFIX else SNAPSHOT_PREFIX
        val entry = from.lastOrNull() ?: return null
        val counterpart = createEntry(counterpartPrefix, sceneName, spriteName, variableSnapshot)
            ?: return null

        XstreamSerializer.blockSavesFor(projectDir)
        if (!restoreSnapshot(entry)) {
            XstreamSerializer.unblockSaves()
            deleteSnapshotFile(counterpart)
            return null
        }

        from.removeAt(from.size - 1)
        to.add(counterpart)
        trim(to)
        pendingRestore = PendingRestore(entry, counterpart, isUndo)
        return entry.copy(variableSnapshot = deepCopy(entry.variableSnapshot))
    }

    fun isRestoring(): Boolean = pendingRestore != null

    fun confirmRestore() {
        val pending = pendingRestore ?: return
        pendingRestore = null
        XstreamSerializer.unblockSaves()
        deleteSnapshotFile(pending.entry)
    }

    /**
     * Puts code.xml and both stacks back to the state before the last undo or redo. If this
     * fails the restore stays pending, so it can be retried and saves stay blocked meanwhile.
     */
    fun revertRestore(): Boolean {
        val pending = pendingRestore ?: return false
        if (!restoreSnapshot(pending.counterpart)) {
            return false
        }
        pendingRestore = null
        XstreamSerializer.unblockSaves()
        (if (pending.isUndo) redoStack else undoStack).remove(pending.counterpart)
        deleteSnapshotFile(pending.counterpart)
        (if (pending.isUndo) undoStack else redoStack).add(pending.entry)
        return true
    }

    private fun createEntry(
        prefix: String,
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): UndoEntry? {
        val currentCodeFile = File(projectDir, Constants.CODE_XML_FILE_NAME)
        if (!currentCodeFile.exists()) {
            return null
        }
        if (!undoDir.isDirectory && !undoDir.mkdirs()) {
            Log.e(TAG, "Failed to create undo history directory: ${undoDir.absolutePath}")
            return null
        }
        var snapshotFile: File? = null
        return try {
            snapshotFile = File.createTempFile(prefix, ".xml", undoDir)
            StorageOperations.copyFile(currentCodeFile, snapshotFile)
            for (name in DEVICE_DATA_FILE_NAMES) {
                val deviceFile = File(projectDir, name)
                if (deviceFile.exists()) {
                    StorageOperations.copyFile(deviceFile, deviceDataSnapshot(snapshotFile.name, name))
                }
            }
            UndoEntry(snapshotFile.name, sceneName, spriteName, deepCopy(variableSnapshot))
        } catch (e: IOException) {
            if (snapshotFile != null) {
                deleteSnapshotFiles(snapshotFile.name)
            }
            Log.e(TAG, "Failed to record undo state", e)
            null
        }
    }

    private fun restoreSnapshot(entry: UndoEntry): Boolean {
        val snapshotFile = File(undoDir, entry.snapshotFileName)
        val currentCodeFile = File(projectDir, Constants.CODE_XML_FILE_NAME)
        val stagingFile = File(undoDir, RESTORE_FILE_NAME)
        return try {
            StorageOperations.copyFile(snapshotFile, stagingFile)
            if (stagingFile.length() != snapshotFile.length()) {
                throw IOException("Incomplete copy of ${snapshotFile.absolutePath}")
            }
            if (!stagingFile.renameTo(currentCodeFile)) {
                throw IOException("Cannot replace ${currentCodeFile.absolutePath}")
            }
            restoreDeviceValues(entry.snapshotFileName)
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to restore snapshot ${entry.snapshotFileName}", e)
            if (stagingFile.exists() && !stagingFile.delete()) {
                Log.w(TAG, "Failed to delete staging file: ${stagingFile.absolutePath}")
            }
            false
        }
    }

    /**
     * The loader drops device values of variables and lists the restored code.xml lacks. Adding
     * back the values saved with the snapshot lets a later undo or redo recover them, without
     * reverting values the program stored since.
     */
    private fun restoreDeviceValues(snapshotFileName: String) {
        listOf<DeviceUserDataAccessor>(DeviceVariableAccessor(projectDir), DeviceListAccessor(projectDir))
            .forEach { accessor ->
                val saved = deviceDataSnapshot(snapshotFileName, accessor.deviceFileName())
                if (!saved.exists()) {
                    return@forEach
                }
                try {
                    accessor.addMissingValuesFrom(saved)
                } catch (e: IOException) {
                    Log.e(TAG, "Failed to restore device values from ${saved.absolutePath}", e)
                }
            }
    }

    private fun deviceDataSnapshot(snapshotFileName: String, deviceFileName: String) =
        File(undoDir, "$snapshotFileName.$deviceFileName")

    private fun trim(stack: MutableList<UndoEntry>) {
        while (stack.size > MAX_UNDO_STEPS) {
            deleteSnapshotFile(stack.removeAt(0))
        }
    }

    private fun deleteSnapshotFile(entry: UndoEntry) = deleteSnapshotFiles(entry.snapshotFileName)

    private fun deleteSnapshotFiles(snapshotFileName: String) {
        val files = listOf(File(undoDir, snapshotFileName)) +
            DEVICE_DATA_FILE_NAMES.map { deviceDataSnapshot(snapshotFileName, it) }
        files.filter { it.exists() && !it.delete() }
            .forEach { Log.w(TAG, "Failed to delete snapshot file: ${it.absolutePath}") }
    }

    private fun hasAllSnapshotFiles(): Boolean =
        (undoStack + redoStack).all { File(undoDir, it.snapshotFileName).exists() }

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun hasHistory(): Boolean = canUndo() || canRedo()

    fun clearHistory() {
        if (pendingRestore != null) {
            XstreamSerializer.unblockSaves()
        }
        pendingRestore = null
        undoStack.clear()
        redoStack.clear()
        undoDir.listFiles()?.forEach { file ->
            if (!file.deleteRecursively()) {
                Log.w(TAG, "Failed to delete snapshot file: ${file.absolutePath}")
            }
        }
    }

    companion object {
        private val TAG = ProjectUndoManager::class.java.simpleName
        private const val MAX_UNDO_STEPS = 20
        private const val SNAPSHOT_PREFIX = "snap_"
        private const val REDO_PREFIX = "redo_"
        private const val RESTORE_FILE_NAME = "restore.tmp"
        private val DEVICE_DATA_FILE_NAMES =
            listOf(Constants.DEVICE_VARIABLE_JSON_FILE_NAME, Constants.DEVICE_LIST_JSON_FILE_NAME)

        private var historyRoot: File? = null
        private var current: ProjectUndoManager? = null

        private fun deepCopy(snapshot: VariableSnapshot): VariableSnapshot = VariableSnapshot(
            copyVariables(snapshot.savedUserVariables),
            copyVariables(snapshot.savedMultiplayerVariables),
            copyLists(snapshot.savedUserLists),
            copyVariables(snapshot.savedLocalUserVariables),
            copyLists(snapshot.savedLocalLists)
        )

        private fun copyVariables(variables: List<UserVariable>): List<UserVariable> =
            variables.mapTo(ArrayList(variables.size)) { UserVariable(it.name, it.value) }

        private fun copyLists(lists: List<UserList>): List<UserList> =
            lists.mapTo(ArrayList(lists.size)) { UserList(it) }

        @JvmStatic
        @Synchronized
        fun historyDirectoryFor(projectDir: File): File {
            val root = historyRoot ?: File(Constants.CACHE_DIRECTORY, Constants.UNDO_DIRECTORY_NAME)
            return File(root, projectDir.name)
        }

        /** Snapshot code.xml files that back an undo or redo step of the project in [projectDir]. */
        @JvmStatic
        @Synchronized
        fun snapshotFilesFor(projectDir: File): List<File> {
            val manager = activeManagerFor(projectDir) ?: return emptyList()
            return (manager.undoStack + manager.redoStack + listOfNotNull(manager.pendingRestore?.entry))
                .map { File(manager.undoDir, it.snapshotFileName) }
        }

        @JvmStatic
        @Synchronized
        fun hasHistory(projectDir: File): Boolean = activeManagerFor(projectDir)?.hasHistory() == true

        private fun activeManagerFor(projectDir: File): ProjectUndoManager? = current?.takeIf {
            it.projectDir.absoluteFile == projectDir.absoluteFile && it.hasAllSnapshotFiles()
        }

        /** One history per open project, shared by all sprite screens of that project. */
        @JvmStatic
        @Synchronized
        fun forProject(projectDir: File): ProjectUndoManager {
            activeManagerFor(projectDir)?.let { return it }
            current?.clearHistory()
            return ProjectUndoManager(projectDir).also { current = it }
        }

        @JvmStatic
        @Synchronized
        fun clearUndoHistoryForProject(projectDir: File) {
            val manager = current
            if (manager != null && manager.projectDir.absoluteFile == projectDir.absoluteFile) {
                manager.clearHistory()
                current = null
            }
            val undoDir = historyDirectoryFor(projectDir)
            if (undoDir.exists() && !undoDir.deleteRecursively()) {
                Log.w(TAG, "Failed to delete undo directory: ${undoDir.absolutePath}")
            }
        }

        @VisibleForTesting
        @JvmStatic
        @Synchronized
        fun setHistoryRootForTesting(root: File?) {
            historyRoot = root
            current = null
        }
    }
}
