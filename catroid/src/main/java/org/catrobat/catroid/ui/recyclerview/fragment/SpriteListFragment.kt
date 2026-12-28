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

import android.annotation.SuppressLint
import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.preference.PreferenceManager
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.annotation.PluralsRes
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.Constants.CODE_XML_FILE_NAME
import org.catrobat.catroid.common.Constants.IMAGE_DIRECTORY_NAME
import org.catrobat.catroid.common.Constants.SOUND_DIRECTORY_NAME
import org.catrobat.catroid.common.Constants.TMP_IMAGE_FILE_NAME
import org.catrobat.catroid.common.Constants.UNDO_CODE_XML_FILE_NAME
import org.catrobat.catroid.common.SharedPreferenceKeys
import org.catrobat.catroid.content.GroupSprite
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.io.StorageOperations
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.io.asynctask.ProjectLoader
import org.catrobat.catroid.merge.ImportProjectHelper
import org.catrobat.catroid.ui.ProjectActivity
import org.catrobat.catroid.ui.ProjectListActivity
import org.catrobat.catroid.ui.ProjectListActivity.Companion.IMPORT_LOCAL_INTENT
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.UiUtils
import org.catrobat.catroid.ui.WebViewActivity
import org.catrobat.catroid.ui.controller.BackpackListManager
import org.catrobat.catroid.ui.recyclerview.adapter.MultiViewSpriteAdapter
import org.catrobat.catroid.ui.recyclerview.adapter.draganddrop.TouchHelperAdapterInterface
import org.catrobat.catroid.ui.recyclerview.adapter.draganddrop.TouchHelperCallback
import org.catrobat.catroid.ui.recyclerview.adapter.multiselection.MultiSelectionManager
import org.catrobat.catroid.ui.recyclerview.backpack.BackpackActivity
import org.catrobat.catroid.ui.recyclerview.controller.SpriteController
import org.catrobat.catroid.ui.recyclerview.dialog.TextInputDialog
import org.catrobat.catroid.ui.recyclerview.dialog.textwatcher.DuplicateInputTextWatcher
import org.catrobat.catroid.ui.recyclerview.util.UniqueNameProvider
import org.catrobat.catroid.ui.recyclerview.viewholder.CheckableViewHolder
import org.catrobat.catroid.utils.SnackbarUtil
import org.catrobat.catroid.utils.ToastUtil
import org.koin.android.ext.android.inject
import java.io.File
import java.io.IOException

@SuppressLint("NotifyDataSetChanged")
class SpriteListFragment : RecyclerViewFragment<Sprite?>(), ProjectLoader.ProjectLoadListener {
    private val spriteController = SpriteController()
    private val projectManager: ProjectManager by inject()

    private var currentSprite: Sprite? = null

    private var currentSceneName: String? = null
    private var currentSpriteName: String? = null

    internal inner class MultiViewTouchHelperCallback(adapterInterface: TouchHelperAdapterInterface?) :
        TouchHelperCallback(adapterInterface) {

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(viewHolder, actionState)
            when (actionState) {
                ItemTouchHelper.ACTION_STATE_IDLE -> {
                    val items = adapter.items
                    for (sprite in items) {
                        if (sprite is GroupSprite) {
                            continue
                        }
                        if (sprite?.toBeConverted() == true) {
                            val convertedSprite = spriteController.convert(sprite)
                            items[items.indexOf(sprite)] = convertedSprite
                        }
                    }
                    for (item in items) {
                        if (item is GroupSprite) {
                            item.isCollapsed = item.isCollapsed
                        }
                    }
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    public override fun shouldShowEmptyView() = adapter.itemCount == 1

    override fun onResume() {
        initializeAdapter()
        super.onResume()
        SnackbarUtil.showHintSnackbar(requireActivity(), R.string.hint_objects)
        val currentProject = projectManager.currentProject
        val title: String = if (currentProject.sceneList.size < 2) {
            currentProject.name
        } else {
            val currentScene = projectManager.currentlyEditedScene
            currentProject.name + ": " + currentScene.name
        }
        PreferenceManager.getDefaultSharedPreferences(requireContext()).edit()
            .putBoolean(SharedPreferenceKeys.INDEXING_VARIABLE_PREFERENCE_KEY, false).apply()
        (requireActivity() as AppCompatActivity).supportActionBar?.title = title
    }

    override fun onAdapterReady() {
        super.onAdapterReady()
        val callback: ItemTouchHelper.Callback = MultiViewTouchHelperCallback(adapter)
        touchHelper = ItemTouchHelper(callback)
        touchHelper.attachToRecyclerView(recyclerView)
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)
        menu.findItem(R.id.new_group).isVisible = true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        this.itemCountThreshold = 2
        when (item.itemId) {
            R.id.new_group -> showNewGroupDialog()
            else -> handleSelectedOptionItem(item)
        }
        return true
    }

    private fun handleSelectedOptionItem(item: MenuItem) {
        if (adapter.items.size == 1) {
            ToastUtil.showError(activity, R.string.am_empty_list)
            resetActionModeParameters()
        } else {
            super.onOptionsItemSelected(item)
        }
    }

    private fun showNewGroupDialog() {
        val builder = TextInputDialog.Builder(requireContext())
        val uniqueNameProvider = UniqueNameProvider()
        builder.setHint(getString(R.string.sprite_group_name_label))
            .setTextWatcher(DuplicateInputTextWatcher<Sprite>(adapter.items)).setText(
                uniqueNameProvider.getUniqueNameInNameables(
                    getString(R.string.default_group_name), adapter.items
                )
            ).setPositiveButton(getString(R.string.ok)) { _: DialogInterface?, textInput: String? ->
                adapter.add(GroupSprite(textInput))
            }
        builder.setTitle(R.string.new_group).setNegativeButton(R.string.cancel, null).show()
    }

    override fun initializeAdapter() {
        sharedPreferenceDetailsKey = SharedPreferenceKeys.SHOW_DETAILS_SPRITES_PREFERENCE_KEY
        val items = projectManager.currentlyEditedScene.spriteList
        adapter = MultiViewSpriteAdapter(items)
        emptyView.setText(R.string.fragment_sprite_text_description)
        onAdapterReady()
    }

    override fun packItems(selectedItems: List<Sprite?>) {
        setShowProgressBar(true)
        var packedItemCnt = 0
        for (item in selectedItems) {
            try {
                BackpackListManager.getInstance().sprites.add(spriteController.pack(item))
                BackpackListManager.getInstance().saveBackpack()
                packedItemCnt++
            } catch (e: IOException) {
                Log.e(TAG, Log.getStackTraceString(e))
            }
        }
        if (packedItemCnt > 0) {
            ToastUtil.showSuccess(
                requireContext(), resources.getQuantityString(
                    R.plurals.packed_sprites, packedItemCnt, packedItemCnt
                )
            )
            switchToBackpack()
        }
        finishActionMode()
    }

    override fun isBackpackEmpty() = BackpackListManager.getInstance().sprites.isEmpty()

    override fun switchToBackpack() {
        val intent = Intent(requireContext(), BackpackActivity::class.java)
        intent.putExtra(BackpackActivity.EXTRA_FRAGMENT_POSITION, BackpackActivity.FRAGMENT_SPRITES)
        startActivity(intent)
    }

    override fun copyItems(selectedItems: List<Sprite?>) {
        prepareUndo(selectedItems.isNotEmpty())
        setShowProgressBar(true)
        val currentProject = projectManager.currentProject
        val currentScene = projectManager.currentlyEditedScene
        var copiedItemCnt = 0
        for (item in selectedItems) {
            try {
                adapter.add(spriteController.copy(item, currentProject, currentScene))
                copiedItemCnt++
            } catch (e: IOException) {
                Log.e(TAG, Log.getStackTraceString(e))
            }
        }
        if (copiedItemCnt > 0) {
            ToastUtil.showSuccess(
                requireContext(), resources.getQuantityString(
                    R.plurals.copied_sprites, copiedItemCnt, copiedItemCnt
                )
            )
        }
        finishActionMode()
    }

    @PluralsRes
    override fun getDeleteAlertTitleId() = R.plurals.delete_sprites

    override fun deleteItems(selectedItems: List<Sprite?>) {
        prepareUndo(selectedItems.isNotEmpty())
        setShowProgressBar(true)
        var deletedItemsCount = 0
        for (item in selectedItems) {
            if (item is GroupSprite) {
                for (sprite in item.groupItems) {
                    sprite.setConvertToSprite(true)
                    val convertedSprite = spriteController.convert(sprite)
                    adapter.items[adapter.items.indexOf(sprite)] = convertedSprite
                }
                adapter.notifyDataSetChanged()
            }
            spriteController.delete(item)
            adapter.remove(item)
            deletedItemsCount++
        }
        ToastUtil.showSuccess(
            requireContext(), resources.getQuantityString(
                R.plurals.deleted_sprites, deletedItemsCount, deletedItemsCount
            )
        )
        finishActionMode()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != IMPORT_OBJECT_REQUEST_CODE || resultCode != Activity.RESULT_OK) {
            return
        }
        importSpritesFromIntent(data)
    }

    private fun importSpritesFromIntent(data: Intent?) {
        if (data?.hasExtra(IMPORT_LOCAL_INTENT) == true) {
            importSpriteFromUri(Uri.fromFile(File(data.getStringExtra(IMPORT_LOCAL_INTENT))))
            return
        }
        val paths = data?.getStringArrayListExtra(WebViewActivity.MEDIA_FILE_PATHS)
        if (!paths.isNullOrEmpty()) {
            paths.forEach { importSpriteFromUri(Uri.fromFile(File(it))) }
            return
        }
        val single = data?.getStringExtra(WebViewActivity.MEDIA_FILE_PATH)
        if (single != null) {
            importSpriteFromUri(Uri.fromFile(File(single)))
        }
    }

    private fun importSpriteFromUri(uri: Uri) {
        val currentScene = projectManager.currentlyEditedScene
        val resolvedFileName =
            StorageOperations.resolveFileName(requireActivity().contentResolver, uri)
        val lookFileName: String
        val useDefaultSpriteName =
            resolvedFileName == null || StorageOperations.getSanitizedFileName(resolvedFileName) == TMP_IMAGE_FILE_NAME
        if (useDefaultSpriteName) {
            lookFileName = getString(R.string.default_sprite_name) + Constants.CATROBAT_EXTENSION
        } else {
            lookFileName = resolvedFileName
        }
        val importProjectHelper = ImportProjectHelper(
            lookFileName, currentScene, requireActivity()
        )
        if (!importProjectHelper.checkForConflicts()) {
            return
        }
        if (currentSprite != null) {
            importProjectHelper.addObjectDataToNewSprite(currentSprite)
        } else {
            importProjectHelper.rejectImportDialog(null)
        }
    }

    private fun addFromLocalProject(item: Sprite?) {
        currentSprite = item
        val intent = Intent(requireContext(), ProjectListActivity::class.java)
        intent.putExtra(
            IMPORT_LOCAL_INTENT, getString(R.string.import_sprite_from_project_launcher)
        )
        startActivityForResult(intent, IMPORT_OBJECT_REQUEST_CODE)
    }

    override fun getRenameDialogTitle() = R.string.rename_sprite_dialog

    override fun getRenameDialogHint() = R.string.sprite_name_label

    override fun renameItem(item: Sprite?, name: String) {
        prepareUndo(item != null)
        item?.rename(name)
        finishActionMode()
    }

    override fun onItemClick(item: Sprite?, selectionManager: MultiSelectionManager?) {
        if (item is GroupSprite) {
            item.isCollapsed = !item.isCollapsed
            adapter.notifyDataSetChanged()
        } else {
            when (actionModeType) {
                RENAME -> {
                    super.onItemClick(item, null)
                    return
                }

                NONE -> {
                    projectManager.currentSprite = item
                    val intent = Intent(requireContext(), SpriteActivity::class.java)
                    intent.putExtra(
                        SpriteActivity.EXTRA_FRAGMENT_POSITION, SpriteActivity.FRAGMENT_SCRIPTS
                    )
                    startActivity(intent)
                }

                else -> super.onItemClick(item, selectionManager)
            }
        }
    }

    override fun onItemLongClick(item: Sprite?, holder: CheckableViewHolder) {
        super.onItemLongClick(item, holder)
    }

    override fun onSettingsClick(item: Sprite?, view: View) {
        val itemList = mutableListOf<Sprite?>()
        itemList.add(item)
        val hiddenMenuOptionIds = mutableListOf(
            R.id.new_group, R.id.project_options, R.id.new_scene, R.id.show_details, R.id.edit,
            R.id.pin_to_home_screen
        )
        if (item is GroupSprite) {
            hiddenMenuOptionIds.add(R.id.backpack)
            hiddenMenuOptionIds.add(R.id.copy)
            hiddenMenuOptionIds.add(R.id.from_local)
        }
        val popupMenu = UiUtils.createSettingsPopUpMenu(
            view, requireContext(), R.menu.menu_project_activity, hiddenMenuOptionIds.toIntArray()
        )
        popupMenu.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.backpack -> packItems(itemList)
                R.id.copy -> copyItems(itemList)
                R.id.delete -> deleteItems(itemList)
                R.id.rename -> showRenameDialog(item)
                R.id.from_local -> addFromLocalProject(item)
            }
            true
        }
        if (item !is GroupSprite) {
            popupMenu.menu.findItem(R.id.backpack).setTitle(R.string.pack)
            popupMenu.menu.removeItem(R.id.from_local)
        }
        popupMenu.show()
    }

    fun undo() {
        val project = projectManager.currentProject
        val currentCodeFile = File(project.directory, CODE_XML_FILE_NAME)
        val undoCodeFile = File(project.directory, UNDO_CODE_XML_FILE_NAME)

        if (!isAdded) {
            Log.w(TAG, "Cannot undo because fragment is not attached.")
            return
        }

        if (!undoCodeFile.exists() || !currentCodeFile.exists()) {
            Log.e(TAG, "Undo file does not exist.")
            ToastUtil.showError(requireContext(), R.string.error_load_project)
            return
        }

        try {
            StorageOperations.transferData(undoCodeFile, currentCodeFile)
            restoreUndoAssets(project)

            (activity as? ProjectActivity)?.showUndo(false)

            ProjectLoader(project.directory, requireContext())
                .setListener(this)
                .loadProjectAsync()
        } catch (exception: IOException) {
            Log.e(TAG, "Restoring project ${project.name} failed.", exception)
            ToastUtil.showError(requireContext(), R.string.error_load_project)
        }
    }

    private fun copyProjectForUndo(): Boolean {
        val project = projectManager.currentProject
        val currentScene = projectManager.currentlyEditedScene
        val currentSprite = projectManager.currentSprite

        currentSceneName = currentScene.name
        currentSpriteName = currentSprite?.name

        XstreamSerializer.getInstance().saveProject(project)

        val currentCodeFile = File(project.directory, CODE_XML_FILE_NAME)
        val undoCodeFile = File(project.directory, UNDO_CODE_XML_FILE_NAME)

        return currentCodeFile.exists() && try {
            StorageOperations.transferData(currentCodeFile, undoCodeFile)
            backupUndoAssets(project)
            true
        } catch (exception: IOException) {
            Log.e(TAG, "Copying project ${project.name} for undo failed.", exception)
            false
        }
    }

    override fun onLoadFinished(success: Boolean) {
        if (!isAdded) {
            return
        }

        if (!success) {
            Log.e(TAG, "Loading project after undo failed.")
            ToastUtil.showError(requireContext(), R.string.error_load_project)
            (activity as? ProjectActivity)?.showUndo(true)
            return
        }

        val sceneName = currentSceneName
        val spriteName = currentSpriteName

        if (sceneName != null) {
            val restored = if (spriteName != null) {
                projectManager.setCurrentSceneAndSprite(sceneName, spriteName)
            } else {
                projectManager.currentProject.sceneList
                    .firstOrNull { it.name == sceneName }
                    ?.let {
                        projectManager.currentlyEditedScene = it
                        true
                    } ?: false
            }
            if (!restored) {
                Log.e(TAG, "Could not restore scene/sprite: $sceneName/$spriteName")
            }
        }

        (activity as? ProjectActivity)?.showUndo(false)

        val undoCodeFile = File(
            projectManager.currentProject.directory,
            UNDO_CODE_XML_FILE_NAME
        )

        if (undoCodeFile.exists() && !undoCodeFile.delete()) {
            Log.w(TAG, "Could not delete undo file: ${undoCodeFile.absolutePath}")
        }
        getUndoAssetsDirectory(projectManager.currentProject.directory).deleteRecursively()

        if (view != null) {
            initializeAdapter()
        }
    }

    private fun prepareUndo(hasChanges: Boolean) {
        if (hasChanges && copyProjectForUndo()) {
            (activity as? ProjectActivity)?.showUndo(true)
        }
    }

    @Throws(IOException::class)
    private fun backupUndoAssets(project: org.catrobat.catroid.content.Project) {
        val undoAssetsDirectory = getUndoAssetsDirectory(project.directory)
        undoAssetsDirectory.deleteRecursively()
        for (scene in project.sceneList) {
            val sceneAssets = listOf(IMAGE_DIRECTORY_NAME, SOUND_DIRECTORY_NAME)
            for (assetDirectoryName in sceneAssets) {
                val source = File(scene.directory, assetDirectoryName)
                if (source.isDirectory) {
                    val destination = File(
                        File(undoAssetsDirectory, scene.directory.name), assetDirectoryName
                    )
                    destination.parentFile?.mkdirs()
                    StorageOperations.copyDir(source, destination)
                }
            }
        }
    }

    @Throws(IOException::class)
    private fun restoreUndoAssets(project: org.catrobat.catroid.content.Project) {
        val undoAssetsDirectory = getUndoAssetsDirectory(project.directory)
        for (scene in project.sceneList) {
            val sceneBackup = File(undoAssetsDirectory, scene.directory.name)
            for (assetDirectoryName in listOf(IMAGE_DIRECTORY_NAME, SOUND_DIRECTORY_NAME)) {
                val source = File(sceneBackup, assetDirectoryName)
                if (source.isDirectory) {
                    restoreAssetDirectory(source, File(scene.directory, assetDirectoryName))
                }
            }
        }
    }

    @Throws(IOException::class)
    private fun restoreAssetDirectory(source: File, destination: File) {
        destination.mkdirs()
        source.listFiles()?.forEach { sourceFile ->
            val destinationFile = File(destination, sourceFile.name)
            if (sourceFile.isDirectory) {
                restoreAssetDirectory(sourceFile, destinationFile)
            } else {
                StorageOperations.copyFile(sourceFile, destinationFile)
            }
        }
    }

    private fun getUndoAssetsDirectory(projectDirectory: File) = File(projectDirectory, "undo_assets")

    val isSingleVisibleSprite: Boolean
        get() = adapter.items.size == 2 && adapter.items[1] !is GroupSprite

    companion object {
        val TAG: String = SpriteListFragment::class.java.simpleName
        const val IMPORT_OBJECT_REQUEST_CODE = 0
    }
}
