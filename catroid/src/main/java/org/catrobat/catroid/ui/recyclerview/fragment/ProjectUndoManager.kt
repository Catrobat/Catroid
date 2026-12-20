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
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Undo/redo history of one script editing session. Snapshots live in the app cache, outside the
 * project directory, so they never end up in copies, exports or uploads and cannot collide with
 * scenes. All stack access is synchronized, because look cleanup reads it on a loader thread.
 */
class ProjectUndoManager @JvmOverloads constructor(
    private val projectDir: File,
    private val undoDir: File = historyDirectoryFor(projectDir)
) {

    private val undoStack = mutableListOf<UndoEntry>()
    private val redoStack = mutableListOf<UndoEntry>()
    private var pendingRestore: PendingRestore? = null
    private var openEdit: UndoEntry? = null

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
        deleteStagingFile()
        if (!undoDir.exists() && !undoDir.mkdirs()) {
            Log.e(TAG, "Failed to create undo history directory: ${undoDir.absolutePath}")
        }
    }

    /** Records the current code.xml as a new undo step. Returns false if nothing was recorded. */
    @Synchronized
    fun pushState(
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): Boolean {
        val entry = captureState(sceneName, spriteName, variableSnapshot) ?: return false
        return addUndoStep(entry)
    }

    /** Takes a snapshot without publishing it; see [pushCapturedIfChanged] and [discardCaptured]. */
    @Synchronized
    fun captureState(
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): UndoEntry? = createEntry(SNAPSHOT_PREFIX, sceneName, spriteName, variableSnapshot)

    /** Publishes [entry] only if code.xml has changed since it was captured. */
    @Synchronized
    fun pushCapturedIfChanged(entry: UndoEntry): Boolean {
        val snapshot = File(undoDir, entry.snapshotFileName)
        if (!snapshot.exists()) {
            // Android may clear the cache at any time; a step without its snapshot cannot be undone.
            discardCaptured(entry)
            return false
        }
        val currentCodeFile = File(projectDir, Constants.CODE_XML_FILE_NAME)
        val changed = try {
            !haveSameContent(snapshot, currentCodeFile)
        } catch (e: IOException) {
            Log.e(TAG, "Cannot compare snapshot with code.xml", e)
            true
        }
        if (!changed) {
            discardCaptured(entry)
            return false
        }
        return addUndoStep(entry)
    }

    @Synchronized
    fun discardCaptured(entry: UndoEntry) = deleteSnapshotFile(entry)

    /** Publishes [entry] without comparing, for an edit that is applied but could not be saved. */
    @Synchronized
    fun pushCaptured(entry: UndoEntry): Boolean = addUndoStep(entry)

    /** Takes a snapshot for an edit that may turn out to change nothing; see [finishEdit]. */
    @Synchronized
    fun beginEdit(sceneName: String, spriteName: String, variableSnapshot: VariableSnapshot): Boolean {
        openEdit?.let { discardCaptured(it) }
        openEdit = captureState(sceneName, spriteName, variableSnapshot)
        return openEdit != null
    }

    @Synchronized
    fun hasOpenEdit(): Boolean = openEdit != null

    /**
     * Publishes the open edit if code.xml or a variable or list value has changed since
     * [beginEdit], and discards it otherwise. Values are compared separately because code.xml
     * does not contain them.
     */
    @Synchronized
    fun finishEdit(currentValues: VariableSnapshot): Boolean {
        val entry = openEdit ?: return false
        openEdit = null
        if (haveSameValues(entry.variableSnapshot, currentValues)) {
            return pushCapturedIfChanged(entry)
        }
        return addUndoStep(entry)
    }

    /** Returns false if the snapshot is gone; Redo is cleared either way, since the project changed. */
    private fun addUndoStep(entry: UndoEntry): Boolean {
        confirmRestore()
        redoStack.forEach { deleteSnapshotFile(it) }
        redoStack.clear()
        if (!File(undoDir, entry.snapshotFileName).exists()) {
            discardCaptured(entry)
            return false
        }
        undoStack.add(entry)
        trim(undoStack)
        return true
    }

    @Synchronized
    fun peekUndo(): UndoEntry? = undoStack.lastOrNull()

    @Synchronized
    fun peekRedo(): UndoEntry? = redoStack.lastOrNull()

    @Synchronized
    fun popUndo(
        sceneName: String,
        spriteName: String,
        variableSnapshot: VariableSnapshot
    ): UndoEntry? = pop(true, sceneName, spriteName, variableSnapshot)

    @Synchronized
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

        if (!restoreSnapshot(entry)) {
            deleteSnapshotFile(counterpart)
            return null
        }

        from.removeAt(from.size - 1)
        // Trimmed on confirmation, so a rollback does not lose the oldest step.
        to.add(counterpart)
        pendingRestore = PendingRestore(entry, counterpart, isUndo)
        return entry.copy(variableSnapshot = deepCopy(entry.variableSnapshot))
    }

    @Synchronized
    fun isRestoring(): Boolean = pendingRestore != null

    @Synchronized
    fun confirmRestore() {
        val pending = pendingRestore ?: return
        pendingRestore = null
        deleteSnapshotFile(pending.entry)
        trim(if (pending.isUndo) redoStack else undoStack)
    }

    /**
     * Puts code.xml and both stacks back to the state before the last undo or redo, and returns
     * the state that was put back so its variable values can be applied. If this fails the
     * restore stays pending and can be retried.
     */
    @Synchronized
    fun revertRestore(): UndoEntry? {
        val pending = pendingRestore ?: return null
        if (!restoreSnapshot(pending.counterpart)) {
            return null
        }
        moveBack(pending)
        return pending.counterpart.copy(variableSnapshot = deepCopy(pending.counterpart.variableSnapshot))
    }

    /**
     * Puts both stacks back to the state before the last undo or redo without touching
     * code.xml, for when the caller has already written the earlier project back itself.
     */
    @Synchronized
    fun abandonRestore() {
        moveBack(pendingRestore ?: return)
    }

    private fun moveBack(pending: PendingRestore) {
        pendingRestore = null
        (if (pending.isUndo) redoStack else undoStack).remove(pending.counterpart)
        deleteSnapshotFile(pending.counterpart)
        (if (pending.isUndo) undoStack else redoStack).add(pending.entry)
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

    /**
     * Copies the snapshot next to code.xml and renames it over code.xml. The copy must be in the
     * project directory: the cache and the project can be on different file systems, where a
     * rename fails.
     */
    private fun restoreSnapshot(entry: UndoEntry): Boolean {
        val snapshotFile = File(undoDir, entry.snapshotFileName)
        val currentCodeFile = File(projectDir, Constants.CODE_XML_FILE_NAME)
        val stagingFile = File(projectDir, RESTORE_FILE_NAME)
        return try {
            StorageOperations.copyFile(snapshotFile, stagingFile)
            if (stagingFile.length() != snapshotFile.length()) {
                throw IOException("Incomplete copy of ${snapshotFile.absolutePath}")
            }
            // Only adds missing values, so it is harmless if replacing code.xml fails afterwards.
            restoreDeviceValues(entry.snapshotFileName)
            Files.move(stagingFile.toPath(), currentCodeFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to restore snapshot ${entry.snapshotFileName}", e)
            deleteStagingFile()
            false
        }
    }

    private fun deleteStagingFile() {
        val stagingFile = File(projectDir, RESTORE_FILE_NAME)
        if (stagingFile.exists() && !stagingFile.delete()) {
            Log.w(TAG, "Failed to delete staging file: ${stagingFile.absolutePath}")
        }
    }

    /**
     * The loader drops device values of variables and lists the restored code.xml lacks. Adding
     * back the values saved with the snapshot lets a later undo or redo recover them, without
     * reverting values the program stored since. Throws if they cannot be written, so the
     * restore fails and the snapshot is kept.
     */
    @Throws(IOException::class)
    private fun restoreDeviceValues(snapshotFileName: String) {
        listOf<DeviceUserDataAccessor>(DeviceVariableAccessor(projectDir), DeviceListAccessor(projectDir))
            .forEach { accessor ->
                val saved = deviceDataSnapshot(snapshotFileName, accessor.deviceFileName())
                if (saved.exists()) {
                    accessor.addMissingValuesFrom(saved)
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

    @Synchronized
    private fun hasAllSnapshotFiles(): Boolean = snapshotFiles().all { it.exists() }

    @Synchronized
    private fun snapshotFiles(): List<File> =
        (undoStack + redoStack + listOfNotNull(pendingRestore?.entry, openEdit))
            .map { File(undoDir, it.snapshotFileName) }

    private fun belongsTo(directory: File): Boolean = projectDir.absoluteFile == directory.absoluteFile

    @Synchronized
    fun canUndo(): Boolean = undoStack.isNotEmpty()

    @Synchronized
    fun canRedo(): Boolean = redoStack.isNotEmpty()

    @Synchronized
    fun clearHistory() {
        pendingRestore = null
        openEdit = null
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
        /** Staging copy of code.xml in the project directory while a step is restored. */
        const val RESTORE_FILE_NAME = "undo_restore.tmp"
        private val DEVICE_DATA_FILE_NAMES =
            listOf(Constants.DEVICE_VARIABLE_JSON_FILE_NAME, Constants.DEVICE_LIST_JSON_FILE_NAME)

        private var historyRoot: File? = null
        private var current: ProjectUndoManager? = null
        private var session = 0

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

        private fun haveSameValues(first: VariableSnapshot, second: VariableSnapshot): Boolean =
            variableValues(first.savedUserVariables) == variableValues(second.savedUserVariables) &&
                variableValues(first.savedMultiplayerVariables) == variableValues(second.savedMultiplayerVariables) &&
                variableValues(first.savedLocalUserVariables) == variableValues(second.savedLocalUserVariables) &&
                listValues(first.savedUserLists) == listValues(second.savedUserLists) &&
                listValues(first.savedLocalLists) == listValues(second.savedLocalLists)

        private fun variableValues(variables: List<UserVariable>) = variables.associate { it.name to it.value }

        private fun listValues(lists: List<UserList>) = lists.associate { it.name to it.value }

        @Throws(IOException::class)
        private fun haveSameContent(first: File, second: File): Boolean {
            if (first.length() != second.length()) {
                return false
            }
            return first.inputStream().use { firstStream ->
                second.inputStream().use { secondStream -> streamsMatch(firstStream, secondStream) }
            }
        }

        private fun streamsMatch(first: InputStream, second: InputStream): Boolean {
            val firstBuffer = ByteArray(Constants.BUFFER_8K)
            val secondBuffer = ByteArray(Constants.BUFFER_8K)
            do {
                val read = readFully(first, firstBuffer)
                if (readFully(second, secondBuffer) != read || !firstBuffer.contentEquals(secondBuffer)) {
                    return false
                }
            } while (read > 0)
            return true
        }

        /** Fills [buffer] unless the stream ends first; the rest of the buffer is zeroed. */
        private fun readFully(stream: InputStream, buffer: ByteArray): Int {
            var total = 0
            while (total < buffer.size) {
                val read = stream.read(buffer, total, buffer.size - total)
                if (read < 0) {
                    break
                }
                total += read
            }
            buffer.fill(0, total)
            return total
        }

        @JvmStatic
        @Synchronized
        fun historyDirectoryFor(projectDir: File): File {
            val root = historyRoot ?: File(Constants.CACHE_DIRECTORY, Constants.UNDO_DIRECTORY_NAME)
            return File(root, projectDir.name)
        }

        /** Snapshot code.xml files that back an undo or redo step of the project in [projectDir]. */
        @JvmStatic
        @Synchronized
        fun snapshotFilesFor(projectDir: File): List<File> =
            activeManagerFor(projectDir)?.snapshotFiles() ?: emptyList()

        private fun activeManagerFor(projectDir: File): ProjectUndoManager? = current?.takeIf {
            // A restore in progress must still be confirmed or rolled back by the same manager.
            it.belongsTo(projectDir) && (it.isRestoring() || it.hasAllSnapshotFiles())
        }

        /**
         * The history of the script editing session in [projectDir]. Only one project is edited
         * at a time, so histories other projects left in the cache are deleted.
         */
        @JvmStatic
        @Synchronized
        fun forProject(projectDir: File): ProjectUndoManager {
            activeManagerFor(projectDir)?.let { return it }
            current?.clearHistory()
            val undoDir = historyDirectoryFor(projectDir)
            undoDir.parentFile?.listFiles()?.filter { it != undoDir }?.forEach { stale ->
                if (!stale.deleteRecursively()) {
                    Log.w(TAG, "Failed to delete stale undo history: ${stale.absolutePath}")
                }
            }
            return ProjectUndoManager(projectDir, undoDir).also { current = it }
        }

        /**
         * Starts a script editing session and returns its id. Its history is empty, unless a step
         * is still being restored: that needs its files, so the caller ends the history afterwards.
         */
        @JvmStatic
        @Synchronized
        fun startSession(projectDir: File): Int {
            if (current?.let { it.belongsTo(projectDir) && it.isRestoring() } != true) {
                clearUndoHistoryForProject(projectDir)
            }
            return ++session
        }

        @JvmStatic
        @Synchronized
        fun currentSession(): Int = session

        /**
         * Drops the history of [endedSession]. Does nothing if a newer session has started, since
         * Android may destroy a closed screen only after the next one is in use.
         */
        @JvmStatic
        @Synchronized
        fun endSession(projectDir: File, endedSession: Int) {
            if (endedSession == session) {
                clearUndoHistoryForProject(projectDir)
            }
        }

        @JvmStatic
        @Synchronized
        fun clearUndoHistoryForProject(projectDir: File) {
            val manager = current
            if (manager != null && manager.belongsTo(projectDir)) {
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
