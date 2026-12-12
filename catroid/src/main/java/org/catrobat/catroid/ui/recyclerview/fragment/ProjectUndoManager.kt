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
import org.catrobat.catroid.io.StorageOperations
import java.io.File
import java.io.IOException

class ProjectUndoManager(private val projectDir: File) {

    private val undoDir: File = File(projectDir, Constants.UNDO_DIRECTORY_NAME)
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
        if (undoDir.exists()) {
            val currentTime = System.currentTimeMillis()
            undoDir.listFiles()?.forEach { file ->
                if (currentTime - file.lastModified() > UNDO_SNAPSHOT_TTL_MS && file.exists() && !file.delete()) {
                    Log.w(TAG, "Failed to delete stale snapshot on init: ${file.absolutePath}")
                }
            }
        } else if (!undoDir.mkdirs()) {
            Log.e(TAG, "Failed to create undo history directory: ${undoDir.absolutePath}")
        }
    }

    fun pushState(
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ) {
        confirmRestore()
        val entry = createEntry(SNAPSHOT_PREFIX, sceneName, spriteName, variableSnapshot) ?: return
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
     * Writes the newest entry of [from] to code.xml and records the current state on [to].
     * On failure nothing changes. Until [confirmRestore] the step can be taken back with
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

        if (!restoreSnapshot(entry)) {
            deleteSnapshotFile(counterpart)
            return null
        }

        from.removeAt(from.size - 1)
        to.add(counterpart)
        trim(to)
        pendingRestore = PendingRestore(entry, counterpart, isUndo)
        return entry.copy(variableSnapshot = deepCopy(entry.variableSnapshot))
    }

    fun confirmRestore() {
        val pending = pendingRestore ?: return
        pendingRestore = null
        deleteSnapshotFile(pending.entry)
    }

    /** Puts code.xml and both stacks back to the state before the last undo or redo. */
    fun revertRestore(): Boolean {
        val pending = pendingRestore ?: return false
        if (!restoreSnapshot(pending.counterpart)) {
            return false
        }
        pendingRestore = null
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
        if (!undoDir.exists() && !undoDir.mkdirs()) {
            Log.e(TAG, "Failed to create undo history directory: ${undoDir.absolutePath}")
            return null
        }
        var snapshotFile: File? = null
        return try {
            snapshotFile = File.createTempFile(prefix, ".xml", undoDir)
            StorageOperations.copyFile(currentCodeFile, snapshotFile)
            UndoEntry(snapshotFile.name, sceneName, spriteName, deepCopy(variableSnapshot))
        } catch (e: IOException) {
            if (snapshotFile != null && snapshotFile.exists() && !snapshotFile.delete()) {
                Log.w(TAG, "Failed to delete orphaned snapshot: ${snapshotFile.absolutePath}")
            }
            Log.e(TAG, "Failed to record undo state", e)
            null
        }
    }

    private fun restoreSnapshot(entry: UndoEntry): Boolean {
        val snapshotFile = File(undoDir, entry.snapshotFileName)
        val currentCodeFile = File(projectDir, Constants.CODE_XML_FILE_NAME)
        val stagingFile = File(projectDir, Constants.CODE_XML_FILE_NAME + RESTORE_SUFFIX)
        return try {
            StorageOperations.copyFile(snapshotFile, stagingFile)
            if (!stagingFile.renameTo(currentCodeFile)) {
                throw IOException("Cannot replace ${currentCodeFile.absolutePath}")
            }
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to restore snapshot ${entry.snapshotFileName}", e)
            if (stagingFile.exists() && !stagingFile.delete()) {
                Log.w(TAG, "Failed to delete staging file: ${stagingFile.absolutePath}")
            }
            false
        }
    }

    private fun trim(stack: MutableList<UndoEntry>) {
        while (stack.size > MAX_UNDO_STEPS) {
            deleteSnapshotFile(stack.removeAt(0))
        }
    }

    private fun deleteSnapshotFile(entry: UndoEntry) {
        val file = File(undoDir, entry.snapshotFileName)
        if (file.exists() && !file.delete()) {
            Log.w(TAG, "Failed to delete snapshot file: ${file.absolutePath}")
        }
    }

    private fun hasAllSnapshotFiles(): Boolean =
        (undoStack + redoStack).all { File(undoDir, it.snapshotFileName).exists() }

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun clearHistory() {
        pendingRestore = null
        undoStack.clear()
        redoStack.clear()
        undoDir.listFiles()?.forEach { file ->
            if (file.exists() && !file.delete()) {
                Log.w(TAG, "Failed to delete snapshot file: ${file.absolutePath}")
            }
        }
    }

    companion object {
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

        private val TAG = ProjectUndoManager::class.java.simpleName
        private const val MAX_UNDO_STEPS = 20
        private const val UNDO_SNAPSHOT_TTL_MS = 60 * 60 * 1000L // 1 hour
        private const val SNAPSHOT_PREFIX = "snap_"
        private const val REDO_PREFIX = "redo_"
        private const val RESTORE_SUFFIX = ".restore"

        private var current: ProjectUndoManager? = null

        /** One history per open project, shared by all sprite screens of that project. */
        @JvmStatic
        @Synchronized
        fun forProject(projectDir: File): ProjectUndoManager {
            val manager = current
            if (manager != null && manager.projectDir.absoluteFile == projectDir.absoluteFile &&
                manager.hasAllSnapshotFiles()
            ) {
                return manager
            }
            manager?.clearHistory()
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
            val undoDir = File(projectDir, Constants.UNDO_DIRECTORY_NAME)
            if (undoDir.exists()) {
                undoDir.listFiles()?.forEach { file ->
                    if (file.exists() && !file.delete()) {
                        Log.w(TAG, "Failed to delete project snapshot file: ${file.absolutePath}")
                    }
                }
                if (undoDir.exists() && !undoDir.delete()) {
                    Log.w(TAG, "Failed to delete undo directory: ${undoDir.absolutePath}")
                }
            }
        }

        @VisibleForTesting
        @JvmStatic
        @Synchronized
        fun resetForTesting() {
            current = null
        }
    }
}
