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

package org.catrobat.catroid.test.robolectric

import android.os.Build
import android.os.Looper
import android.view.View
import android.widget.ProgressBar
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants.PROGESSIVE_INPUT_DELAY
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.bricks.WaitBrick
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.fragment.BrickSearchFragment
import org.catrobat.catroid.ui.recyclerview.fragment.ScriptFragment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.time.Duration

/**
 * The brick search waits PROGESSIVE_INPUT_DELAY after a keystroke before it searches, so a user
 * can tap a result, which closes the search, before that delayed search runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class BrickSearchFragmentTest {

    private lateinit var activity: SpriteActivity

    @Before
    fun setUp() {
        val controller = Robolectric.buildActivity(SpriteActivity::class.java)
        activity = controller.get()
        createProject()
        controller.setup()
        openSearchInControlCategory()
    }

    @After
    fun tearDown() {
        ProjectManager.getInstance().resetProjectManager()
        ProjectManager.getInstance().currentProject = null
    }

    @Test
    fun aResultTappedBeforeTheSearchDelayHasPassedDoesNotCrashTheApp() {
        val search = searchView()
        search.setQuery(activity.getString(R.string.brick_wait), true)
        // Typing again starts a delayed search that is still pending when the result is tapped.
        search.setQuery(activity.getString(R.string.brick_forever), false)
        val results = searchFragment().listView
        results.performItemClick(results.adapter.getView(0, null, results), 0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(activity.supportFragmentManager.findFragmentByTag(BrickSearchFragment.BRICK_SEARCH_FRAGMENT_TAG))

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PROGESSIVE_INPUT_DELAY))
    }

    @Test
    fun theSearchRunsOnceTheSearchDelayHasPassed() {
        val search = searchView()
        // Replace recent bricks with known results before starting the delayed search.
        search.setQuery(activity.getString(R.string.brick_forever), true)
        val results = requireNotNull(searchFragment().listAdapter)
        fun containsWaitBrick() = (0 until results.count).any { results.getItem(it) is WaitBrick }

        search.setQuery(activity.getString(R.string.brick_wait), false)
        val mainLooper = shadowOf(Looper.getMainLooper())
        mainLooper.idleFor(Duration.ofMillis(PROGESSIVE_INPUT_DELAY - 1))
        assertFalse(containsWaitBrick())

        mainLooper.idleFor(Duration.ofMillis(1))
        assertTrue(containsWaitBrick())
    }

    @Test
    fun aSubmittedSearchDoesNotRunAgainAfterTheSearchDelay() {
        searchView().setQuery(QUERY_WITHOUT_RESULTS, true)
        assertEquals(1, ShadowToast.shownToastCount())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(PROGESSIVE_INPUT_DELAY))
        assertEquals(1, ShadowToast.shownToastCount())
    }

    @Test
    fun theProgressBarIsHiddenOnceASearchIsSubmitted() {
        searchView().setQuery(activity.getString(R.string.brick_wait), true)

        val progressBar = searchFragment().requireView().findViewById<ProgressBar>(R.id.progress_bar)
        assertEquals(View.INVISIBLE, progressBar.visibility)
    }

    /**
     * Opens the search of the Control category, as its search button does. Not the search over all
     * categories: under Robolectric, spinners call the item listeners of the particle effect bricks
     * with a null view while the search builds their views.
     */
    private fun openSearchInControlCategory() {
        val scriptFragment = activity.supportFragmentManager
            .findFragmentById(R.id.fragment_container) as ScriptFragment
        val searchFragment = BrickSearchFragment.newInstance(
            scriptFragment,
            activity.getString(R.string.category_control)
        )
        activity.supportFragmentManager.beginTransaction()
            .add(R.id.fragment_container, searchFragment, BrickSearchFragment.BRICK_SEARCH_FRAGMENT_TAG)
            .addToBackStack(null)
            .commit()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun searchView(): SearchView =
        activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.search_bar).actionView as SearchView

    private fun searchFragment(): BrickSearchFragment =
        activity.supportFragmentManager
            .findFragmentByTag(BrickSearchFragment.BRICK_SEARCH_FRAGMENT_TAG) as BrickSearchFragment

    private fun createProject() {
        val project = Project(activity, javaClass.simpleName)
        val sprite = Sprite("testSprite")
        project.defaultScene.addSprite(sprite)
        ProjectManager.getInstance().currentProject = project
        ProjectManager.getInstance().currentSprite = sprite
        ProjectManager.getInstance().currentlyEditedScene = project.defaultScene
    }

    companion object {
        private const val QUERY_WITHOUT_RESULTS = "no brick matches this query"
    }
}
