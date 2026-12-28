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
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewConfiguration
import android.widget.EditText
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onIdle
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.openActionBarOverflowOrOptionsMenu
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.IdlingRegistry
import androidx.test.espresso.NoMatchingViewException
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.MotionEvents
import androidx.test.espresso.action.Press
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.longClick
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.RootMatchers.isPlatformPopup
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.hasFocus
import androidx.test.espresso.matcher.ViewMatchers.hasSibling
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
import org.catrobat.catroid.test.utils.SearchTestUtils
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.ui.FinderDataManager
import org.catrobat.catroid.ui.ProjectActivity
import org.catrobat.catroid.ui.ProjectListActivity
import org.catrobat.catroid.ui.SettingsActivity
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.controller.BackpackListManager
import org.catrobat.catroid.ui.dragndrop.BrickListView
import org.catrobat.catroid.ui.recyclerview.fragment.ScriptFragment
import org.catrobat.catroid.ui.recyclerview.fragment.SpriteListFragment
import org.catrobat.catroid.uiespresso.content.brick.utils.BrickDataInteractionWrapper.onBrickAtPosition
import org.catrobat.catroid.uiespresso.ui.fragment.actionutils.ActionUtils
import org.catrobat.catroid.uiespresso.ui.fragment.rvutils.RecyclerViewInteractionWrapper.onRecyclerView
import org.catrobat.catroid.uiespresso.util.rules.BaseActivityTestRule
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.instanceOf
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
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

    @get:Rule
    val soundListRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_SOUNDS
    )

    @get:Rule
    val projectListRule = BaseActivityTestRule(ProjectListActivity::class.java, false, false)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val finderData = FinderDataManager.instance
    private lateinit var project: Project
    private lateinit var sprite: Sprite

    @Before
    fun setUp() {
        SearchTestUtils.resetSearch()
        TestUtils.clearBackPack(BackpackListManager.getInstance())
        createProject()
        IdlingRegistry.getInstance().register(finderData.idlingResource)
    }

    @After
    fun tearDown() {
        IdlingRegistry.getInstance().unregister(finderData.idlingResource)
        SearchTestUtils.resetSearch()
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
        searchFor(QUERY_WITHOUT_RESULTS)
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
        searchFor(NOTE_TEXT)

        onView(withId(R.id.search_position_indicator)).check(matches(withText("1/1")))
        onView(withId(R.id.search_bar)).check(matches(isDisplayed()))
    }

    @Test
    fun findingASceneFromTheLooksReturnsToTheProject() {
        lookListRule.launchActivity()
        searchFor(SECOND_SCENE_NAME)

        instrumentation.waitForIdleSync()
        assertTrue(lookListRule.activity.isFinishing)
    }

    @Test
    fun packingASceneOpensTheBackpack() {
        sceneListRule.launchActivity()
        openActionBarOverflowOrOptionsMenu(instrumentation.targetContext)
        onView(withText(R.string.backpack)).perform(click())
        onRecyclerView().atPosition(0).performCheckItemClick()
        onView(withId(R.id.confirm)).perform(click())

        onView(allOf(withText(R.string.backpack_title), isDescendantOfA(withId(R.id.toolbar))))
            .check(matches(isDisplayed()))
    }

    @Test
    fun theNavigationStaysHiddenWhileTheSearchRuns() {
        spriteListRule.launchActivity()
        openSearch()
        onView(withId(R.id.search_bar)).perform(replaceText(NOTE_TEXT))

        var previousShownDuringTheSearch = true
        instrumentation.runOnMainSync {
            val activity = spriteListRule.activity
            finderView(activity, R.id.find).performClick()
            previousShownDuringTheSearch =
                finderView(activity, R.id.find_previous).visibility == View.VISIBLE
        }
        onIdle()

        assertFalse(previousShownDuringTheSearch)
    }

    @Test
    fun closingARunningSearchStaysInTheLooks() {
        lookListRule.launchActivity()
        openSearch()
        onView(withId(R.id.search_bar)).perform(replaceText(SECOND_SCENE_NAME))

        instrumentation.runOnMainSync {
            val activity = lookListRule.activity
            finderView(activity, R.id.find).performClick()
            finderView(activity, R.id.close).performClick()
        }
        onIdle()
        instrumentation.waitForIdleSync()

        assertFalse(lookListRule.activity.isFinishing)
    }

    @Test
    fun aNewQueryStartsInTheCurrentScript() {
        addNoteToTheBackgroundAndTheObject(SECOND_NOTE_TEXT)
        scriptRule.launchActivity()
        searchFor(NOTE_TEXT)
        onView(withId(R.id.search_position_indicator)).check(matches(withText("1/1")))

        onView(withId(R.id.search_bar)).perform(replaceText(SECOND_NOTE_TEXT))
        onView(withId(R.id.find)).perform(click())

        onView(withId(R.id.search_position_indicator)).check(matches(withText("2/2")))
    }

    @Test
    fun theSearchFieldStaysEditableAfterAResultInTheSameList() {
        spriteListRule.launchActivity()
        searchFor(SPRITE_NAME)
        onView(withId(R.id.search_position_indicator)).check(matches(withText("1/1")))

        onView(withId(R.id.search_bar)).perform(click())

        onView(withId(R.id.search_bar)).check(matches(hasFocus()))
        closeSoftKeyboard()
    }

    @Test
    fun findingAResultAfterRenamingASceneEditsTheLoadedProject() {
        sceneListRule.launchActivity()
        renameTheFirstScene(RENAMED_SCENE_NAME)

        searchFor(NOTE_TEXT)
        instrumentation.waitForIdleSync()

        val projectManager = ProjectManager.getInstance()
        val editedScene = projectManager.currentlyEditedScene
        assertTrue(projectManager.currentProject.sceneList.any { it === editedScene })
    }

    @Test
    fun findingALookOfAnotherObjectFromTheScriptsSwitchesTheObject() {
        addObjectWithLook()
        scriptRule.launchActivity()

        searchFor(LOOK_QUERY)
        instrumentation.waitForIdleSync()

        assertEquals("$defaultSceneName: $OTHER_SPRITE_NAME", titleOf(scriptRule.activity))
    }

    @Test
    fun findingALookOfAnotherObjectFromTheLooksSwitchesTheObject() {
        addObjectWithLook()
        lookListRule.launchActivity()

        searchFor(LOOK_QUERY)
        instrumentation.waitForIdleSync()

        assertEquals("$defaultSceneName: $OTHER_SPRITE_NAME", titleOf(lookListRule.activity))
    }

    @Test
    fun openingASceneAfterASceneResultShowsItsObjects() {
        sceneListRule.launchActivity()
        searchFor(SECOND_SCENE_NAME)
        onView(withId(R.id.search_position_indicator)).check(matches(withText("1/1")))
        closeSoftKeyboard()

        onRecyclerView().atPosition(0).perform(click())

        assertStillShows(sceneListRule.activity, SpriteListFragment::class.java)
    }

    @Test
    fun resumingAfterAnObjectResultStaysInTheObjects() {
        spriteListRule.launchActivity()
        searchFor(SPRITE_NAME)
        onView(withId(R.id.search_position_indicator)).check(matches(withText("1/1")))
        closeSoftKeyboard()

        val monitor = instrumentation.addMonitor(SpriteActivity::class.java.name, null, false)
        try {
            openAndLeaveTheSettings(spriteListRule.activity)
            instrumentation.waitForIdleSync()

            assertEquals(0, monitor.hits)
        } finally {
            monitor.lastActivity?.finish()
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun deletingAnObjectClosesTheSearch() {
        spriteListRule.launchActivity()
        searchFor(SPRITE_NAME)
        closeSoftKeyboard()

        openRowSettings(SPRITE_NAME)
        onView(withText(R.string.delete)).inRoot(isPlatformPopup()).perform(click())

        onView(withId(R.id.search_bar)).check(matches(not(isDisplayed())))
    }

    @Test
    fun draggingALookClosesTheSearch() {
        ActionUtils.addLook(ProjectManager.getInstance(), LOOK_NAME)
        lookListRule.launchActivity()

        assertDraggingClosesTheSearch(LOOK_NAME)
    }

    @Test
    fun draggingASoundClosesTheSearch() {
        ActionUtils.addSound(ProjectManager.getInstance(), SOUND_NAME)
        soundListRule.launchActivity()

        assertDraggingClosesTheSearch(SOUND_NAME)
    }

    @Test
    fun draggingAnObjectClosesTheSearch() {
        spriteListRule.launchActivity()

        assertDraggingClosesTheSearch(SPRITE_NAME)
    }

    @Test
    fun draggingASceneClosesTheSearch() {
        sceneListRule.launchActivity()

        assertDraggingClosesTheSearch(SECOND_SCENE_NAME)
    }

    @Test
    fun movingABrickClosesTheSearch() {
        scriptRule.launchActivity()
        searchFor(NOTE_TEXT)
        onView(withId(R.id.search_position_indicator)).check(matches(withText("1/1")))
        closeSoftKeyboard()

        assertFalse(isMovingWhileHoldingBrickAt(FINISH_STAGE_BRICK_POSITION))
        onView(withId(R.id.search_bar)).check(matches(not(isDisplayed())))

        assertTrue(isMovingWhileHoldingBrickAt(FINISH_STAGE_BRICK_POSITION))
    }

    @Test
    fun theSettingsOfAProjectOfferNoSearch() {
        projectListRule.launchActivity(null)

        openTheProjectSettings(PROJECT_NAME)

        onView(withText(R.string.search)).inRoot(isPlatformPopup()).check(doesNotExist())
        pressBack()
    }

    private fun openSearch() {
        openActionBarOverflowOrOptionsMenu(instrumentation.targetContext)
        onView(withText(R.string.search)).perform(click())
    }

    private fun searchFor(query: String) {
        openSearch()
        onView(withId(R.id.search_bar)).perform(replaceText(query))
        onView(withId(R.id.find)).perform(click())
    }

    private fun assertDraggingClosesTheSearch(rowTitle: String) {
        searchFor(rowTitle)
        onView(withId(R.id.search_position_indicator)).check(matches(withText("1/1")))
        closeSoftKeyboard()

        onView(allOf(withId(R.id.title_view), withText(rowTitle))).perform(longClick())

        onView(withId(R.id.search_bar)).check(matches(not(isDisplayed())))
    }

    /**
     * Holds the brick at [position] for longer than a long press and tells whether a move had
     * started before the finger is lifted. With longClick(), lifting the finger ends the move
     * before a test can see it.
     */
    private fun isMovingWhileHoldingBrickAt(position: Int): Boolean {
        var isMoving = false
        onBrickAtPosition(position).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isDisplayed()

            override fun getDescription() = "hold the brick"

            override fun perform(uiController: UiController, view: View) {
                // Starting a move redraws the list and detaches this row, so the list is looked up first.
                val brickList = checkNotNull(
                    generateSequence(view.parent) { it.parent }.filterIsInstance<BrickListView>().firstOrNull()
                ) { "The brick is not shown in a BrickListView" }
                val location = IntArray(2)
                view.getLocationOnScreen(location)
                val center = floatArrayOf(location[0] + view.width / 2f, location[1] + view.height / 2f)
                val down = MotionEvents.sendDown(uiController, center, Press.FINGER.describePrecision()).down
                try {
                    uiController.loopMainThreadForAtLeast(ViewConfiguration.getLongPressTimeout() * 2L)
                    isMoving = brickList.isCurrentlyMoving
                } finally {
                    MotionEvents.sendUp(uiController, down)
                    down.recycle()
                }
            }
        })
        return isMoving
    }

    private fun finderView(activity: Activity, id: Int): View =
        activity.findViewById<View>(R.id.findview).findViewById(id)

    /**
     * The project list loads its rows twice on background threads, which Espresso doesn't wait for:
     * the row may not be shown yet, and a reload can rebind it in the middle of a tap. So this taps
     * until the popup shows. The check uses the focused window and fails at once when the popup
     * isn't there, and a tap finds no button once the popup has the focus.
     */
    private fun openTheProjectSettings(title: String) {
        val deadline = SystemClock.uptimeMillis() + ACTIVITY_TIMEOUT_MILLIS
        while (true) {
            try {
                openRowSettings(title)
            } catch (exception: NoMatchingViewException) {
                Log.d(TAG, "No settings button to tap", exception)
            }
            try {
                onView(withText(R.string.rename)).check(matches(isDisplayed()))
                return
            } catch (exception: NoMatchingViewException) {
                if (SystemClock.uptimeMillis() > deadline) {
                    throw exception
                }
                SystemClock.sleep(POLL_INTERVAL_MILLIS)
            }
        }
    }

    /**
     * On a busy emulator a tap can turn into a long press, which opens no popup. With a rollback
     * action, Espresso notices that and taps again; closing the keyboard is harmless here.
     */
    private fun openRowSettings(title: String) {
        onView(rowSettingsButton(title)).perform(click(ViewActions.closeSoftKeyboard()))
    }

    private fun rowSettingsButton(title: String) =
        allOf(withId(R.id.settings_button), hasSibling(hasDescendant(withText(title))))

    private fun renameTheFirstScene(newName: String) {
        openActionBarOverflowOrOptionsMenu(instrumentation.targetContext)
        onView(withText(R.string.rename)).perform(click())
        onRecyclerView().atPosition(0).perform(click())
        onView(withText(R.string.rename_scene_dialog)).inRoot(isDialog()).check(matches(isDisplayed()))
        onView(allOf(withText(defaultSceneName), isDisplayed(), instanceOf(EditText::class.java)))
            .inRoot(isDialog())
            .perform(replaceText(newName))
        closeSoftKeyboard()
        onView(allOf(withId(android.R.id.button1), withText(R.string.ok))).inRoot(isDialog()).perform(click())
        onView(withText(newName)).check(matches(isDisplayed()))
    }

    private fun titleOf(activity: SpriteActivity): String {
        var title = ""
        instrumentation.runOnMainSync { title = activity.createActionBarTitle() }
        return title
    }

    private fun assertStillShows(activity: FragmentActivity, fragmentClass: Class<out Fragment>) {
        instrumentation.waitForIdleSync()
        assertFalse(activity.isFinishing)
        val currentFragment =
            activity.supportFragmentManager.findFragmentById(R.id.fragment_container)
        assertTrue(fragmentClass.isInstance(currentFragment))
    }

    private fun openAndLeaveTheSettings(activity: Activity) {
        val monitor = instrumentation.addMonitor(SettingsActivity::class.java.name, null, false)
        try {
            instrumentation.runOnMainSync {
                activity.startActivity(Intent(activity, SettingsActivity::class.java))
            }
            val settings = checkNotNull(
                instrumentation.waitForMonitorWithTimeout(monitor, ACTIVITY_TIMEOUT_MILLIS)
            ) { "The settings did not open" }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { settings.finish() }
            instrumentation.waitForIdleSync()
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    private fun recreate(activity: Activity) {
        instrumentation.runOnMainSync { activity.recreate() }
        instrumentation.waitForIdleSync()
    }

    private val defaultSceneName: String
        get() = project.defaultScene.name

    private fun createProject() {
        project = Project(ApplicationProvider.getApplicationContext(), PROJECT_NAME)
        sprite = Sprite(SPRITE_NAME)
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

    private fun addNoteToTheBackgroundAndTheObject(text: String) {
        val backgroundScript = StartScript()
        backgroundScript.addBrick(NoteBrick(text))
        project.defaultScene.backgroundSprite.addScript(backgroundScript)
        sprite.scriptList[0].addBrick(NoteBrick(text))
        XstreamSerializer.getInstance().saveProject(project)
    }

    private fun addObjectWithLook() {
        val projectManager = ProjectManager.getInstance()
        val otherSprite = Sprite(OTHER_SPRITE_NAME)
        project.defaultScene.addSprite(otherSprite)
        projectManager.currentSprite = otherSprite
        ActionUtils.addLook(projectManager, LOOK_NAME)
        projectManager.currentSprite = sprite
    }

    companion object {
        private const val PROJECT_NAME = "searchRegressionTestProject"
        private const val QUERY_WITHOUT_RESULTS = "no such name"
        private const val NOTE_TEXT = "zebra"
        private const val SECOND_NOTE_TEXT = "okapi"
        private const val SPRITE_NAME = "quokka"
        private const val OTHER_SPRITE_NAME = "yak"
        private const val LOOK_NAME = "ibis look"
        private const val LOOK_QUERY = "ibis"
        private const val SOUND_NAME = "lemur sound"
        private const val FINISH_STAGE_BRICK_POSITION = 1
        private const val SECOND_SCENE_NAME = "second scene"
        private const val RENAMED_SCENE_NAME = "renamed scene"
        private const val ACTIVITY_TIMEOUT_MILLIS = 5000L
        private const val POLL_INTERVAL_MILLIS = 100L
        private val TAG = SearchRegressionTest::class.java.simpleName
    }
}
