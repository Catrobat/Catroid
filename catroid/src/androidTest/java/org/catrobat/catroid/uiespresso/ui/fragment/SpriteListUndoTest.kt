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

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.openActionBarOverflowOrOptionsMenu
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.common.SoundInfo
import org.catrobat.catroid.content.GroupItemSprite
import org.catrobat.catroid.content.GroupSprite
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.io.ResourceImporter
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.ui.ProjectActivity
import org.catrobat.catroid.uiespresso.ui.fragment.rvutils.RecyclerViewInteractionWrapper.onRecyclerView
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.hamcrest.Matchers.allOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject
import java.io.File

@RunWith(AndroidJUnit4::class)
class SpriteListUndoTest {
    private val projectManager: ProjectManager by inject(ProjectManager::class.java)
    private val waitThreshold = 5000L

    @get:Rule
    val activityRule = FragmentActivityTestRule(
        ProjectActivity::class.java,
        ProjectActivity.EXTRA_FRAGMENT_POSITION,
        ProjectActivity.FRAGMENT_SPRITES
    )

    @Before
    fun setUp() {
        createProject()
        activityRule.launchActivity()
    }

    @After
    fun tearDown() {
        TestUtils.deleteProjects(SpriteListUndoTest::class.java.simpleName)
    }

    @Test
    fun undoRenameRestoresSpriteAndHidesUndoAction() {
        onView(withId(R.id.menu_undo)).check(doesNotExist())
        UiTestUtils.openSpriteActionMenu(SPRITE_NAME, isGroupSprite = false)
        onView(withText(R.string.rename)).perform(click())
        onView(withText(R.string.rename_sprite_dialog)).inRoot(isDialog())
            .check(matches(isDisplayed()))
        onView(allOf(withText(SPRITE_NAME), isDisplayed(), isAssignableFrom(EditText::class.java)))
            .perform(replaceText(RENAMED_SPRITE_NAME))
        closeSoftKeyboard()
        onView(allOf(withId(android.R.id.button1), withText(R.string.ok))).perform(click())

        onView(withText(RENAMED_SPRITE_NAME)).check(matches(isDisplayed()))
        onView(withId(R.id.menu_undo)).check(matches(isDisplayed())).perform(click())

        waitForSpriteListText(SPRITE_NAME)
        onView(withText(RENAMED_SPRITE_NAME)).check(doesNotExist())
        onView(withId(R.id.menu_undo)).check(doesNotExist())
    }

    @Test
    fun undoRenameRestoresGroupName() {
        renameSprite(GROUP_NAME, RENAMED_GROUP_NAME, isGroupSprite = true)

        onView(withId(R.id.menu_undo)).check(matches(isDisplayed())).perform(click())

        waitForSpriteListText(GROUP_NAME)
        onView(withText(RENAMED_GROUP_NAME)).check(doesNotExist())
        onView(withId(R.id.menu_undo)).check(doesNotExist())
    }

    @Test
    fun undoCopyRemovesCopiedSpriteAndIsAvailableOnlyOnce() {
        openActionBarOverflowOrOptionsMenu(InstrumentationRegistry.getInstrumentation().targetContext)
        onView(withText(R.string.copy)).perform(click())
        onRecyclerView().atPosition(1).performCheckItemClick()
        onView(withId(R.id.confirm)).perform(click())

        onView(withId(R.id.menu_undo)).check(matches(isDisplayed())).perform(click())

        waitForSpriteListText(COPIED_SPRITE_NAME, shouldExist = false)
        onView(withText(COPIED_SPRITE_NAME)).check(doesNotExist())
        onView(withId(R.id.menu_undo)).check(doesNotExist())
    }

    @Test
    fun undoDeleteRestoresGroupSprite() {
        val sceneBeforeDelete = projectManager.currentProject.defaultScene
        sceneBeforeDelete.addSprite(GroupItemSprite(GROUP_MEMBER_NAME))
        assertTrue(sceneBeforeDelete.getSprite(GROUP_MEMBER_NAME) is GroupItemSprite)

        UiTestUtils.openSpriteActionMenu(GROUP_NAME, isGroupSprite = true)
        onView(withText(R.string.delete)).perform(click())
        onView(withText(GROUP_NAME)).check(doesNotExist())
        val ungroupedMember = sceneBeforeDelete.getSprite(GROUP_MEMBER_NAME)
        assertNotNull(ungroupedMember)
        assertFalse(ungroupedMember is GroupItemSprite)

        onView(withId(R.id.menu_undo)).check(matches(isDisplayed())).perform(click())

        waitForSpriteListText(GROUP_NAME)
        val restoredScene = projectManager.currentProject.defaultScene
        assertTrue(restoredScene.getSprite(GROUP_NAME) is GroupSprite)
        assertTrue(restoredScene.getSprite(GROUP_MEMBER_NAME) is GroupItemSprite)
        onView(withId(R.id.menu_undo)).check(doesNotExist())
    }

    @Test
    fun undoDeleteRestoresRegularSprite() {
        UiTestUtils.openSpriteActionMenu(SPRITE_NAME, isGroupSprite = false)
        onView(withText(R.string.delete)).perform(click())
        onView(withText(SPRITE_NAME)).check(doesNotExist())

        onView(withId(R.id.menu_undo)).check(matches(isDisplayed())).perform(click())

        waitForSpriteListText(SPRITE_NAME)
        onView(withId(R.id.menu_undo)).check(doesNotExist())
    }

    @Test
    fun undoRestoresOnlyMostRecentChange() {
        renameSprite(SPRITE_NAME, INTERMEDIATE_SPRITE_NAME, isGroupSprite = false)
        renameSprite(INTERMEDIATE_SPRITE_NAME, LATEST_SPRITE_NAME, isGroupSprite = false)

        onView(withId(R.id.menu_undo)).check(matches(isDisplayed())).perform(click())

        waitForSpriteListText(INTERMEDIATE_SPRITE_NAME)
        onView(withText(LATEST_SPRITE_NAME)).check(doesNotExist())
        onView(withId(R.id.menu_undo)).check(doesNotExist())
    }

    @Test
    fun undoRestoresDeletedSpriteLookAndSoundFiles() {
        val scene = projectManager.currentProject.defaultScene
        val sprite = scene.getSprite(SPRITE_NAME)
        val imageDirectory = File(scene.directory, Constants.IMAGE_DIRECTORY_NAME).apply {
            mkdirs()
        }
        val soundDirectory = File(scene.directory, Constants.SOUND_DIRECTORY_NAME).apply {
            mkdirs()
        }
        val imageFile = ResourceImporter.createImageFileFromResourcesInDirectory(
            InstrumentationRegistry.getInstrumentation().context.resources,
            org.catrobat.catroid.test.R.raw.red_image,
            imageDirectory,
            "undo_image.png",
            1.0
        )
        val soundFile = ResourceImporter.createSoundFileFromResourcesInDirectory(
            InstrumentationRegistry.getInstrumentation().context.resources,
            org.catrobat.catroid.test.R.raw.longsound,
            soundDirectory,
            "undo_sound.mp3"
        )
        sprite.lookList.add(LookData("undo_image", imageFile))
        sprite.soundList.add(SoundInfo("undo_sound", soundFile))

        UiTestUtils.openSpriteActionMenu(SPRITE_NAME, isGroupSprite = false)
        onView(withText(R.string.delete)).perform(click())
        assertFalse(imageFile.exists())
        assertFalse(soundFile.exists())

        onView(withId(R.id.menu_undo)).check(matches(isDisplayed())).perform(click())

        waitForSpriteListText(SPRITE_NAME)
        assertTrue(imageFile.exists())
        assertTrue(soundFile.exists())
    }

    @Test
    fun spriteListUndoIsNotAvailableInScriptView() {
        renameSprite(SPRITE_NAME, RENAMED_SPRITE_NAME, isGroupSprite = false)
        onView(withId(R.id.menu_undo)).check(matches(isDisplayed()))

        onView(withText(RENAMED_SPRITE_NAME)).perform(click())

        onView(withId(R.id.menu_undo)).check(doesNotExist())
        pressBack()
    }

    private fun createProject() {
        val project = Project(
            ApplicationProvider.getApplicationContext(),
            SpriteListUndoTest::class.java.simpleName
        )
        project.defaultScene.addSprite(Sprite(SPRITE_NAME))
        project.defaultScene.addSprite(GroupSprite(GROUP_NAME))
        projectManager.currentProject = project
        projectManager.currentlyEditedScene = project.defaultScene
    }

    private fun renameSprite(oldName: String, newName: String, isGroupSprite: Boolean) {
        UiTestUtils.openSpriteActionMenu(oldName, isGroupSprite)
        onView(withText(R.string.rename)).perform(click())
        onView(allOf(withText(oldName), isDisplayed(), isAssignableFrom(EditText::class.java)))
            .perform(replaceText(newName))
        closeSoftKeyboard()
        onView(allOf(withId(android.R.id.button1), withText(R.string.ok))).perform(click())
        onView(withText(newName)).check(matches(isDisplayed()))
    }

    private fun waitForSpriteListText(expectedText: String, shouldExist: Boolean = true) {
        onView(withId(R.id.recycler_view)).perform(object : ViewAction {
            override fun getConstraints() = isAssignableFrom(RecyclerView::class.java)

            override fun getDescription() =
                "wait for sprite list text '$expectedText' to ${if (shouldExist) "appear" else "disappear"}"

            override fun perform(uiController: UiController, view: View) {
                val timeoutAt = System.currentTimeMillis() + waitThreshold
                while (System.currentTimeMillis() < timeoutAt) {
                    uiController.loopMainThreadUntilIdle()
                    if (view.containsText(expectedText) == shouldExist) {
                        return
                    }
                    uiController.loopMainThreadForAtLeast(100)
                }
                throw AssertionError(
                    "Sprite list text '$expectedText' did not ${if (shouldExist) "appear" else "disappear"} in time"
                )
            }
        })
    }

    private fun View.containsText(expectedText: String): Boolean {
        if (this is TextView && text.toString() == expectedText) {
            return true
        }
        if (this is ViewGroup) {
            for (index in 0 until childCount) {
                if (getChildAt(index).containsText(expectedText)) {
                    return true
                }
            }
        }
        return false
    }

    companion object {
        private const val SPRITE_NAME = "spriteForUndo"
        private const val RENAMED_SPRITE_NAME = "renamedSpriteForUndo"
        private const val INTERMEDIATE_SPRITE_NAME = "intermediateSpriteForUndo"
        private const val LATEST_SPRITE_NAME = "latestSpriteForUndo"
        private const val RENAMED_GROUP_NAME = "renamedGroupForUndo"
        private const val COPIED_SPRITE_NAME = "spriteForUndo (1)"
        private const val GROUP_NAME = "groupForUndo"
        private const val GROUP_MEMBER_NAME = "groupMemberForUndo"
    }
}
