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

import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction
import com.badlogic.gdx.utils.Pool
import com.badlogic.gdx.utils.Pools
import com.badlogic.gdx.utils.ReflectionPool
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.content.ActionFactory
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.actions.ScriptSequenceAction
import org.catrobat.catroid.content.actions.WebRequestAction
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.Brick.BrickField
import org.catrobat.catroid.content.bricks.WebRequestWithHeadersBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.FormulaElement.ElementType
import org.catrobat.catroid.formulaeditor.Operators
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageListener
import org.catrobat.catroid.web.WebConnectionHolder
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.startsWith
import org.hamcrest.MatcherAssert.assertThat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WebRequestWithHeadersBrickTest {

    companion object {
        private const val URL = "https://icanhazdadjoke.com/"
        private const val HEADERS = "Accept:application/json"
    }

    @After
    fun tearDown() {
        Pools.set(WebRequestAction::class.java, ReflectionPool(WebRequestAction::class.java))
        StageActivity.stageListener = null
    }

    @Test
    fun headersThatCannotBeInterpretedAreABadRequestAndNothingIsSent() {
        val webConnectionHolder = mock(WebConnectionHolder::class.java)
        StageActivity.stageListener = mock(StageListener::class.java)
        StageActivity.stageListener.webConnectionHolder = webConnectionHolder
        val answer = UserVariable("answer")
        val action = WebRequestAction()
        action.scope = Scope(Project(), Sprite("sprite"), SequenceAction())
        action.formula = Formula(URL)
        action.headersFormula = Formula(
            FormulaElement(
                ElementType.OPERATOR, Operators.DIVIDE.name, null,
                FormulaElement(ElementType.NUMBER, "0", null),
                FormulaElement(ElementType.NUMBER, "0", null)
            )
        )
        action.userVariable = answer
        action.grantPermission()

        assertTrue(action.act(0f))
        assertEquals(Constants.ERROR_BAD_REQUEST.toString(), answer.value)
        verifyNoInteractions(webConnectionHolder)
    }

    @Test
    fun theUrlAndTheHeadersHaveTheirOwnFields() {
        val brick = WebRequestWithHeadersBrick()

        assertEquals(
            R.id.brick_web_request_with_headers_url_edit_text,
            brick.brickFieldToTextViewIdMap[BrickField.WEB_REQUEST]
        )
        assertEquals(
            R.id.brick_web_request_with_headers_headers_edit_text,
            brick.brickFieldToTextViewIdMap[BrickField.WEB_REQUEST_HEADERS]
        )
    }

    @Test
    fun theTextConstructorStoresTheUrlAndTheHeadersAsText() {
        val brick = WebRequestWithHeadersBrick(URL, HEADERS)

        val url = brick.getFormulaWithBrickField(BrickField.WEB_REQUEST)
        val headers = brick.getFormulaWithBrickField(BrickField.WEB_REQUEST_HEADERS)
        assertEquals(ElementType.STRING, url.root.elementType)
        assertEquals(URL, url.root.value)
        assertEquals(ElementType.STRING, headers.root.elementType)
        assertEquals(HEADERS, headers.root.value)
    }

    @Test
    fun theDefaultHeadersSendTheCatrobatUserAgentAndAcceptJson() {
        assertEquals(
            "User-Agent:${Constants.USER_AGENT}\nAccept:application/json",
            WebRequestWithHeadersBrick.DEFAULT_HEADERS
        )
    }

    @Test
    fun theBrickNeedsANetworkConnection() {
        val resources = Brick.ResourcesSet()

        WebRequestWithHeadersBrick(URL, HEADERS).addRequiredResources(resources)

        assertTrue(resources.contains(Brick.NETWORK_CONNECTION))
    }

    @Test
    fun theBrickAddsAWebRequestActionWithItsUrlHeadersAndVariable() {
        val brick = WebRequestWithHeadersBrick(URL, HEADERS)
        val variable = UserVariable("answer")
        brick.userVariable = variable
        val sequence = ActionFactory.createScriptSequenceAction(StartScript()) as ScriptSequenceAction

        brick.addActionToSequence(Sprite("sprite"), sequence)

        val action = sequence.actions.single() as WebRequestAction
        assertSame(brick.getFormulaWithBrickField(BrickField.WEB_REQUEST), action.formula)
        assertSame(brick.getFormulaWithBrickField(BrickField.WEB_REQUEST_HEADERS), action.headersFormula)
        assertSame(variable, action.userVariable)
    }

    @Test
    fun theActionInterpretsTheHeadersFormula() {
        val action = WebRequestAction()
        action.scope = Scope(Project(), Sprite("sprite"), null)
        action.headersFormula = Formula(
            FormulaElement(
                ElementType.FUNCTION, "JOIN", null,
                FormulaElement(ElementType.STRING, "Accept:", null),
                FormulaElement(ElementType.STRING, "text/plain", null)
            )
        )

        assertEquals("Accept:text/plain", action.interpretHeaders())
    }

    @Test
    fun theActionOfTheBasicBrickSendsNoHeaders() {
        val action = WebRequestAction()
        action.scope = Scope(Project(), Sprite("sprite"), null)

        assertEquals("", action.interpretHeaders())
    }

    @Test
    fun aReusedActionOfTheBasicBrickSendsNoHeaders() {
        val usedAction = WebRequestAction()
        usedAction.headersFormula = Formula(HEADERS)
        Pools.set(WebRequestAction::class.java, object : Pool<WebRequestAction>() {
            override fun newObject() = usedAction
        })

        val action = ActionFactory().createWebRequestAction(
            Sprite("sprite"), null, Formula(URL), UserVariable("answer")
        ) as WebRequestAction

        assertSame(usedAction, action)
        assertNull(action.headersFormula)
    }

    @Test
    fun theBrickIsSavedWithItsAliasAndBothFormulas() {
        val xml = XstreamSerializer.getInstance().xstream.toXML(WebRequestWithHeadersBrick(URL, HEADERS))

        assertThat(xml, startsWith("<brick type=\"WebRequestWithHeadersBrick\">"))
        assertThat(xml, containsString("<formula category=\"WEB_REQUEST\">"))
        assertThat(xml, containsString("<formula category=\"WEB_REQUEST_HEADERS\">"))
    }
}
