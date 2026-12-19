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

import android.app.Activity
import android.content.Intent
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.openActionBarOverflowOrOptionsMenu
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.IdlingRegistry
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.FinishStageBrick
import org.catrobat.catroid.content.bricks.NoteBrick
import org.catrobat.catroid.content.bricks.SetXBrick
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.ui.FinderDataManager
import org.catrobat.catroid.ui.ProjectActivity
import org.catrobat.catroid.ui.SettingsActivity
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.controller.BackpackListManager
import org.catrobat.catroid.ui.recyclerview.fragment.ScriptFragment
import org.catrobat.catroid.ui.recyclerview.fragment.SpriteListFragment
import org.catrobat.catroid.uiespresso.ui.fragment.rvutils.RecyclerViewInteractionWrapper.onRecyclerView
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchRegressionTest {

    @get:Rule
    val sceneListRule = FragmentActivityTestRule(
        ProjectActivity::class.java,
        ProjectActivity.EXTRA_FRAGMENT_POSITION,
        ProjectActivity.FRAGMENT_SCENES
    )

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

    private val finderData = FinderDataManager.instance

    @Before
    fun setUp() {
        resetSearch()
        TestUtils.clearBackPack(BackpackListManager.getInstance())
        createProject()
        IdlingRegistry.getInstance().register(finderData.idlingResource)
    }

    @After
    fun tearDown() {
        IdlingRegistry.getInstance().unregister(finderData.idlingResource)
        resetSearch()
        TestUtils.clearBackPack(BackpackListManager.getInstance())
        TestUtils.deleteProjects(PROJECT_NAME)
    }

    @Test
    fun recreatingTheScriptsWithAnOpenSearchKeepsTheSearchOpen() {
        scriptRule.launchActivity()
        openSearch()

        recreate(scriptRule.activity)

        onView(withId(R.id.search_bar)).check(matches(isDisplayed()))
    }

    @Test
    fun returningToTheObjectsAfterASearchWithoutResultsKeepsTheSearchOpen() {
        spriteListRule.launchActivity()
        openSearch()
        onView(withId(R.id.search_bar)).perform(replaceText(QUERY_WITHOUT_RESULTS))
        onView(withId(R.id.find)).perform(click())
        closeSoftKeyboard()

        openAndLeaveTheSettings(spriteListRule.activity)

        onView(withId(R.id.search_bar)).check(matches(isDisplayed()))
    }

    @Test
    fun pressingBackInTheScriptsClosesTheSearch() {
        scriptRule.launchActivity()
        openSearch()
        closeSoftKeyboard()

        pressBack()

        assertStillShows(scriptRule.activity, ScriptFragment::class.java)
        onView(withId(R.id.search_bar)).check(matches(not(isDisplayed())))
        onView(withId(R.id.toolbar)).check(matches(isDisplayed()))
    }

    @Test
    fun pressingBackInTheObjectsClosesTheSearch() {
        spriteListRule.launchActivity()
        openSearch()
        closeSoftKeyboard()

        pressBack()

        assertStillShows(spriteListRule.activity, SpriteListFragment::class.java)
        onView(withId(R.id.search_bar)).check(matches(not(isDisplayed())))
        onView(withId(R.id.toolbar)).check(matches(isDisplayed()))
    }

    @Test
    fun findingABrickFromTheSceneListOpensItsScript() {
        sceneListRule.launchActivity()
        openSearch()
        onView(withId(R.id.search_bar)).perform(replaceText(NOTE_TEXT))
        onView(withId(R.id.find)).perform(click())

        onView(withId(R.id.search_position_indicator)).check(matches(withText("1/1")))
        onView(withId(R.id.search_bar)).check(matches(isDisplayed()))
    }

    @Test
    fun findingASceneFromTheLooksReturnsToTheProject() {
        lookListRule.launchActivity()
        openSearch()
        onView(withId(R.id.search_bar)).perform(replaceText(SECOND_SCENE_NAME))
        onView(withId(R.id.find)).perform(click())

        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(lookListRule.activity.isFinishing)
    }

    @Test
    fun packingASceneOpensTheBackpack() {
        sceneListRule.launchActivity()
        openActionBarOverflowOrOptionsMenu(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        onView(withText(R.string.backpack)).perform(click())
        onRecyclerView().atPosition(0).performCheckItemClick()
        onView(withId(R.id.confirm)).perform(click())

        onView(allOf(withText(R.string.backpack_title), isDescendantOfA(withId(R.id.toolbar))))
            .check(matches(isDisplayed()))
    }

    private fun openSearch() {
        openActionBarOverflowOrOptionsMenu(
            InstrumentationRegistry.getInstrumentation().targetContext
        )
        onView(withText(R.string.search)).perform(click())
    }

    private fun assertStillShows(activity: FragmentActivity, fragmentClass: Class<out Fragment>) {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertFalse(activity.isFinishing)
        val currentFragment =
            activity.supportFragmentManager.findFragmentById(R.id.fragment_container)
        assertTrue(fragmentClass.isInstance(currentFragment))
    }

    private fun openAndLeaveTheSettings(activity: Activity) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            activity.startActivity(Intent(activity, SettingsActivity::class.java))
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        pressBack()
    }

    private fun recreate(activity: Activity) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { activity.recreate() }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun resetSearch() {
        finderData.clearSearchResults()
        finderData.clearSearchResultsNames()
        finderData.setSearchQuery(null)
        finderData.setSearchResultIndex(-1)
        finderData.startingIndexSet = false
        finderData.currentMatchIndex = -1
        finderData.type = FinderDataManager.FragmentType.NONE
        finderData.setInitiatingFragment(FinderDataManager.FragmentType.NONE)
    }

    private fun createProject() {
        val project = Project(ApplicationProvider.getApplicationContext(), PROJECT_NAME)
        val sprite = Sprite("cat")
        val script = StartScript()
        script.addBrick(FinishStageBrick())
        script.addBrick(SetXBrick(0))
        script.addBrick(NoteBrick(NOTE_TEXT))
        sprite.addScript(script)
        project.defaultScene.addSprite(sprite)
        project.addScene(Scene(SECOND_SCENE_NAME, project))

        ProjectManager.getInstance().currentProject = project
        ProjectManager.getInstance().setCurrentlyEditedScene(project.defaultScene)
        ProjectManager.getInstance().currentSprite = sprite
        XstreamSerializer.getInstance().saveProject(project)
    }

    companion object {
        private const val PROJECT_NAME = "searchRegressionTestProject"
        private const val QUERY_WITHOUT_RESULTS = "no such name"
        private const val NOTE_TEXT = "zebra"
        private const val SECOND_SCENE_NAME = "second scene"
    }
}
