/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2027 The Catrobat Team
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
package org.catrobat.catroid.test.ui.recyclerview.dialog

import android.content.DialogInterface
import android.os.Build
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import io.mockk.every
import io.mockk.mockk
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.SetXBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.merge.ImportProjectHelper
import org.catrobat.catroid.ui.recyclerview.dialog.NewSpriteDialogFragment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class NewSpriteDialogImportTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var scene: Scene
    private lateinit var formula: Formula

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).apply {
            get().setTheme(R.style.Catroid)
        }.setup().get()

        formula = Formula(FormulaElement(FormulaElement.ElementType.COLLISION_FORMULA, WALL, null))
        val player = Sprite("Player").apply {
            addScript(StartScript().apply { addBrick(SetXBrick(formula)) })
        }
        val project = Project().apply { name = "Project" }
        scene = Scene("Scene", project)
        project.addScene(scene)
        listOf(Sprite("Background"), Sprite(WALL), player).forEach(scene::addSprite)
        ProjectManager.getInstance().currentProject = project
        ProjectManager.getInstance().setCurrentlyEditedScene(scene)
    }

    @After
    fun tearDown() {
        ProjectManager.getInstance().currentProject = null
        ProjectManager.getInstance().resetProjectManager()
    }

    @Test
    fun `importing an object with a used name keeps the formulas of the existing object`() {
        importObject(Sprite(WALL), "$WALL (1)")

        assertEquals(listOf("Background", WALL, "Player", "$WALL (1)"), scene.spriteList.map { it.name })
        assertTrue(FORMULA_LOST_ITS_OBJECT, formula.containsSpriteInCollision(WALL))
    }

    @Test
    fun `importing an object under another name keeps the formulas of the existing object`() {
        importObject(Sprite(WALL), "Brick")

        assertEquals(listOf("Background", WALL, "Player", "Brick"), scene.spriteList.map { it.name })
        assertTrue(FORMULA_LOST_ITS_OBJECT, formula.containsSpriteInCollision(WALL))
    }

    private fun importObject(importedSprite: Sprite, suggestedName: String) {
        val helper = mockk<ImportProjectHelper> {
            every { addObjectDataToNewSprite(null) } returns importedSprite
        }
        NewSpriteDialogFragment(false, suggestedName, "", null, null, Fragment(), true, helper)
            .show(activity.supportFragmentManager, NewSpriteDialogFragment.TAG)
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        requireNotNull(dialog.findViewById<SwitchCompat>(R.id.place_visually_sprite_switch)).isChecked = false
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private companion object {
        const val WALL = "Wall"
        const val FORMULA_LOST_ITS_OBJECT = "the formula of the existing object no longer names it"
    }
}
