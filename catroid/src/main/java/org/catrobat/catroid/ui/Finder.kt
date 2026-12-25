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
package org.catrobat.catroid.ui

import android.app.Activity
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.whenStarted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Nameable
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.databinding.ViewScriptFinderBinding
import org.catrobat.catroid.ui.FinderDataManager.FinderObject
import org.catrobat.catroid.ui.FinderDataManager.FragmentType
import org.catrobat.catroid.utils.ToastUtil
import org.koin.java.KoinJavaComponent.inject
import java.util.Locale
import androidx.core.view.isGone
import androidx.core.view.isVisible

class Finder(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {

    private var onResultFoundListener: OnResultFoundListener? = null
    private var onCloseListener: OnCloseListener? = null
    private var onOpenListener: OnOpenListener? = null
    private val projectManager: ProjectManager by inject(ProjectManager::class.java)
    private var searchJob: Job? = null
    private val isSearching: Boolean
        get() = searchJob != null

    private var binding: ViewScriptFinderBinding

    fun showNavigationButtons() {
        binding.find.visibility = GONE
        binding.findNext.visibility = VISIBLE
        binding.findPrevious.visibility = VISIBLE
        binding.searchPositionIndicator.visibility = VISIBLE
    }

    private fun hideNavigationButtons() {
        binding.findNext.visibility = GONE
        binding.findPrevious.visibility = GONE
        binding.searchPositionIndicator.visibility = GONE
        binding.find.visibility = VISIBLE
    }

    private fun formatSearchQuery(query: CharSequence): String =
        query.toString().trim().lowercase(Locale.ROOT)

    init {
        orientation = VERTICAL
        val inflater = context.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        binding = ViewScriptFinderBinding.inflate(inflater, this)
        EdgeToEdge.applyTopPadding(binding.root)

        binding.find.setOnClickListener { find() }
        binding.findNext.setOnClickListener { findNext() }
        binding.findPrevious.setOnClickListener { findPrevious() }
        binding.close.setOnClickListener { close() }

        val textWatcher: TextWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) =
                Unit

            override fun onTextChanged(newText: CharSequence, start: Int, before: Int, count: Int) {
                if (isSearching) {
                    return
                }
                if (FinderDataManager.instance.searchQuery == formatSearchQuery(newText)) {
                    showNavigationButtons()
                } else {
                    hideNavigationButtons()
                }
            }

            override fun afterTextChanged(s: Editable) = Unit
        }
        binding.searchBar.addTextChangedListener(textWatcher)
        binding.searchBar.setOnClickListener { enableFocusSearchBar() }
        binding.searchBar.setOnEditorActionListener { _, actionId, keyEvent ->
            when (actionId) {
                EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_DONE -> find()
                else -> if (keyEvent.action == KeyEvent.KEYCODE_ENTER) find()
            }
            false
        }
    }

    companion object {
        val TAG: String = Finder::class.java.simpleName
        private const val NO_INDEX = -1

        fun collectBrickText(v: View?): String {
            val sb = StringBuilder()
            when (v) {
                is TextView -> sb.append(v.text.toString().lowercase(Locale.ROOT)).append(" ")
                is ViewGroup -> for (i in 0 until v.childCount) sb.append(collectBrickText(v.getChildAt(i)))
            }
            return sb.toString()
        }

        fun containsInOrder(fullText: String, searchQuery: String): Boolean {
            var remaining = searchQuery.trim()
            var text = fullText

            while (remaining.isNotEmpty()) {
                val nextSpace = remaining.indexOf(' ')
                val token = if (nextSpace == -1) remaining else remaining.substring(0, nextSpace)

                val foundIndex = text.indexOf(token)
                if (foundIndex == -1) {
                    return false
                }

                text = text.substring(foundIndex + token.length)
                remaining = if (nextSpace == -1) "" else remaining.substring(nextSpace + 1).trim()
            }
            return true
        }

        fun searchBrickViews(v: View?, searchQuery: String): Boolean {
            val fullText = collectBrickText(v)
            if (containsInOrder(fullText, searchQuery)) {
                FinderDataManager.instance.addtoSearchResultsNames(fullText.trim())
                return true
            }
            return searchSingleView(v, searchQuery)
        }

        private fun searchSingleView(v: View?, searchQuery: String): Boolean {
            if (v is ViewGroup && v !is Spinner) {
                return (0 until v.childCount).any { searchBrickViews(v.getChildAt(it), searchQuery) }
            }
            val text = when (v) {
                is Spinner -> (v.selectedItem as? Nameable)?.name
                is TextView -> v.text.toString()
                else -> null
            }
            val match = text?.lowercase(Locale.ROOT)?.takeIf { it.contains(searchQuery) }
                ?: return false
            FinderDataManager.instance.addtoSearchResultsNames(match)
            return true
        }
    }

    private fun find() {
        if (isSearching) {
            return
        }
        val query = formatSearchQuery(binding.searchBar.text)
        if (query.isNotEmpty()) {
            if (FinderDataManager.instance.searchQuery != query) {
                FinderDataManager.instance.searchQuery = query
                binding.searchBar.setText(query)
                startSearch(query)
            } else {
                findNext()
            }
        } else {
            ToastUtil.showError(
                context, context.getString(R.string.query_field_is_empty)
            )
        }
    }

    private fun findNext() {
        FinderDataManager.instance.getSearchResults().let {
            if (it.isNotEmpty()) {
                FinderDataManager.instance.searchResultIndex = (FinderDataManager.instance.searchResultIndex + 1) % it.size
                updateUI()
            } else {
                binding.searchPositionIndicator.text = "0/0"
                ToastUtil.showError(context, context.getString(R.string.no_results_found))
            }
        }
    }

    private fun findPrevious() {
        FinderDataManager.instance.getSearchResults().let {
            if (it.isNotEmpty()) {
                val finderData = FinderDataManager.instance
                finderData.searchResultIndex =
                    if (finderData.searchResultIndex == 0) it.size - 1 else finderData.searchResultIndex - 1
                updateUI()
            } else {
                binding.searchPositionIndicator.text = "0/0"
                ToastUtil.showError(context, context.getString(R.string.no_results_found))
            }
        }
    }

    fun onFragmentChanged(sceneAndSpriteName: String) {
        openForChangeFragment()

        binding.searchPositionIndicator.text = String.format(
            Locale.ROOT,
            "%d/%d",
            FinderDataManager.instance.searchResultIndex + 1,
            FinderDataManager.instance.getSearchResults().size
        )
        binding.sceneAndSpriteName.text = sceneAndSpriteName
    }

    private fun updateUI() {
        val result = FinderDataManager.instance.getCurrentResult() ?: return
        binding.searchPositionIndicator.text = String.format(
            Locale.ROOT,
            "%d/%d",
            FinderDataManager.instance.searchResultIndex + 1,
            FinderDataManager.instance.getSearchResults().size
        )
        onResultFoundListener?.onResultFound(
            result.sceneIndex,
            result.spriteIndex,
            result.elementIndex,
            result.fragmentType,
            binding.sceneAndSpriteName
        )
    }

    /**
     * Searches on the main thread, one brick at a time, so that the screen stays usable. Building
     * the bricks' views needs the main thread: it switches the current scene and sprite, which
     * everything else on the screen uses too.
     */
    private fun startSearch(query: String) {
        val activity = context as? AppCompatActivity ?: return
        clearSearchResults()
        FinderDataManager.instance.startingIndexSet = false
        binding.find.visibility = GONE
        binding.findNext.visibility = GONE
        binding.findPrevious.visibility = GONE
        binding.searchProgressBar.visibility = VISIBLE

        FinderDataManager.instance.idlingResource.increment()
        val job = activity.lifecycleScope.launch(Dispatchers.Main) {
            searchProject(query)
            // A result can open another list, which isn't possible while the screen is hidden.
            activity.whenStarted { showFirstResult(activity) }
        }
        job.invokeOnCompletion { FinderDataManager.instance.idlingResource.decrement() }
        searchJob = job
    }

    private fun showFirstResult(activity: Activity) {
        searchJob = null
        binding.searchProgressBar.visibility = GONE
        if (!activity.isFinishing) {
            showNavigationButtons()
            findNext()
        }
    }

    private fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
        binding.searchProgressBar.visibility = GONE
    }

    private fun clearSearchResults() {
        FinderDataManager.instance.searchResultIndex = NO_INDEX
        FinderDataManager.instance.clearSearchResults()
        FinderDataManager.instance.clearSearchResultsNames()
    }

    /** Stops a running search when its screen goes away, so that the next one shows no partial results. */
    fun onScreenDestroyed() {
        if (isSearching) {
            cancelSearch()
            clearSearchResults()
            FinderDataManager.instance.searchQuery = null
        }
    }

    private suspend fun searchProject(query: String) {
        val scenes = projectManager.currentProject.sceneList.toList()
        for ((sceneIndex, scene) in scenes.withIndex()) {
            if (scenes.size > 1) {
                matchName(scene.name, query)?.let { name ->
                    val result = FinderObject(sceneIndex, sceneIndex, sceneIndex, FragmentType.SCENE)
                    addSearchResult(result, NO_INDEX, NO_INDEX, name)
                }
            }
            for ((spriteIndex, sprite) in scene.spriteList.toList().withIndex()) {
                yield()
                searchSprite(query, scene, sceneIndex, sprite, spriteIndex)
            }
        }
    }

    private suspend fun searchSprite(
        query: String,
        scene: Scene,
        sceneIndex: Int,
        sprite: Sprite,
        spriteIndex: Int
    ) {
        val bricks = mutableListOf<Brick>()
        sprite.scriptList.forEach { script ->
            script.setParents()
            script.addToFlatList(bricks)
        }

        matchName(sprite.name, query)?.let { name ->
            val result = FinderObject(sceneIndex, spriteIndex, spriteIndex, FragmentType.SPRITE)
            addSearchResult(result, sceneIndex, NO_INDEX, name)
        }
        for ((brickIndex, brick) in bricks.withIndex()) {
            yield()
            if (searchBrickViews(createBrickView(brick, scene, sprite), query)) {
                val result = FinderObject(sceneIndex, spriteIndex, brickIndex, FragmentType.SCRIPT)
                addSearchResult(result, sceneIndex, spriteIndex, null)
            }
        }
        sprite.lookList.forEachIndexed { lookIndex, look ->
            matchName(look.name, query)?.let { name ->
                val result = FinderObject(sceneIndex, spriteIndex, lookIndex, FragmentType.LOOK)
                addSearchResult(result, sceneIndex, spriteIndex, name)
            }
        }
        sprite.soundList.forEachIndexed { soundIndex, sound ->
            matchName(sound.name, query)?.let { name ->
                val result = FinderObject(sceneIndex, spriteIndex, soundIndex, FragmentType.SOUND)
                addSearchResult(result, sceneIndex, spriteIndex, name)
            }
        }
    }

    /**
     * Bricks fill their spinners from the current sprite, and select another entry if theirs is
     * missing there. So the brick's own sprite must be the current one while its view is built.
     */
    private fun createBrickView(brick: Brick, scene: Scene, sprite: Sprite): View {
        val editedScene = projectManager.currentlyEditedScene
        val editedSprite: Sprite? = projectManager.currentSprite
        projectManager.setCurrentlyEditedScene(scene)
        projectManager.currentSprite = sprite
        try {
            return brick.getView(context)
        } finally {
            projectManager.setCurrentlyEditedScene(editedScene)
            projectManager.currentSprite = editedSprite
        }
    }

    private fun matchName(name: String?, query: String): String? =
        name?.lowercase(Locale.ROOT)?.takeIf { it.contains(query) }

    /**
     * Adds a search result. The result's list is the scene list, the sprite list of a scene, or
     * a fragment of a sprite; [listSceneIndex] and [listSpriteIndex] are [NO_INDEX] where the
     * list does not belong to a scene or sprite. If the search was started in that list, the
     * search starts at this result.
     */
    private fun addSearchResult(
        result: FinderObject,
        listSceneIndex: Int,
        listSpriteIndex: Int,
        name: String?
    ) {
        val finderData = FinderDataManager.instance
        finderData.addtoSearchResults(result)
        name?.let { finderData.addtoSearchResultsNames(it) }
        if (!finderData.startingIndexSet &&
            finderData.isInitiatingPosition(listSceneIndex, listSpriteIndex, result.fragmentType)
        ) {
            finderData.searchResultIndex = finderData.getSearchResults().size - 2
            finderData.startingIndexSet = true
        }
    }

    val isOpen: Boolean
        get() = isVisible

    fun setInitiatingFragment(fragmentEnum: FragmentType) {
        FinderDataManager.instance.setInitiatingFragment(fragmentEnum)
    }

    fun setInitiatingPosition(sceneIndex: Int, spriteIndex: Int, fragmentType: FragmentType) {
        FinderDataManager.instance.setInitiatingPosition(sceneIndex, spriteIndex, fragmentType)
    }

    fun open() {
        this.visibility = VISIBLE
        val inputMethodManager =
            context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        inputMethodManager.toggleSoftInputFromWindow(
            binding.searchBar.applicationWindowToken, InputMethodManager.SHOW_FORCED, 0
        )
        onOpenListener?.onOpen()
        binding.searchBar.requestFocus()
    }

    fun disableFocusSearchBar() {
        binding.searchBar.isFocusable = false
    }

    private fun enableFocusSearchBar() {
        if (binding.searchBar.isFocusable) {
            return
        }
        binding.searchBar.isFocusableInTouchMode = true
        binding.searchBar.requestFocus()
        val inputMethodManager =
            context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        inputMethodManager.showSoftInput(binding.searchBar, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun openForChangeFragment() {
        this.visibility = VISIBLE
        showNavigationButtons()
        onOpenListener?.onOpen()
        binding.searchBar.setText(FinderDataManager.instance.searchQuery)
        binding.searchBar.isFocusable = false
    }

    fun closeIfOpen() {
        if (isOpen) {
            close()
        }
    }

    fun close() {
        cancelSearch()
        this.visibility = GONE
        FinderDataManager.instance.clearSearchResults()
        FinderDataManager.instance.clearSearchResultsNames()
        binding.searchBar.text.clear()
        binding.searchBar.isFocusableInTouchMode = true
        FinderDataManager.instance.searchQuery = null
        FinderDataManager.instance.setInitiatingFragment(FragmentType.NONE)
        FinderDataManager.instance.type = FragmentType.NONE
        FinderDataManager.instance.currentMatchIndex = -1
        FinderDataManager.instance.startingIndexSet = false
        onCloseListener?.onClose()
        hideNavigationButtons()
        this.hideKeyboard()
    }

    val isClosed: Boolean
        get() = isGone

    fun setOnResultFoundListener(onResultFoundListener: OnResultFoundListener?) {
        this.onResultFoundListener = onResultFoundListener
    }

    fun setOnCloseListener(onCloseListener: OnCloseListener?) {
        this.onCloseListener = onCloseListener
    }

    fun setOnOpenListener(onOpenListener: OnOpenListener?) {
        this.onOpenListener = onOpenListener
    }

    fun interface OnResultFoundListener {
        fun onResultFound(
            sceneIndex: Int,
            spriteIndex: Int,
            elementIndex: Int,
            type: FragmentType,
            textView: TextView?
        )
    }

    fun interface OnCloseListener {
        fun onClose()
    }

    fun interface OnOpenListener {
        fun onOpen()
    }
}
