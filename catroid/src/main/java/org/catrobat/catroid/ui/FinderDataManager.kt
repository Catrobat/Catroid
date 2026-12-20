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

import androidx.test.espresso.idling.CountingIdlingResource

class FinderDataManager {
    companion object {
        val instance: FinderDataManager by lazy {
            FinderDataManager()
        }
    }

    enum class FragmentType {
        NONE, SCENE, SPRITE, SCRIPT, LOOK, SOUND
    }

    data class FinderObject(
        var sceneIndex: Int,
        var spriteIndex: Int,
        var elementIndex: Int,
        var fragmentType: FragmentType,
    )

    private val initiatingFragmentInfo = FinderObject(-1, -1, -1, FragmentType.NONE)
    private val searchResults = mutableListOf<FinderObject>()
    private val searchResultsNames = mutableListOf<String>()
    private var searchResultIndex = -1
    private var searchQuery: String? = null
    var currentMatchIndex = -1
    var type = FragmentType.NONE
    var startingIndexSet = false
    var idlingResource = CountingIdlingResource("SearchFinder")

    fun isInitiatingPosition(sceneIndex: Int, spriteIndex: Int, fragmentType: FragmentType) =
        initiatingFragmentInfo.sceneIndex == sceneIndex &&
            initiatingFragmentInfo.spriteIndex == spriteIndex &&
            initiatingFragmentInfo.fragmentType == fragmentType

    fun setInitiatingPosition(sceneIndex: Int, spriteIndex: Int, fragmentType: FragmentType) {
        initiatingFragmentInfo.sceneIndex = sceneIndex
        initiatingFragmentInfo.spriteIndex = spriteIndex
        initiatingFragmentInfo.fragmentType = fragmentType
    }

    fun setSearchQuery(query: String?) {
        searchQuery = query
    }

    fun getSearchQuery(): String? = searchQuery

    fun setSearchResultIndex(index: Int) {
        searchResultIndex = index
    }

    fun getSearchResultIndex(): Int = searchResultIndex

    fun addtoSearchResults(result: FinderObject) {
        searchResults.add(result)
    }

    fun addtoSearchResultsNames(item: String) {
        searchResultsNames.add(item)
    }

    fun getInitiatingFragment(): FragmentType = initiatingFragmentInfo.fragmentType

    fun setInitiatingFragment(initiatingFragment: FragmentType) {
        initiatingFragmentInfo.fragmentType = initiatingFragment
    }

    fun clearSearchResults() {
        searchResults.clear()
    }

    fun getCurrentResult(): FinderObject? = searchResults.getOrNull(searchResultIndex)

    fun getSearchResults(): MutableList<FinderObject> = searchResults

    fun clearSearchResultsNames() {
        searchResultsNames.clear()
    }

    fun getSearchResultsNames(): MutableList<String> = searchResultsNames
}
