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

package org.catrobat.catroid.test.robolectric.formulaeditor

import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.SetXBrick
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.fragment.FormulaEditorFragment
import org.catrobat.catroid.ui.recyclerview.fragment.CategoryListFragment
import org.catrobat.catroid.ui.recyclerview.fragment.DataListFragment
import org.catrobat.catroid.ui.recyclerview.fragment.ScriptFragment
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * Recreating the script editor (for example after a dark mode or font size change) while a list
 * opened from the formula editor keyboard covers the formula editor crashed in
 * FormulaEditorFragment.onHiddenChanged().
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class FormulaEditorActivityRecreationTest(
    @Suppress("unused") private val name: String,
    private val keyboardButtonId: Int,
    private val listFragmentTag: String
) {
    private lateinit var activityController: ActivityController<SpriteActivity>

    @Before
    fun setUp() {
        activityController = Robolectric.buildActivity(SpriteActivity::class.java)
        val activity = activityController.get()
        val brick = SetXBrick()
        createProject(activity, brick)
        activityController.create().start().resume().visible()
        brick.onClick(brick.getView(activity).findViewById<TextView>(R.id.brick_set_x_edit_text))
        idleMainLooper()
    }

    @After
    fun tearDown() {
        projectManagers().forEach { projectManager ->
            projectManager.resetProjectManager()
            projectManager.currentProject = null
        }
    }

    @Test
    fun recreatingTheActivityWithAListOverTheFormulaEditorShowsTheScripts() {
        tapKeyboardButton(keyboardButtonId)
        val fragmentManager = activityController.get().supportFragmentManager
        assertNotNull(fragmentManager.findFragmentByTag(listFragmentTag))
        assertTrue(formulaEditorFragment()?.isHidden ?: false)

        activityController.recreate()
        idleMainLooper()

        val recreatedActivity = activityController.get()
        assertFalse(recreatedActivity.isFinishing)
        assertNull(recreatedActivity.supportFragmentManager.findFragmentByTag(listFragmentTag))
        assertNull(formulaEditorFragment())
        assertTrue(
            recreatedActivity.supportFragmentManager
                .findFragmentById(R.id.fragment_container) is ScriptFragment
        )
    }

    private fun formulaEditorFragment(): FormulaEditorFragment? =
        activityController.get().supportFragmentManager
            .findFragmentByTag(FormulaEditorFragment.FORMULA_EDITOR_FRAGMENT_TAG) as FormulaEditorFragment?

    private fun tapKeyboardButton(buttonId: Int) {
        val button = activityController.get().findViewById<View>(buttonId)
        button.dispatchTouchEvent(motionEvent(MotionEvent.ACTION_DOWN))
        button.dispatchTouchEvent(motionEvent(MotionEvent.ACTION_UP))
        idleMainLooper()
    }

    private fun motionEvent(action: Int): MotionEvent {
        val now = SystemClock.uptimeMillis()
        return MotionEvent.obtain(now, now, action, 0f, 0f, 0)
    }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()

    private fun createProject(activity: SpriteActivity, brick: SetXBrick) {
        val project = Project(activity, javaClass.simpleName)
        val sprite = Sprite("testSprite")
        val script = StartScript()
        script.addBrick(brick)
        sprite.addScript(script)
        project.defaultScene.addSprite(sprite)
        projectManagers().forEach { projectManager ->
            projectManager.currentProject = project
            projectManager.currentSprite = sprite
            projectManager.currentlyEditedScene = project.defaultScene
        }
    }

    /** The category lists use the injected project manager, other code the static one. */
    private fun projectManagers(): List<ProjectManager> = listOfNotNull(
        ProjectManager.getInstance(),
        KoinJavaComponent.get(ProjectManager::class.java)
    ).distinct()

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun parameters(): List<Array<Any>> = listOf(
            arrayOf("functions", R.id.formula_editor_keyboard_function, CategoryListFragment.FUNCTION_TAG),
            arrayOf("logic", R.id.formula_editor_keyboard_logic, CategoryListFragment.LOGIC_TAG),
            arrayOf("object", R.id.formula_editor_keyboard_object, CategoryListFragment.OBJECT_TAG),
            arrayOf("device", R.id.formula_editor_keyboard_sensors, CategoryListFragment.SENSOR_TAG),
            arrayOf("data", R.id.formula_editor_keyboard_data, DataListFragment.TAG)
        )
    }
}
