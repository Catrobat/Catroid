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

import android.Manifest.permission
import android.annotation.SuppressLint
import android.app.Activity.RESULT_OK
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.preference.PreferenceManager
import android.provider.DocumentsContract
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.annotation.PluralsRes
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.catrobat.catroid.CatroidApplication
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.common.ProjectData
import org.catrobat.catroid.common.SharedPreferenceKeys
import org.catrobat.catroid.content.backwardcompatibility.ProjectMetaDataParser
import org.catrobat.catroid.exceptions.LoadingProjectException
import org.catrobat.catroid.io.StorageOperations
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.io.asynctask.ProjectCopier
import org.catrobat.catroid.io.asynctask.ProjectLoader
import org.catrobat.catroid.io.asynctask.ProjectLoader.ProjectLoadListener
import org.catrobat.catroid.io.asynctask.ProjectUnZipperAndImporter
import org.catrobat.catroid.ui.BottomBar
import org.catrobat.catroid.ui.ProjectActivity
import org.catrobat.catroid.ui.ProjectListActivity
import org.catrobat.catroid.ui.ProjectRenameHelper
import org.catrobat.catroid.ui.UiUtils
import org.catrobat.catroid.ui.filepicker.FilePickerActivity
import org.catrobat.catroid.ui.fragment.ProjectOptionsFragment
import org.catrobat.catroid.ui.recyclerview.adapter.ProjectAdapter
import org.catrobat.catroid.ui.recyclerview.adapter.RVAdapter
import org.catrobat.catroid.ui.recyclerview.adapter.multiselection.MultiSelectionManager
import org.catrobat.catroid.ui.recyclerview.viewholder.CheckableViewHolder
import org.catrobat.catroid.ui.runtimepermissions.RequiresPermissionTask
import org.catrobat.catroid.ui.shortcut.ShortcutDialogHelper
import org.catrobat.catroid.utils.FileMetaDataExtractor
import org.catrobat.catroid.ui.shortcut.ShortcutHelper
import org.catrobat.catroid.utils.ToastUtil
import org.koin.android.ext.android.inject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock

@SuppressLint("NotifyDataSetChanged")
class ProjectListFragment(
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : RecyclerViewFragment<ProjectData?>(), ProjectLoadListener {
    private var items: MutableList<ProjectData> = ArrayList()

    private var filesForUnzipAndImportTask: ArrayList<File>? = null
    private var hasUnzipAndImportTaskFinished = false

    private val coroutineScope = CoroutineScope(Dispatchers.IO)

    private val projectManager: ProjectManager by inject()

    private val lock = ReentrantLock()

    // Tracks a pending shortcut pin after returning from MIUI permission settings
    private var pendingShortcutProjectName: String? = null
    private var pendingShortcutIcon: android.graphics.Bitmap? = null
    private data class DeletedProjectRestorePlan(
        val backupDirectory: File,
        val destinationName: String,
        val originalChangedFlag: Boolean?,
        val shortcutIds: List<String>
    )

    private data class DeletedProjectRestoreMetadata(
        val backupDirectory: File,
        val name: String,
        val languageVersion: Double,
        val hasScenes: Boolean,
        val originalChangedFlag: Boolean?,
        val shortcutIds: List<String>
    )

    override fun onActivityCreated(savedInstance: Bundle?) {
        super.onActivityCreated(savedInstance)
        filesForUnzipAndImportTask = ArrayList()
        hasUnzipAndImportTaskFinished = true
        if (arguments != null) {
            importProject(requireArguments().getParcelable("intent"))
        }
        if (requireActivity().intent?.hasExtra(ProjectListActivity.IMPORT_LOCAL_INTENT) == true) {
            if (adapter != null) {
                adapter.showSettings = false
            }
            actionModeType = IMPORT_LOCAL
        }
        if (savedInstance == null) {
            clearDeletedProjectUndo()
            showUndo(hasDeletedProjectUndo())
        } else {
            showUndo(hasDeletedProjectUndo())
        }
    }

    private fun onImportProjectFinished(success: Boolean) {
        if (!success) {
            ToastUtil.showError(requireContext(), R.string.error_import_project)
        } else {
            ToastUtil.showSuccess(
                requireContext(),
                resources.getQuantityString(
                    R.plurals.imported_projects,
                    filesForUnzipAndImportTask?.size ?: 0,
                    filesForUnzipAndImportTask?.size ?: 0
                )
            )
        }

        getLocalProjectListAsync(object : LoadProjectsListener {
            override fun onProjectsLoaded() {
                setAdapterItems(adapter.projectsSorted)
                filesForUnzipAndImportTask?.clear()
                setShowProgressBar(false)
            }
        })
    }

    private fun onRenameFinished(success: Boolean) {
        if (success) {
            if (hasUnzipAndImportTaskFinished) {
                ToastUtil.showSuccess(
                    requireContext(),
                    getString(R.string.renamed_project)
                )
                filesForUnzipAndImportTask?.clear()
            }

            getLocalProjectListAsync(object : LoadProjectsListener {
                override fun onProjectsLoaded() {
                    setAdapterItems(adapter.projectsSorted)
                    setShowProgressBar(false)
                }
            })
        } else {
            setShowProgressBar(false)
            ToastUtil.showError(requireContext(), R.string.error_rename_project)
        }
    }

    override fun onResume() {
        if (actionModeType != IMPORT_LOCAL) {
            projectManager.currentProject = null
        }

        if (adapter != null) {
            setAdapterItems(adapter.projectsSorted)
            checkForEmptyList()
        }

        getLocalProjectListAsync(object : LoadProjectsListener {
            override fun onProjectsLoaded() {
                if (adapter != null) {
                    setAdapterItems(adapter.projectsSorted)
                    checkForEmptyList()
                    setShowProgressBar(false)
                }
            }
        })

        // After returning from MIUI settings, re-open the dialog to check permission status
        val projectName = pendingShortcutProjectName
        if (projectName != null) {
            val icon = pendingShortcutIcon
            pendingShortcutProjectName = null
            pendingShortcutIcon = null
            coroutineScope.launch {
                val isGranted = context?.let { ShortcutHelper.verifyShortcutPermission(it) } ?: true
                withContext(mainDispatcher) {
                    showPinShortcutDialog(projectName, icon, isGranted)
                }
            }
        }

        showUndo(hasDeletedProjectUndo())
        BottomBar.showBottomBar(requireActivity())
        super.onResume()
    }

    override fun initializeAdapter() {
        getLocalProjectListAsync(object : LoadProjectsListener {
            override fun onProjectsLoaded() {
                sharedPreferenceDetailsKey =
                    SharedPreferenceKeys.SHOW_DETAILS_PROJECTS_PREFERENCE_KEY
                adapter = ProjectAdapter(items)
                onAdapterReady()
            }
        })
    }

    private fun getSortedItemList(): MutableList<ProjectData> {
        val sortedItems = items.toMutableList()
        sortedItems.sortWith(Comparator { project1: ProjectData, project2: ProjectData ->
            project1.name.compareTo(
                project2.name
            )
        })
        return sortedItems
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.menu_undo -> restoreDeletedProject()
            R.id.import_project -> showImportChooser()
            R.id.sort_projects -> sortProjects()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun showUndo(visible: Boolean) {
        (activity as? ProjectListActivity)?.showUndo(visible)
    }

    private fun sortProjects() {
        if (adapter != null) {
            adapter.projectsSorted = !adapter.projectsSorted
            PreferenceManager.getDefaultSharedPreferences(requireContext())
                .edit()
                .putBoolean(
                    SharedPreferenceKeys.SORT_PROJECTS_PREFERENCE_KEY,
                    adapter.projectsSorted
                )
                .apply()
            setAdapterItems(adapter.projectsSorted)
        }
    }

    private fun showImportChooser() {
        setShowProgressBar(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            importUsingSystemFilePicker()
        } else {
            importUsingFilePickerActivity()
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun importUsingSystemFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, Environment.DIRECTORY_DOWNLOADS)
        }
        val title = requireContext().resources.getString(R.string.import_project)
        startActivityForResult(Intent.createChooser(intent, title), REQUEST_IMPORT_PROJECT)
    }

    private fun importUsingFilePickerActivity() {
        object : RequiresPermissionTask(
            PERMISSIONS_REQUEST_IMPORT_FROM_EXTERNAL_STORAGE,
            listOf(permission.READ_EXTERNAL_STORAGE),
            R.string.runtime_permission_general
        ) {
            override fun task() {
                startActivityForResult(
                    Intent(requireContext(), FilePickerActivity::class.java),
                    REQUEST_IMPORT_PROJECT
                )
            }
        }.execute(requireActivity())
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_IMPORT_PROJECT && resultCode == RESULT_OK) {
            importProject(data)
        }
    }

    private fun importProject(data: Intent?) {
        if (data == null) {
            onImportError()
            return
        }
        val uris: ArrayList<Uri> = ArrayList()
        if (data.data == null && !data.hasExtra(Intent.EXTRA_STREAM) && data.clipData == null) {
            onImportError()
            return
        }
        if (data.hasExtra(Intent.EXTRA_STREAM)) {
            val streamExtra = data.extras?.get(Intent.EXTRA_STREAM)
            if (streamExtra is ArrayList<*>) {
                uris.addAll(streamExtra.filterIsInstance<Uri>())
            } else if (streamExtra is Uri) {
                uris.add(streamExtra)
            }
        } else {
            extractAllUris(data, uris)
        }
        try {
            importProjectUris(uris)
        } catch (e: IOException) {
            Log.e(TAG, "Cannot resolve project to import.", e)
        }
    }

    private fun onImportError() {
        setShowProgressBar(false)
        ToastUtil.showError(requireContext(), R.string.error_import_project)
    }

    private fun extractAllUris(data: Intent, uris: ArrayList<Uri>) {
        val singleUri = data.data
        if (singleUri != null) {
            uris.add(singleUri)
        } else {
            val clipData = data.clipData
            if (clipData != null) {
                val itemCount = clipData.itemCount
                for (idx in 0 until itemCount) {
                    uris.add(clipData.getItemAt(idx).uri)
                }
            }
        }
    }

    private fun importProjectUris(uris: ArrayList<Uri>) {
        prepareFilesForImport(uris)
        filesForUnzipAndImportTask?.apply {
            if (isNotEmpty()) {
                setShowProgressBar(true)
                val filesToUnzipAndImport = filesForUnzipAndImportTask?.toTypedArray() ?: arrayOf()
                ProjectUnZipperAndImporter({ success: Boolean -> onImportProjectFinished(success) })
                    .unZipAndImportAsync(filesToUnzipAndImport)
            }
        }
    }

    private fun prepareFilesForImport(urisToImport: ArrayList<Uri>) {
        for (uri in urisToImport) {
            val contentResolver = requireActivity().contentResolver
            var fileName = StorageOperations.resolveFileName(contentResolver, uri)
            if (!fileName.contains(Constants.CATROBAT_EXTENSION)) {
                ToastUtil.showError(requireContext(), R.string.only_select_catrobat_files)
                continue
            }
            fileName = fileName.replace(Constants.CATROBAT_EXTENSION, Constants.ZIP_EXTENSION)
            copyFileContentToCacheFile(uri, fileName)
        }
    }

    private fun copyFileContentToCacheFile(uri: Uri, fileName: String) {
        val projectFile = StorageOperations.copyUriToDir(
            requireActivity().contentResolver, uri,
            Constants.CACHE_DIRECTORY, fileName
        )
        filesForUnzipAndImportTask?.add(projectFile)
        hasUnzipAndImportTaskFinished = false
    }

    override fun prepareActionMode(@ActionModeType type: Int) {
        if (type == COPY) {
            adapter.selectionMode = RVAdapter.MULTIPLE
        } else if (type == MERGE) {
            adapter.selectionMode = RVAdapter.PAIRS
        }
        super.prepareActionMode(type)
    }

    override fun packItems(selectedItems: MutableList<ProjectData?>?) {
        throw IllegalStateException("$TAG: Projects cannot be backpacked")
    }

    override fun isBackpackEmpty(): Boolean = true

    override fun switchToBackpack() {
        throw IllegalStateException("$TAG: Projects cannot be backpacked")
    }

    override fun copyItems(selectedItems: MutableList<ProjectData?>?) {
        finishActionMode()
        setShowProgressBar(true)
        selectedItems ?: return
        val usedProjectNames = ArrayList(adapter.items)
        for (projectData in selectedItems) {
            projectData ?: continue
            val name =
                uniqueNameProvider.getUniqueNameInNameables(projectData.name, usedProjectNames)
            usedProjectNames.add(ProjectData(name, null, 0.0, false))
            val projectCopier = ProjectCopier(projectData.directory, name)
            projectCopier.copyProjectAsync({ success: Boolean -> onCopyProjectComplete(success) })
        }
    }

    @PluralsRes
    override fun getDeleteAlertTitleId(): Int = R.plurals.delete_projects

    override fun showDeleteAlert(selectedItems: MutableList<ProjectData?>?) {
        AlertDialog.Builder(requireContext())
            .setTitle(resources.getQuantityString(getDeleteAlertTitleId(), selectedItems?.size ?: 0))
            .setPositiveButton(R.string.delete) { _, _ -> deleteItems(selectedItems) }
            .setNegativeButton(R.string.cancel, null)
            .setCancelable(false)
            .show()
    }

    override fun deleteItems(selectedItems: MutableList<ProjectData?>?) {
        setShowProgressBar(true)
        val projectsToDelete = selectedItems.orEmpty().filterNotNull()
        if (projectsToDelete.isEmpty()) {
            setShowProgressBar(false)
            return
        }
        if (!undoOperationInProgress.compareAndSet(false, true)) {
            setShowProgressBar(false)
            ToastUtil.showError(requireContext(), R.string.please_wait)
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                var deletedItemCount = 0
                if (!clearDeletedProjectUndoStorage()) {
                    setShowProgressBar(false)
                    ToastUtil.showError(requireContext(), R.string.error_clear_deleted_project_undo)
                    return@launch
                }
                for (item in projectsToDelete) {
                    if (!moveProjectToUndoOption(item)) {
                        ToastUtil.showError(requireContext(), R.string.error_copy_project)
                        continue
                    }
                    projectManager.deleteDownloadedProjectInformation(item.name)
                    items.remove(item)
                    adapter.remove(item)
                    deletedItemCount++
                }
                if (deletedItemCount > 0) {
                    ToastUtil.showSuccess(
                        requireContext(), resources.getQuantityString(
                            R.plurals.deleted_projects,
                            deletedItemCount,
                            deletedItemCount
                        )
                    )
                }
                finishActionMode()
                showUndo(deletedItemCount > 0 && hasDeletedProjectUndo())
                setAdapterItems(adapter.projectsSorted)
                checkForEmptyList()
            } finally {
                undoOperationInProgress.set(false)
            }
        }
    }

    private fun restoreDeletedProject() {
        if (!undoOperationInProgress.compareAndSet(false, true)) return
        setShowProgressBar(true)
        showUndo(false)
        val usedProjects = items.toMutableList()
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val metadata = withContext(ioDispatcher) {
                    readDeletedProjectRestoreMetadata()
                }
                val restorePlans = createDeletedProjectRestorePlans(metadata, usedProjects)
                val restored = withContext(ioDispatcher) {
                    restoreDeletedProjectFromUndo(restorePlans)
                }
                updateListAfterDeletedProjectRestore(restored)
            } finally {
                undoOperationInProgress.set(false)
            }
        }
    }

    private fun readDeletedProjectRestoreMetadata(): List<DeletedProjectRestoreMetadata> =
        deletedProjectBackupDirectory.listFiles()
            ?.filter { File(it, Constants.CODE_XML_FILE_NAME).exists() }
            ?.mapNotNull { backupDirectory ->
                try {
                    val metadata = ProjectMetaDataParser(
                        File(backupDirectory, Constants.CODE_XML_FILE_NAME)
                    ).projectMetaData
                    val flagFile = downloadedProjectFlagFile(backupDirectory)
                    val originalChangedFlag = when (
                        flagFile.takeIf { it.exists() }?.readText()
                    ) {
                        "true" -> true
                        "false" -> false
                        else -> null
                    }
                    val shortcutIds = shortcutIdsFile(backupDirectory)
                        .takeIf { it.exists() }
                        ?.readLines()
                        .orEmpty()
                    DeletedProjectRestoreMetadata(
                        backupDirectory,
                        metadata.name,
                        metadata.languageVersion,
                        metadata.hasScenes(),
                        originalChangedFlag,
                        shortcutIds
                    )
                } catch (e: IOException) {
                    Log.e(TAG, "Cannot prepare deleted project ${backupDirectory.name} for restore.", e)
                    null
                }
            }.orEmpty()

    private fun createDeletedProjectRestorePlans(
        metadata: List<DeletedProjectRestoreMetadata>,
        usedProjects: MutableList<ProjectData>
    ): List<DeletedProjectRestorePlan> = metadata.map { project ->
        val destinationName = uniqueNameProvider.getUniqueNameInNameables(project.name, usedProjects)
        usedProjects.add(
            ProjectData(destinationName, project.backupDirectory, project.languageVersion, project.hasScenes)
        )
        DeletedProjectRestorePlan(
            project.backupDirectory,
            destinationName,
            project.originalChangedFlag,
            project.shortcutIds
        )
    }

    private suspend fun updateListAfterDeletedProjectRestore(restored: Boolean) {
        if (restored) {
            ToastUtil.showSuccess(requireContext(), R.string.restored_project)
            items = withContext(ioDispatcher) {
                val localProjects = mutableListOf<ProjectData>()
                lock.lock()
                try {
                    getLocalProjectList(localProjects)
                    localProjects.sortWith(Comparator { first, second -> second.lastUsed.compareTo(first.lastUsed) })
                } finally {
                    lock.unlock()
                }
                localProjects
            }
            setAdapterItems(adapter.projectsSorted)
            checkForEmptyList()
        } else {
            ToastUtil.showError(requireContext(), R.string.error_load_project)
        }
        setShowProgressBar(false)
        showUndo(hasDeletedProjectUndo())
    }

    private fun restoreDeletedProjectFromUndo(restorePlans: List<DeletedProjectRestorePlan>): Boolean {
        var restoredAnyProject = false
        restorePlans.forEach { plan ->
            if (restoreDeletedProject(plan)) restoredAnyProject = true
        }
        return restoredAnyProject
    }

    private fun restoreDeletedProject(plan: DeletedProjectRestorePlan): Boolean {
        val backupProjectDir = plan.backupDirectory
        var stagingDirectory: File? = null
        var publishedDirectory: File? = null
        return try {
            val metadata = ProjectMetaDataParser(
                File(backupProjectDir, Constants.CODE_XML_FILE_NAME)
            ).projectMetaData
            val destinationDir = File(
                FlavoredConstants.DEFAULT_ROOT_DIRECTORY,
                FileMetaDataExtractor.encodeSpecialCharsForFileSystem(plan.destinationName)
            )
            ensureRestoreDestinationAvailable(destinationDir)
            ensureRestoreStagingDirectoryExists()
            val staging = File(restoreStagingDirectory, UUID.randomUUID().toString())
            stagingDirectory = staging
            StorageOperations.copyDir(backupProjectDir, staging)
            if (plan.destinationName != metadata.name) {
                renameRestoredProjectMetadata(
                    File(staging, Constants.CODE_XML_FILE_NAME),
                    plan.destinationName
                )
            }
            publishRestoredProject(staging, destinationDir)
            publishedDirectory = destinationDir
            restoreDownloadedProjectInformation(plan)
            ShortcutHelper.updateShortcutsForRestoredProject(
                CatroidApplication.getAppContext(),
                plan.shortcutIds,
                metadata.name,
                plan.destinationName
            )
            removeRestoredProjectBackup(backupProjectDir)
            true
        } catch (e: IOException) {
            cleanupRestoreDirectory(stagingDirectory)
            cleanupRestoreDirectory(publishedDirectory)
            Log.e(TAG, "Cannot restore deleted project from ${backupProjectDir.name}.", e)
            false
        }
    }

    private fun ensureRestoreDestinationAvailable(destinationDir: File) {
        if (destinationDir.exists()) {
            throw IOException("Restore destination already exists: ${destinationDir.name}")
        }
    }

    private fun ensureRestoreStagingDirectoryExists() {
        if (!restoreStagingDirectory.mkdirs() && !restoreStagingDirectory.isDirectory) {
            throw IOException("Cannot create restore staging directory.")
        }
    }

    private fun renameRestoredProjectMetadata(metadataFile: File, destinationName: String) {
        if (!XstreamSerializer.renameProject(metadataFile, destinationName)) {
            throw IOException("Cannot rename restored project metadata: $destinationName")
        }
    }

    private fun publishRestoredProject(stagingDirectory: File, destinationDirectory: File) {
        if (!stagingDirectory.renameTo(destinationDirectory)) {
            throw IOException("Cannot publish restored project: ${destinationDirectory.name}")
        }
    }

    private fun restoreDownloadedProjectInformation(plan: DeletedProjectRestorePlan) {
        if (!projectManager.restoreDownloadedProjectInformation(plan.destinationName, plan.originalChangedFlag)) {
            throw IOException("Cannot save restored project information: ${plan.destinationName}")
        }
    }

    private fun removeRestoredProjectBackup(backupProjectDir: File) {
        try {
            StorageOperations.deleteDir(backupProjectDir)
            val flagFile = downloadedProjectFlagFile(backupProjectDir)
            deleteUndoMetadataFile(flagFile)
            deleteUndoMetadataFile(shortcutIdsFile(backupProjectDir))
        } catch (e: IOException) {
            Log.e(TAG, "Cannot remove restored project backup ${backupProjectDir.name}.", e)
        }
    }

    private fun cleanupRestoreDirectory(directory: File?) {
        if (directory == null || !directory.exists()) return
        try {
            StorageOperations.deleteDir(directory)
        } catch (cleanupException: IOException) {
            Log.e(TAG, "Cannot clear restore directory ${directory.name}.", cleanupException)
        }
    }

    private fun moveProjectToUndoOption(projectData: ProjectData): Boolean {
        if (!deletedProjectBackupDirectory.mkdirs() && !deletedProjectBackupDirectory.isDirectory) {
            return false
        }
        val backupProjectDir = File(
            deletedProjectBackupDirectory,
            FileMetaDataExtractor.encodeSpecialCharsForFileSystem(projectData.name)
        )
        val downloadedFlagFile = downloadedProjectFlagFile(backupProjectDir)
        val shortcutIdFile = shortcutIdsFile(backupProjectDir)
        return try {
            val originalChangedFlag = projectManager.getDownloadedProjectInformation(projectData.name)
            val shortcutIds = ShortcutHelper.findShortcutIdsForProject(requireContext(), projectData.name)
            if ((originalChangedFlag != null || shortcutIds.isNotEmpty()) &&
                !downloadedProjectFlagsDirectory.mkdirs() && !downloadedProjectFlagsDirectory.isDirectory
            ) {
                return false
            }
            if (originalChangedFlag != null) {
                downloadedFlagFile.writeText(originalChangedFlag.toString())
            } else {
                deleteUndoMetadataFile(downloadedFlagFile)
            }
            if (shortcutIds.isNotEmpty()) {
                shortcutIdFile.writeText(shortcutIds.joinToString("\n"))
            } else {
                deleteUndoMetadataFile(shortcutIdFile)
            }
            if (!projectData.directory.renameTo(backupProjectDir)) {
                deleteUndoMetadataFile(downloadedFlagFile)
                deleteUndoMetadataFile(shortcutIdFile)
                Log.e(TAG, "Cannot move project ${projectData.name} to the undo directory.")
                return false
            }
            true
        } catch (e: IOException) {
            deleteUndoMetadataFile(downloadedFlagFile)
            deleteUndoMetadataFile(shortcutIdFile)
            Log.e(TAG, "Cannot move project ${projectData.name} to the undo directory.", e)
            false
        }
    }

    private fun downloadedProjectFlagFile(backupProjectDir: File): File =
        File(downloadedProjectFlagsDirectory, "${backupProjectDir.name}.flag")

    private fun shortcutIdsFile(backupProjectDir: File): File =
        File(downloadedProjectFlagsDirectory, "${backupProjectDir.name}.shortcuts")

    private fun deleteUndoMetadataFile(file: File) {
        if (file.exists() && !file.delete()) {
            Log.e(TAG, "Cannot remove project undo metadata ${file.name}.")
        }
    }

    fun clearDeletedProjectUndo() {
        if (!undoOperationInProgress.compareAndSet(false, true)) return
        coroutineScope.launch {
            try {
                val cleared = clearDeletedProjectUndoStorage()
                withContext(mainDispatcher) {
                    if (isAdded && view != null) {
                        showUndo(!cleared && hasDeletedProjectUndo())
                    }
                }
            } finally {
                undoOperationInProgress.set(false)
            }
        }
    }

    private suspend fun clearDeletedProjectUndoStorage(): Boolean {
        val (cleared, permanentlyDeletedNames) = withContext(ioDispatcher) {
            val backupDirectories = deletedProjectBackupDirectory.listFiles()
                ?.filter { it.isDirectory && File(it, Constants.CODE_XML_FILE_NAME).exists() }
                .orEmpty()
            val projectNamesByBackup = backupDirectories.mapNotNull { backupDirectory ->
                try {
                    backupDirectory to ProjectMetaDataParser(
                        File(backupDirectory, Constants.CODE_XML_FILE_NAME)
                    ).projectMetaData.name
                } catch (e: IOException) {
                    Log.e(TAG, "Cannot read project name from undo backup ${backupDirectory.name}.", e)
                    null
                }
            }.toMap()

            try {
                if (deletedProjectUndoDirectory.exists()) {
                    StorageOperations.deleteDir(deletedProjectUndoDirectory)
                }
            } catch (e: IOException) {
                Log.e(TAG, "Cannot clear deleted project undo.", e)
            }

            val permanentlyDeletedNames = projectNamesByBackup
                .filterKeys { !it.exists() }
                .values
                .filterNot { projectName ->
                    File(
                        FlavoredConstants.DEFAULT_ROOT_DIRECTORY,
                        FileMetaDataExtractor.encodeSpecialCharsForFileSystem(projectName)
                    ).isDirectory
                }
                .toList()
            val cleared = !deletedProjectBackupDirectory.exists() ||
                deletedProjectBackupDirectory.listFiles()?.none { it.isDirectory } == true
            cleared to permanentlyDeletedNames
        }

        withContext(mainDispatcher) {
            ShortcutHelper.removeShortcutsForProjects(
                CatroidApplication.getAppContext(), permanentlyDeletedNames
            )
        }
        return cleared
    }

    private fun hasDeletedProjectUndo(): Boolean =
        deletedProjectBackupDirectory.listFiles()
            ?.any { File(it, Constants.CODE_XML_FILE_NAME).exists() } == true

    private val deletedProjectUndoDirectory: File
        get() = File(CatroidApplication.getAppContext().noBackupFilesDir, PROJECT_DELETION_UNDO_DIRECTORY)

    private val deletedProjectBackupDirectory: File
        get() = File(deletedProjectUndoDirectory, PROJECT_BACKUPS_DIRECTORY)

    private val downloadedProjectFlagsDirectory: File
        get() = File(deletedProjectUndoDirectory, PROJECT_FLAGS_DIRECTORY)

    private val restoreStagingDirectory: File
        get() = File(deletedProjectUndoDirectory, RESTORE_STAGING_DIRECTORY)

    fun checkForEmptyList() {
        if (adapter.items.isEmpty()) {
            if (hasDeletedProjectUndo()) {
                return
            }
            setShowProgressBar(true)
            if (projectManager.initializeDefaultProject()) {
                setAdapterItems(adapter.projectsSorted)
                setShowProgressBar(false)
            } else {
                ToastUtil.showError(requireContext(), R.string.wtf_error)
                requireActivity().finish()
            }
        }
    }

    override fun getRenameDialogTitle(): Int = R.string.rename_project

    override fun getRenameDialogHint(): Int = R.string.project_name_label

    override fun renameItem(item: ProjectData?, name: String?) {
        finishActionMode()
        item ?: return
        name ?: return
        if (name != item.name) {
            val context = requireContext()
            setShowProgressBar(true)
            viewLifecycleOwner.lifecycleScope.launch {
                val renamedDirectory = ProjectRenameHelper.renameProjectAsync(
                    context, item.directory, item.name, name
                )
                onRenameFinished(renamedDirectory != null)
            }
        }
    }

    override fun onLoadFinished(success: Boolean) {
        if (success) {
            clearDeletedProjectUndo()
            val intent = Intent(requireContext(), ProjectActivity::class.java)
            intent.putExtra(
                ProjectActivity.EXTRA_FRAGMENT_POSITION,
                ProjectActivity.FRAGMENT_SCENES
            )
            startActivity(intent)
        } else {
            setShowProgressBar(false)
            ToastUtil.showError(requireContext(), R.string.error_load_project)
        }
    }

    private fun onCopyProjectComplete(success: Boolean) {
        if (success) {
            getLocalProjectListAsync(object : LoadProjectsListener {
                override fun onProjectsLoaded() {
                    setAdapterItems(adapter.projectsSorted)
                    setShowProgressBar(false)
                }
            })
        } else {
            ToastUtil.showError(requireContext(), R.string.error_copy_project)
        }
    }

    override fun onItemClick(item: ProjectData?, selectionManager: MultiSelectionManager?) {
        when (actionModeType) {
            RENAME -> {
                super.onItemClick(item, null)
                return
            }

            NONE -> {
                setShowProgressBar(true)
                val directoryFile = item?.directory ?: return
                ProjectLoader(directoryFile, requireContext()).setListener(this).loadProjectAsync()
            }

            IMPORT_LOCAL -> {
                val intent = Intent()
                intent.putExtra(
                    ProjectListActivity.IMPORT_LOCAL_INTENT,
                    item?.directory?.absoluteFile?.absolutePath
                )
                requireActivity().setResult(RESULT_OK, intent)
                requireActivity().finish()
            }

            else -> super.onItemClick(item, selectionManager)
        }
    }

    override fun onItemLongClick(item: ProjectData?, holder: CheckableViewHolder?) {
        onItemClick(item, null)
    }

    override fun onSettingsClick(item: ProjectData?, view: View?) {
        val itemList: MutableList<ProjectData?> = ArrayList()
        itemList.add(item)

        val hiddenMenuOptionIds = mutableListOf(
            R.id.new_group, R.id.new_scene, R.id.show_details,
            R.id.from_local, R.id.edit
        )
        if (!ShortcutHelper.isShortcutSupported(requireContext())) {
            hiddenMenuOptionIds.add(R.id.pin_to_home_screen)
        }

        val popupMenu = UiUtils.createSettingsPopUpMenu(
            view, requireContext(),
            R.menu.menu_project_activity, hiddenMenuOptionIds.toIntArray()
        )
        popupMenu.setOnMenuItemClickListener { menuItem: MenuItem ->
            when (menuItem.itemId) {
                R.id.copy -> copyItems(itemList)
                R.id.rename -> showRenameDialog(item)
                R.id.delete -> deleteItems(itemList)
                R.id.project_options -> showProjectOptionsFragment(item)
                R.id.pin_to_home_screen -> pinProjectToHomeScreen(item)
            }
            true
        }
        popupMenu.show()
    }

    private fun showProjectOptionsFragment(item: ProjectData?) {
        item ?: return
        try {
            val project = XstreamSerializer.getInstance().loadProject(
                item.directory,
                requireContext()
            )
            projectManager.currentProject = project
            requireActivity().supportFragmentManager.beginTransaction()
                .replace(
                    R.id.fragment_container, ProjectOptionsFragment(), ProjectOptionsFragment.TAG
                )
                .addToBackStack(ProjectOptionsFragment.TAG)
                .commit()
        } catch (exception: IOException) {
            ToastUtil.showError(requireContext(), R.string.error_load_project)
            Log.e(TAG, Log.getStackTraceString(exception))
        } catch (exception: LoadingProjectException) {
            ToastUtil.showError(requireContext(), R.string.error_load_project)
            Log.e(TAG, Log.getStackTraceString(exception))
        }
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)
        if (adapter != null) {
            adapter.projectsSorted = PreferenceManager.getDefaultSharedPreferences(requireContext())
                .getBoolean(SharedPreferenceKeys.SORT_PROJECTS_PREFERENCE_KEY, false)
            menu.findItem(R.id.sort_projects)
                .setTitle(
                    if (adapter.projectsSorted) {
                        R.string.unsort_projects
                    } else {
                        R.string.sort_projects
                    }
                )
        }
    }

    private fun setAdapterItems(sortProjects: Boolean) {
        if (sortProjects) {
            adapter.setItems(getSortedItemList().toList())
        } else {
            adapter.setItems(items.toList())
        }
        adapter.notifyDataSetChanged()
    }

    private fun getLocalProjectListAsync(callback: LoadProjectsListener) {
        coroutineScope.launch {
            val newItems: MutableList<ProjectData> = ArrayList()

            lock.lock()
            getLocalProjectList(newItems)
            newItems.sortWith(Comparator { project1: ProjectData, project2: ProjectData ->
                project2.lastUsed.compareTo(
                    project1.lastUsed
                )
            })
            items = newItems
            lock.unlock()

            withContext(mainDispatcher) {
                callback.onProjectsLoaded()
            }
        }
    }

    interface ProjectImportFinishedListener {
        fun notifyActivityFinished(success: Boolean)
    }

    interface LoadProjectsListener {
        fun onProjectsLoaded()
    }

    companion object {
        private val undoOperationInProgress = AtomicBoolean(false)

        @JvmStatic
        val TAG: String = ProjectListFragment::class.java.simpleName
        private const val PERMISSIONS_REQUEST_IMPORT_FROM_EXTERNAL_STORAGE = 801
        private const val REQUEST_IMPORT_PROJECT = 7
        private const val PROJECT_DELETION_UNDO_DIRECTORY = "projectDeletionUndo"
        private const val PROJECT_BACKUPS_DIRECTORY = "projects"
        private const val PROJECT_FLAGS_DIRECTORY = "flags"
        private const val RESTORE_STAGING_DIRECTORY = "restore-staging"

        @JvmStatic
        fun hasDeletedProjectBackup(projectName: String): Boolean {
            val backupDirectory = File(
                File(
                    CatroidApplication.getAppContext().noBackupFilesDir,
                    "$PROJECT_DELETION_UNDO_DIRECTORY/$PROJECT_BACKUPS_DIRECTORY"
                ),
                FileMetaDataExtractor.encodeSpecialCharsForFileSystem(projectName)
            )
            return File(backupDirectory, Constants.CODE_XML_FILE_NAME).exists()
        }

        @JvmStatic
        fun getLocalProjectList(items: MutableList<ProjectData>) {
            FlavoredConstants.DEFAULT_ROOT_DIRECTORY.listFiles()?.forEach { projectDir ->
                val xmlFile = File(projectDir, Constants.CODE_XML_FILE_NAME)
                if (!xmlFile.exists()) {
                    return@forEach
                }
                val metaDataParser = ProjectMetaDataParser(xmlFile)
                try {
                    items.add(metaDataParser.projectMetaData)
                } catch (exception: IOException) {
                    Log.e(TAG, "Could no parse local project.", exception)
                }
            }
        }
    }

    private fun pinProjectToHomeScreen(item: ProjectData?) {
        val context = context ?: return
        item ?: return

        if (!ShortcutHelper.isShortcutSupported(context)) {
            val view = view ?: return
            com.google.android.material.snackbar.Snackbar.make(
                view,
                R.string.shortcut_not_supported,
                com.google.android.material.snackbar.Snackbar.LENGTH_LONG
            ).show()
            return
        }

        val projectName = item.name
        coroutineScope.launch {
            val icon = ShortcutHelper.loadProjectIcon(projectName)
            val isGranted = ShortcutHelper.verifyShortcutPermission(context)
            withContext(mainDispatcher) {
                showPinShortcutDialog(projectName, icon, isGranted)
            }
        }
    }

    private fun showPinShortcutDialog(
        projectName: String,
        icon: android.graphics.Bitmap?,
        isPermissionGranted: Boolean
    ) {
        val context = context ?: return
        if (view == null) return
        ShortcutDialogHelper.showPinShortcutDialog(
            context,
            projectName,
            icon,
            viewLifecycleOwner.lifecycleScope,
            isPermissionGranted,
            onSettingsClicked = {
                pendingShortcutProjectName = projectName
                pendingShortcutIcon = icon
            },
            onProjectRenamed = { _, _ ->
                getLocalProjectListAsync(object : LoadProjectsListener {
                    override fun onProjectsLoaded() {
                        if (isAdded && adapter != null) {
                            setAdapterItems(adapter.projectsSorted)
                        }
                    }
                })
            }
        )
    }
}
