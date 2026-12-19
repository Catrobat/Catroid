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

package org.catrobat.catroid.test.content.actions

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.ActionFactory
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.actions.ScriptSequenceAction
import org.catrobat.catroid.content.actions.ShowToastAction
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.FormulaElement.ElementType
import org.catrobat.catroid.formulaeditor.Functions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
class ShowToastActionTest {

    private lateinit var sprite: Sprite

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val project = Project(context, "ShowToastActionTest")
        sprite = Sprite("sprite")
        project.defaultScene.addSprite(sprite)
        ProjectManager.getInstance().currentProject = project
        ProjectManager.getInstance().currentSprite = sprite
    }

    @After
    fun tearDown() {
        ProjectManager.getInstance().resetProjectManager()
    }

    @Test
    fun `act shows the message and finishes at once`() {
        val finished = actionFor(Formula("Hello")).act(0f)
        idleMainLooper()

        assertTrue("The brick does not wait for the toast", finished)
        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals("Hello", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `the message formula is interpreted as text`() {
        val join = FormulaElement(
            ElementType.FUNCTION, Functions.JOIN.name, null,
            FormulaElement(ElementType.STRING, "Score: ", null),
            FormulaElement(ElementType.NUMBER, "3", null)
        )

        actionFor(Formula(join)).act(0f)
        idleMainLooper()

        assertEquals("Score: 3", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a formula that cannot be interpreted shows an empty message`() {
        val squareRootOfMinusOne = FormulaElement(
            ElementType.FUNCTION, Functions.SQRT.name, null,
            FormulaElement(ElementType.NUMBER, "-1", null), null
        )

        val finished = actionFor(Formula(squareRootOfMinusOne)).act(0f)
        idleMainLooper()

        assertTrue(finished)
        assertEquals("", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a new message replaces the toast that is still shown`() {
        actionFor(Formula("first")).act(0f)
        idleMainLooper()
        val firstToast = ShadowToast.getLatestToast()

        actionFor(Formula("second")).act(0f)
        idleMainLooper()

        assertTrue("No backlog of toasts builds up", shadowOf(firstToast).isCancelled)
        assertEquals("second", ShadowToast.getTextOfLatestToast())
        assertFalse(shadowOf(ShadowToast.getLatestToast()).isCancelled)
    }

    private fun actionFor(message: Formula): ShowToastAction {
        val sequence = ActionFactory.createScriptSequenceAction(StartScript()) as ScriptSequenceAction
        return sprite.actionFactory.createShowToastAction(sprite, sequence, message) as ShowToastAction
    }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()
}
