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

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isEnabled
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.WaitForConditionAction.Companion.waitFor
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.IfLogicBeginBrick
import org.catrobat.catroid.content.bricks.PlaceAtBrick
import org.catrobat.catroid.content.bricks.SetXBrick
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.dragndrop.BrickListView
import org.catrobat.catroid.uiespresso.content.brick.utils.BrickDataInteractionWrapper.onBrickAtPosition
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.not
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Integration-style Espresso tests that exercise the full production wiring
 * for each undo-able script action: copy, move, comment out, comment in,
 * delete, and cancel-move.
 *
 * Unlike ProjectUndoManagerTest, which drives the manager directly, these tests go through
 * the real UI layer: ScriptFragment, BrickListView and ProjectUndoManager together.
 *
 * Project layout after setUp (brick positions):
 *   0: WhenStartedBrick (script header)
 *   1: IfLogicBeginBrick
 *   2: SetXBrick (inside if-branch)
 *   3: IfLogicElseBrick
 *   4: SetXBrick (inside else-branch)
 *   5: IfLogicEndBrick
 *   6: SetXBrick (standalone, after the if)
 */
@RunWith(AndroidJUnit4::class)
class ScriptUndoIntegrationTest {

    private val waitThreshold = 5000L

    @get:Rule
    val baseActivityTestRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_SCRIPTS
    )

    private lateinit var initialProject: String

    @Before
    fun setUp() {
        createProject()
        baseActivityTestRule.launchActivity()
    }

    @After
    fun tearDown() {
        TestUtils.deleteProjects(ScriptUndoIntegrationTest::class.java.simpleName)
    }

    @Test
    fun testCopyBrickUndoRedo() {
        onBrickAtPosition(6).performClick()
        onView(withText(R.string.brick_context_dialog_copy_brick))
            .perform(click())

        // Commit the hovering brick by calling stopMoving on the BrickListView
        dropHoveringBrick()

        assertUndoRedoRoundTrip()
    }

    @Test
    fun testAddBrickUndoRedo() {
        onView(withId(R.id.button_add)).perform(click())
        onView(withText(R.string.category_motion)).perform(click())
        onView(withText(R.string.brick_place_at)).perform(click())

        // Adding a brick via AddBrickFragment triggers startMoving() in ScriptFragment
        dropHoveringBrick()

        onView(withId(R.id.menu_undo))
            .perform(waitFor(isEnabled(), waitThreshold))

        // The brick appears after placement
        val placedPosition = findBrickPosition(PlaceAtBrick::class.java)
        assertNotEquals("Placed brick must be in the script", -1, placedPosition)
        onBrickAtPosition(placedPosition).checkShowsText(R.string.brick_place_at)
        val projectAfterAdd = getProjectAsXmlString()

        // It disappears after Undo
        onView(withId(R.id.menu_undo)).perform(click())
        onView(withId(R.id.menu_redo))
            .perform(waitFor(isEnabled(), waitThreshold))
        assertEquals(-1, findBrickPosition(PlaceAtBrick::class.java))
        assertEquals(initialProject, getProjectAsXmlString())

        // It returns at the same position after Redo
        onView(withId(R.id.menu_redo)).perform(click())
        onView(withId(R.id.menu_undo))
            .perform(waitFor(isEnabled(), waitThreshold))
        onView(withId(R.id.menu_redo)).check(matches(not(isEnabled())))
        assertEquals(placedPosition, findBrickPosition(PlaceAtBrick::class.java))
        onBrickAtPosition(placedPosition).checkShowsText(R.string.brick_place_at)
        assertEquals(projectAfterAdd, getProjectAsXmlString())
    }

    @Test
    fun testCancelInsertKeepsRedo() {
        onBrickAtPosition(6).performDeleteBrick()
        onView(withId(R.id.menu_undo)).perform(waitFor(isEnabled(), waitThreshold))
        onView(withId(R.id.menu_undo)).perform(click())
        onView(withId(R.id.menu_redo)).perform(waitFor(isEnabled(), waitThreshold))

        onView(withId(R.id.button_add)).perform(click())
        onView(withText(R.string.category_motion)).perform(click())
        onView(withText(R.string.brick_place_at)).perform(click())

        // Discard the hovering brick instead of placing it
        pressBack()

        onView(withId(R.id.menu_redo)).check(matches(isEnabled()))
        onView(withId(R.id.menu_undo)).check(matches(not(isEnabled())))
        assertEquals(-1, findBrickPosition(PlaceAtBrick::class.java))
        assertEquals(initialProject, getProjectAsXmlString())
    }

    @Test
    fun testCancelCopyKeepsRedo() {
        onBrickAtPosition(6).performDeleteBrick()
        onView(withId(R.id.menu_undo)).perform(waitFor(isEnabled(), waitThreshold))
        onView(withId(R.id.menu_undo)).perform(click())
        onView(withId(R.id.menu_redo)).perform(waitFor(isEnabled(), waitThreshold))

        onBrickAtPosition(6).performClick()
        onView(withText(R.string.brick_context_dialog_copy_brick))
            .perform(click())

        // Discard the hovering copy instead of placing it
        pressBack()

        onView(withId(R.id.menu_redo)).check(matches(isEnabled()))
        onView(withId(R.id.menu_undo)).check(matches(not(isEnabled())))
        assertEquals(initialProject, getProjectAsXmlString())
    }

    @Test
    fun testCopyControlStructureUndoRedo() {
        onBrickAtPosition(0).performClick()
        onView(withText(R.string.brick_context_dialog_copy_script))
            .perform(click())

        dropHoveringBrick()

        assertUndoRedoRoundTrip()
    }

    @Test
    fun testCommentOutBrickUndoRedo() {
        onBrickAtPosition(6).performClick()
        onView(withText(R.string.brick_context_dialog_comment_out))
            .perform(click())

        assertUndoRedoRoundTrip()
    }

    @Test
    fun testCommentInScriptUndoRedo() {
        onBrickAtPosition(0).performClick()
        onView(withText(R.string.brick_context_dialog_comment_out_script))
            .perform(click())

        onView(withId(R.id.menu_undo))
            .perform(waitFor(isEnabled(), waitThreshold))

        onBrickAtPosition(0).performClick()
        onView(withText(R.string.brick_context_dialog_comment_in_script))
            .perform(click())

        onView(withId(R.id.menu_undo))
            .perform(waitFor(isEnabled(), waitThreshold))

        val projectAfterCommentIn = getProjectAsXmlString()

        // Undo the comment-in
        onView(withId(R.id.menu_undo)).perform(click())
        onView(withId(R.id.menu_undo))
            .perform(waitFor(isEnabled(), waitThreshold))

        // Undo the comment-out
        onView(withId(R.id.menu_undo)).perform(click())
        onView(withId(R.id.menu_redo))
            .perform(waitFor(isEnabled(), waitThreshold))
        assertEquals(initialProject, getProjectAsXmlString())

        // Redo both
        onView(withId(R.id.menu_redo)).perform(click())
        onView(withId(R.id.menu_undo))
            .perform(waitFor(isEnabled(), waitThreshold))
        onView(withId(R.id.menu_redo)).perform(click())
        onView(withId(R.id.menu_redo))
            .perform(waitFor(not(isEnabled()), waitThreshold))
        assertEquals(projectAfterCommentIn, getProjectAsXmlString())
    }

    @Test
    fun testDeleteBrickUndoRedo() {
        onBrickAtPosition(6).performDeleteBrick()

        assertUndoRedoRoundTrip()
    }

    @Test
    fun testMoveBrickUndoRedo() {
        onBrickAtPosition(6).performClick()
        onView(withText(R.string.brick_context_dialog_move_brick))
            .perform(click())

        // Move the standalone SetXBrick above IfLogicEndBrick, into the else branch.
        moveHoveringBrick(fromPosition = 6, up = true)
        dropHoveringBrick()
        assertUndoRedoRoundTrip()
    }

    @Test
    fun testMoveControlStructureUndoRedo() {
        onBrickAtPosition(1).performClick()
        onView(withText(R.string.brick_context_dialog_move_brick))
            .perform(click())

        // While the if brick hovers its parts are hidden: 0 script, 1 if, 2 standalone SetXBrick.
        moveHoveringBrick(fromPosition = 1, up = false)
        dropHoveringBrick()
        assertUndoRedoRoundTrip()
    }

    /** Undoes the edit just made, checks the initial project is back, then redoes it. */
    private fun assertUndoRedoRoundTrip() {
        onView(withId(R.id.menu_undo))
            .perform(waitFor(isEnabled(), waitThreshold))
        val projectAfterEdit = getProjectAsXmlString()
        assertNotEquals(initialProject, projectAfterEdit)

        onView(withId(R.id.menu_undo)).perform(click())
        onView(withId(R.id.menu_redo))
            .perform(waitFor(isEnabled(), waitThreshold))
        assertEquals(initialProject, getProjectAsXmlString())

        onView(withId(R.id.menu_redo)).perform(click())
        onView(withId(R.id.menu_undo))
            .perform(waitFor(isEnabled(), waitThreshold))
        onView(withId(R.id.menu_redo)).check(matches(not(isEnabled())))
        assertEquals(projectAfterEdit, getProjectAsXmlString())
    }

    @Test
    fun testCancelMoveDoesNotCreateUndoEntry() {
        onBrickAtPosition(6).performClick()
        onView(withText(R.string.brick_context_dialog_move_brick))
            .perform(click())

        // Cancel the move via back-press instead of dropping
        pressBack()

        onView(withId(R.id.menu_undo))
            .check(matches(not(isEnabled())))
    }

    @Test
    fun testDropInOriginalSlotKeepsRedo() {
        makeRedoAvailable()
        onBrickAtPosition(6).performClick()
        onView(withText(R.string.brick_context_dialog_move_brick))
            .perform(click())

        dropHoveringBrick()

        assertOnlyRedoAvailable()
    }

    @Test
    fun testCancelledTouchKeepsScriptAndRedo() {
        makeRedoAvailable()
        onBrickAtPosition(6).performClick()
        onView(withText(R.string.brick_context_dialog_move_brick))
            .perform(click())
        moveHoveringBrick(fromPosition = 6, up = true)

        onBrickListView("cancel the touch") { uiController, listView ->
            val time = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(time, time, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            listView.onTouchEvent(cancel)
            cancel.recycle()
            uiController.loopMainThreadUntilIdle()
        }

        assertOnlyRedoAvailable()
    }

    private fun makeRedoAvailable() {
        onBrickAtPosition(6).performDeleteBrick()
        onView(withId(R.id.menu_undo)).perform(waitFor(isEnabled(), waitThreshold))
        onView(withId(R.id.menu_undo)).perform(click())
        onView(withId(R.id.menu_redo)).perform(waitFor(isEnabled(), waitThreshold))
    }

    private fun assertOnlyRedoAvailable() {
        onView(withId(R.id.menu_redo)).check(matches(isEnabled()))
        onView(withId(R.id.menu_undo)).check(matches(not(isEnabled())))
        assertEquals(initialProject, getProjectAsXmlString())
    }

    private fun onBrickListView(description: String, action: (UiController, BrickListView) -> Unit) {
        onView(allOf(isAssignableFrom(BrickListView::class.java), isDisplayed()))
            .perform(object : ViewAction {
                override fun getConstraints(): Matcher<View> =
                    allOf(isAssignableFrom(BrickListView::class.java), isDisplayed())

                override fun getDescription(): String = description

                override fun perform(uiController: UiController, view: View) =
                    action(uiController, view as BrickListView)
            })
    }

    /**
     * Commits a hovering brick by calling [BrickListView.stopMoving] directly.
     * This is the same production path triggered when the user lifts their finger
     * (ACTION_UP) during a drag-and-drop operation.
     *
     * We use a custom [ViewAction] that finds the [BrickListView] and calls
     * stopMoving() on it, which is safe because Espresso runs ViewActions on the
     * main thread.
     */
    private fun dropHoveringBrick() {
        onView(allOf(isAssignableFrom(BrickListView::class.java), isDisplayed()))
            .perform(object : ViewAction {
                override fun getConstraints(): Matcher<View> =
                    allOf(isAssignableFrom(BrickListView::class.java), isDisplayed())

                override fun getDescription(): String = "call stopMoving() on BrickListView"

                override fun perform(uiController: UiController, view: View) {
                    (view as BrickListView).stopMoving()
                    uiController.loopMainThreadUntilIdle()
                }
            })
    }

    /**
     * Drags the hovering brick at [fromPosition] past its neighbour above or below, through the
     * same touch handling a finger uses.
     */
    private fun moveHoveringBrick(fromPosition: Int, up: Boolean) {
        onView(allOf(isAssignableFrom(BrickListView::class.java), isDisplayed()))
            .perform(object : ViewAction {
                override fun getConstraints(): Matcher<View> =
                    allOf(isAssignableFrom(BrickListView::class.java), isDisplayed())

                override fun getDescription(): String = "move hovering brick ${if (up) "up" else "down"}"

                override fun perform(uiController: UiController, view: View) {
                    val listView = view as BrickListView
                    val hovering = listView.getChildAt(fromPosition - listView.firstVisiblePosition)
                    val neighbour = listView.getChildAt(
                        fromPosition + (if (up) -1 else 1) - listView.firstVisiblePosition
                    )
                    val offsetToCenter = hovering.height / 2f
                    val targetTop = if (up) neighbour.y - 1 else neighbour.y + 1
                    val time = SystemClock.uptimeMillis()
                    val down = MotionEvent.obtain(
                        time, time, MotionEvent.ACTION_DOWN, 0f, hovering.y + offsetToCenter, 0
                    )
                    val move = MotionEvent.obtain(
                        time, time + MOVE_DELAY, MotionEvent.ACTION_MOVE, 0f, targetTop + offsetToCenter, 0
                    )
                    listView.onTouchEvent(down)
                    listView.onTouchEvent(move)
                    down.recycle()
                    move.recycle()
                    uiController.loopMainThreadForAtLeast(SWAP_ANIMATION_WAIT)
                }
            })
    }

    /** Returns the adapter position of the first brick of [brickClass], or -1. */
    private fun findBrickPosition(brickClass: Class<out Brick>): Int {
        var position = -1
        onView(allOf(isAssignableFrom(BrickListView::class.java), isDisplayed()))
            .perform(object : ViewAction {
                override fun getConstraints(): Matcher<View> =
                    allOf(isAssignableFrom(BrickListView::class.java), isDisplayed())

                override fun getDescription(): String = "find position of ${brickClass.simpleName}"

                override fun perform(uiController: UiController, view: View) {
                    val adapter = (view as BrickListView).adapter
                    position = (0 until adapter.count).firstOrNull {
                        brickClass.isInstance(adapter.getItem(it))
                    } ?: -1
                }
            })
        return position
    }

    private fun getProjectAsXmlString(): String =
        XstreamSerializer.getInstance()
            .getXmlAsStringFromProject(ProjectManager.getInstance().currentProject)

    private fun createProject() {
        val script = UiTestUtils.createProjectAndGetStartScript(
            ScriptUndoIntegrationTest::class.java.simpleName
        )

        val ifBrick = IfLogicBeginBrick()
        ifBrick.addBrickToIfBranch(SetXBrick())
        ifBrick.addBrickToElseBranch(SetXBrick())
        script.addBrick(ifBrick)

        script.addBrick(SetXBrick())

        XstreamSerializer.getInstance()
            .saveProject(ProjectManager.getInstance().currentProject)
        initialProject = getProjectAsXmlString()
    }

    companion object {
        private const val MOVE_DELAY = 50L
        private const val SWAP_ANIMATION_WAIT = 500L
    }
}
