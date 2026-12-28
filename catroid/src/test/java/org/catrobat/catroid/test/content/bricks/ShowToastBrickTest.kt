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

package org.catrobat.catroid.test.content.bricks

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.content.ActionFactory
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.actions.ScriptSequenceAction
import org.catrobat.catroid.content.actions.ShowToastAction
import org.catrobat.catroid.content.bricks.Brick.BrickField
import org.catrobat.catroid.content.bricks.ShowToastBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.FormulaElement.ElementType
import org.catrobat.catroid.formulaeditor.Functions
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.io.XstreamSerializer
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.startsWith
import org.hamcrest.MatcherAssert.assertThat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ShowToastBrickTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val xstream get() = XstreamSerializer.getInstance().xstream
    private val createdDirs = mutableListOf<File>()

    @After
    fun tearDown() {
        ProjectManager.getInstance().resetProjectManager()
        createdDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun `the message is edited in the brick's message field`() {
        val brick = ShowToastBrick()

        assertEquals(R.id.brick_show_toast_edit_text, brick.brickFieldToTextViewIdMap[BrickField.MESSAGE])
        assertEquals(BrickField.MESSAGE, brick.getBrickFieldFromTextViewId(R.id.brick_show_toast_edit_text))
        assertEquals(BrickField.MESSAGE, brick.defaultBrickField)
    }

    @Test
    fun `the message field expects text`() {
        assertTrue(BrickField.isExpectingStringValue(BrickField.MESSAGE))
    }

    @Test
    fun `the text constructor stores the text as the message`() {
        val message = ShowToastBrick("Hello World!").getFormulaWithBrickField(BrickField.MESSAGE)

        assertEquals(ElementType.STRING, message.root.elementType)
        assertEquals("Hello World!", message.root.value)
    }

    @Test
    fun `the formula constructor stores the formula as the message`() {
        val formula = Formula(42)

        val brick = ShowToastBrick(formula)

        assertSame(formula, brick.getFormulaWithBrickField(BrickField.MESSAGE))
    }

    @Test
    fun `the brick adds a show toast action with its message`() {
        val formula = Formula("Hello")
        val sequence = ActionFactory.createScriptSequenceAction(StartScript()) as ScriptSequenceAction

        ShowToastBrick(formula).addActionToSequence(Sprite("sprite"), sequence)

        val action = sequence.actions.single() as ShowToastAction
        assertSame(formula, action.message)
    }

    @Test
    fun `the brick is saved with the brick alias and its message formula`() {
        val xml = xstream.toXML(ShowToastBrick("Hello"))

        assertThat(xml, startsWith("<brick type=\"ShowToastBrick\">"))
        assertThat(xml, containsString("<formula category=\"MESSAGE\">"))
        assertThat(xml, containsString("<value>Hello</value>"))
    }

    @Test
    fun `a saved and loaded project keeps the message formula`() {
        val project = Project(context, "ShowToastBrickRoundTrip")
        project.directory = File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, project.name)
            .apply { mkdirs() }
            .also { createdDirs += it }
        project.addUserVariable(UserVariable("score"))
        val sprite = Sprite("sprite")
        project.defaultScene.addSprite(sprite)
        val script = StartScript()
        sprite.addScript(script)
        script.addBrick(ShowToastBrick(Formula(joinOfTextAndVariable("Score: ", "score"))))
        assertTrue(XstreamSerializer.getInstance().saveProject(project))

        val loaded = XstreamSerializer.getInstance().loadProject(project.directory, context)

        val loadedSprite = loaded.defaultScene.getSprite("sprite")
        val loadedBrick = loadedSprite.scriptList.single().brickList.single() as ShowToastBrick
        val message = loadedBrick.getFormulaWithBrickField(BrickField.MESSAGE)
        assertEquals(Functions.JOIN.name, message.root.value)
        // A project file keeps the names of its variables, not their values.
        loaded.getUserVariable("score").value = 3
        ProjectManager.getInstance().currentProject = loaded
        assertEquals("Score: 3", message.interpretString(Scope(loaded, loadedSprite, null)))
    }

    private fun joinOfTextAndVariable(text: String, variableName: String) = FormulaElement(
        ElementType.FUNCTION, Functions.JOIN.name, null,
        FormulaElement(ElementType.STRING, text, null),
        FormulaElement(ElementType.USER_VARIABLE, variableName, null)
    )
}
