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

package org.catrobat.catroid.uiespresso.ui.fragment

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.EditText
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onIdle
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.IdlingRegistry
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.NoteBrick
import org.catrobat.catroid.content.bricks.SetLookBrick
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.test.utils.SearchTestUtils
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.ui.Finder
import org.catrobat.catroid.ui.FinderDataManager
import org.catrobat.catroid.ui.ProjectActivity
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.loadFragment
import org.catrobat.catroid.uiespresso.ui.fragment.actionutils.ActionUtils
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Tests what a user can do while a search is still running. */
@RunWith(AndroidJUnit4::class)
class RunningSearchTest {

    @get:Rule
    val spriteListRule = FragmentActivityTestRule(
        ProjectActivity::class.java,
        ProjectActivity.EXTRA_FRAGMENT_POSITION,
        ProjectActivity.FRAGMENT_SPRITES
    )

    @get:Rule
    val scriptRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_SCRIPTS
    )

    @get:Rule
    val lookListRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_LOOKS
    )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val projectManager = ProjectManager.getInstance()
    private val finderData = FinderDataManager.instance
    private lateinit var sprite: Sprite
    private lateinit var otherSprite: Sprite

    @Before
    fun setUp() {
        SearchTestUtils.resetSearch()
        createProject()
        IdlingRegistry.getInstance().register(finderData.idlingResource)
    }

    @After
    fun tearDown() {
        IdlingRegistry.getInstance().unregister(finderData.idlingResource)
        SearchTestUtils.resetSearch()
        TestUtils.deleteProjects(PROJECT_NAME)
    }

    @Test
    fun anObjectOpenedDuringASearchStaysTheCurrentObject() {
        spriteListRule.launchActivity()
        val monitor = instrumentation.addMonitor(SpriteActivity::class.java.name, null, false)
        try {
            instrumentation.runOnMainSync {
                val activity = spriteListRule.activity
                search(activity, NOTE_TEXT)
                val otherRow = activity.findViewById<RecyclerView>(R.id.recycler_view)
                    .findViewHolderForAdapterPosition(OTHER_SPRITE_POSITION)
                checkNotNull(otherRow).itemView.performClick()
            }
            onIdle()

            assertSame(otherSprite, projectManager.currentSprite)
        } finally {
            monitor.lastActivity?.finish()
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun aClosedSearchAddsNoResultsToTheNextSearch() {
        lookListRule.launchActivity()
        val activity = lookListRule.activity
        val interruption = duringTheSearch {
            finder(activity).close()
            activity.loadFragment(SpriteActivity.FRAGMENT_SOUNDS)
            activity.supportFragmentManager.executePendingTransactions()
            search(activity, SECOND_NOTE_TEXT)
        }

        instrumentation.runOnMainSync { search(activity, NOTE_TEXT) }
        interruption.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        onIdle()

        val names = finderData.getSearchResultsNames()
        assertTrue("$names", names.all { it.contains(SECOND_NOTE_TEXT) })
        assertEquals(1, finderData.getSearchResults().size)
    }

    @Test
    fun drawingAScriptDuringASearchKeepsItsLook() {
        val look = sprite.lookList.single()
        val setLookBrick = SetLookBrick().apply { setLook(look) }
        sprite.scriptList.single().addBrick(setLookBrick)
        scriptRule.launchActivity()
        val interruption = duringTheSearch { setLookBrick.getView(scriptRule.activity) }

        instrumentation.runOnMainSync { search(scriptRule.activity, QUERY_WITHOUT_RESULTS) }
        interruption.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        onIdle()

        assertSame(look, setLookBrick.look)
    }

    @Test
    fun recreatingTheScriptsDuringASearchStopsTheSearch() {
        scriptRule.launchActivity()
        val interruption = duringTheSearch { scriptRule.activity.recreate() }
        repeat(BRICKS_LEFT_TO_SEARCH) {
            otherSprite.scriptList.single().addBrick(NoteBrick(SECOND_NOTE_TEXT))
        }

        instrumentation.runOnMainSync { search(scriptRule.activity, NOTE_TEXT) }
        interruption.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        instrumentation.waitForIdleSync()

        onView(withId(R.id.find)).check(matches(isDisplayed()))
        assertNull(finderData.searchQuery)
    }

    private fun finder(activity: FragmentActivity): Finder = activity.findViewById(R.id.findview)

    private fun search(activity: FragmentActivity, query: String) {
        val finder = finder(activity)
        finder.open()
        finder.findViewById<EditText>(R.id.search_bar).setText(query)
        finder.findViewById<View>(R.id.find).performClick()
    }

    /** Runs the action on the main thread, like a tap, once the search has reached the other object. */
    private fun duringTheSearch(action: () -> Unit): FutureTask<Unit> {
        val interruption = FutureTask(action)
        val script = StartScript()
        script.addBrick(InterruptingBrick(NOTE_TEXT, interruption))
        script.addBrick(NoteBrick(SECOND_NOTE_TEXT))
        otherSprite.addScript(script)
        return interruption
    }

    private class InterruptingBrick(
        text: String,
        @Transient private val interruption: FutureTask<Unit>
    ) : NoteBrick(text) {
        @Transient
        private var hasInterrupted = false

        override fun getView(context: Context): View {
            if (!hasInterrupted) {
                hasInterrupted = true
                Handler(Looper.getMainLooper()).post(interruption)
                if (Looper.myLooper() != Looper.getMainLooper()) {
                    interruption.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                }
            }
            return super.getView(context)
        }
    }

    private fun createProject() {
        val project = Project(ApplicationProvider.getApplicationContext(), PROJECT_NAME)
        sprite = Sprite("quokka")
        sprite.addScript(StartScript())
        otherSprite = Sprite("yak")
        project.defaultScene.addSprite(sprite)
        project.defaultScene.addSprite(otherSprite)

        projectManager.currentProject = project
        projectManager.setCurrentlyEditedScene(project.defaultScene)
        XstreamSerializer.getInstance().saveProject(project)
        projectManager.currentSprite = otherSprite
        ActionUtils.addLook(projectManager, "ibis look")
        projectManager.currentSprite = sprite
        ActionUtils.addLook(projectManager, "heron look")
    }

    companion object {
        private const val PROJECT_NAME = "runningSearchTestProject"
        private const val QUERY_WITHOUT_RESULTS = "no such name"
        private const val NOTE_TEXT = "zebra"
        private const val SECOND_NOTE_TEXT = "okapi"
        private const val OTHER_SPRITE_POSITION = 2
        private const val BRICKS_LEFT_TO_SEARCH = 100
        private const val TIMEOUT_SECONDS = 10L
    }
}
