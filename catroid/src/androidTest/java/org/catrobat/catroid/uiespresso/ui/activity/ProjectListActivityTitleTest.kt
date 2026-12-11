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

import android.os.SystemClock
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.testsuites.annotations.Cat.AppUi
import org.catrobat.catroid.testsuites.annotations.Level.Smoke
import org.catrobat.catroid.ui.ProjectListActivity
import org.catrobat.catroid.uiespresso.ui.fragment.rvutils.RecyclerViewInteractionWrapper.onRecyclerView
import org.catrobat.catroid.uiespresso.util.rules.BaseActivityTestRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject

@Category(AppUi::class, Smoke::class)
@RunWith(AndroidJUnit4::class)
class ProjectListActivityTitleTest {

    private val projectManager: ProjectManager by inject(ProjectManager::class.java)

    @get:Rule
    var activityTestRule = BaseActivityTestRule(ProjectListActivity::class.java, false, false)

    @Before
    fun setUp() {
        activityTestRule.deleteAllProjects()
        createProject()
        activityTestRule.launchActivity(null)
    }

    @After
    fun tearDown() {
        activityTestRule.deleteAllProjects()
    }

    @Test
    fun titleIsRestoredAfterLeavingProjectOptions() {
        assertTitle(R.string.project_list_title)

        waitUntilProjectIsListed()
        onRecyclerView().atPosition(0).onChildView(R.id.settings_button).perform(click())
        onView(withText(R.string.project_options)).perform(click())
        onView(withId(R.id.project_options_layout)).check(matches(isDisplayed()))
        assertTitle(R.string.project_options)

        closeSoftKeyboard()
        pressBack()

        waitUntilProjectIsListed()
        onRecyclerView().atPosition(0).onChildView(R.id.title_view)
            .check(matches(withText(PROJECT_NAME)))
        assertTitle(R.string.project_list_title)
    }

    private fun assertTitle(titleId: Int) {
        getInstrumentation().waitForIdleSync()
        val activity = activityTestRule.activity
        assertEquals(activity.getString(titleId), activity.supportActionBar?.title?.toString())
    }

    private fun waitUntilProjectIsListed() {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MILLIS
        while (!isProjectListed()) {
            assertTrue("The project list did not load", SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(POLL_INTERVAL_MILLIS)
        }
    }

    private fun isProjectListed(): Boolean {
        var itemCount = 0
        getInstrumentation().runOnMainSync {
            val recyclerView =
                activityTestRule.activity.findViewById<RecyclerView>(R.id.recycler_view)
            itemCount = recyclerView?.adapter?.itemCount ?: 0
        }
        return itemCount > 0
    }

    private fun createProject() {
        val project = Project(getApplicationContext(), PROJECT_NAME)
        project.defaultScene.addSprite(Sprite("sprite"))
        projectManager.currentProject = project
        projectManager.currentlyEditedScene = project.defaultScene
        XstreamSerializer.getInstance().saveProject(project)
    }

    companion object {
        private const val PROJECT_NAME = "titleTestProject"
        private const val TIMEOUT_MILLIS = 10_000L
        private const val POLL_INTERVAL_MILLIS = 50L
    }
}
