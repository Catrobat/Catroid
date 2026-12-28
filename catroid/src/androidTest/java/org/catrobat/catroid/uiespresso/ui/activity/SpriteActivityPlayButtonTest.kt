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
package org.catrobat.catroid.uiespresso.ui.activity

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.test.espresso.intent.Intents.intended
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.VerificationModes.times
import androidx.test.espresso.intent.matcher.IntentMatchers.hasComponent
import androidx.test.espresso.intent.rule.IntentsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.catrobat.catroid.R
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SpriteActivityPlayButtonTest {
    @get:Rule
    val activityRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_SCRIPTS
    )

    @get:Rule
    val intentsRule = IntentsRule()

    @Before
    fun setUp() {
        UiTestUtils.createProjectAndGetStartScript("SpriteActivityPlayButtonTest")
        activityRule.launchActivity()
        intending(hasComponent(StageActivity::class.java.name))
            .respondWith(Instrumentation.ActivityResult(Activity.RESULT_CANCELED, Intent()))
    }

    @Test
    fun playLaunchesStageFromScripts() {
        checkPlayWithBackStackDepth(0)
    }

    @Test
    fun playClearsSingleEntryAndLaunchesStage() {
        checkPlayWithBackStackDepth(1)
    }

    @Test
    fun playClearsNestedEntriesAndLaunchesStage() {
        checkPlayWithBackStackDepth(2)
    }

    @Test
    fun playClearsPendingReplacementAndLaunchesStage() {
        checkPlayWithBackStackDepth(1) {
            popBackStack()
            addEntry()
        }
    }

    @Test
    fun playClearsPendingAdditionToEmptyStack() {
        checkPlayWithBackStackDepth(0) { addEntry() }
    }

    @Test
    fun playAfterStateSavedKeepsStackAndDoesNotLaunchStage() {
        activityRule.runOnUiThread {
            val activity = activityRule.activity
            val manager = activity.supportFragmentManager
            manager.addEntry()
            manager.executePendingTransactions()
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(activity, Bundle())
            assertTrue(manager.isStateSaved)

            activity.requireViewById<View>(R.id.button_play).performClick()

            assertEquals(1, manager.backStackEntryCount)
        }
        intended(hasComponent(StageActivity::class.java.name), times(0))
    }

    private fun checkPlayWithBackStackDepth(depth: Int, beforeClick: FragmentManager.() -> Unit = {}) {
        activityRule.runOnUiThread {
            val activity = activityRule.activity
            val manager = activity.supportFragmentManager
            repeat(depth) { manager.addEntry() }
            manager.executePendingTransactions()
            assertEquals(depth, manager.backStackEntryCount)
            manager.beforeClick()

            activity.requireViewById<View>(R.id.button_play).performClick()

            // Check before the main looper can process any deferred pops.
            assertEquals(0, manager.backStackEntryCount)
            manager.executePendingTransactions()
            assertEquals(0, manager.backStackEntryCount)
        }
        intended(hasComponent(StageActivity::class.java.name))
    }

    private fun FragmentManager.addEntry() {
        beginTransaction().add(Fragment(), null).addToBackStack(null).commit()
    }
}
