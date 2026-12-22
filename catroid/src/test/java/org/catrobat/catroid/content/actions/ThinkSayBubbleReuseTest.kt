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

package org.catrobat.catroid.content.actions

import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.stage.ShowBubbleActor
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageListener
import org.catrobat.catroid.utils.ShowTextUtils.AndroidStringProvider
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ThinkSayBubbleReuseTest {

    private var savedStageListener: StageListener? = null
    private lateinit var stageListener: StageListener
    private lateinit var sprite: Sprite
    private lateinit var stringProvider: AndroidStringProvider

    @Before
    fun setUp() {
        savedStageListener = StageActivity.stageListener
        stageListener = mock(StageListener::class.java)
        StageActivity.stageListener = stageListener
        sprite = Sprite("testSprite")
        stringProvider = mock(AndroidStringProvider::class.java)
    }

    @After
    fun tearDown() {
        StageActivity.stageListener = savedStageListener
    }

    @Test
    fun skipsRecreatingBubbleWhenAttachedVisibleTextAndTypeAreUnchanged() {
        val existingBubble = mockMatchingBubble("Hello", Constants.SAY_BRICK, attached = true, visible = true)
        `when`(stageListener.getBubbleActorForSprite(sprite)).thenReturn(existingBubble)

        val action = createAction("Hello", Constants.SAY_BRICK)
        action.act(1f)

        verify(stageListener, never()).removeBubbleActorForSprite(sprite)
        verify(stageListener, never()).setBubbleActorForSprite(any(), any())
    }

    @Test
    fun recreatesBubbleWhenMatchingBubbleIsDetached() {
        val existingBubble = mockMatchingBubble("Hello", Constants.SAY_BRICK, attached = false, visible = true)
        `when`(stageListener.getBubbleActorForSprite(sprite)).thenReturn(existingBubble)

        val newBubble = mock(ShowBubbleActor::class.java)
        val action = spy(createAction("Hello", Constants.SAY_BRICK))
        doReturn(newBubble).`when`(action).createBubbleActorForText("Hello")

        action.act(1f)

        verify(stageListener).removeBubbleActorForSprite(sprite)
        verify(stageListener).setBubbleActorForSprite(sprite, newBubble)
    }

    @Test
    fun recreatesBubbleWhenMatchingBubbleIsHidden() {
        val existingBubble = mockMatchingBubble("Hello", Constants.SAY_BRICK, attached = true, visible = false)
        `when`(stageListener.getBubbleActorForSprite(sprite)).thenReturn(existingBubble)

        val newBubble = mock(ShowBubbleActor::class.java)
        val action = spy(createAction("Hello", Constants.SAY_BRICK))
        doReturn(newBubble).`when`(action).createBubbleActorForText("Hello")

        action.act(1f)

        verify(stageListener).removeBubbleActorForSprite(sprite)
        verify(stageListener).setBubbleActorForSprite(sprite, newBubble)
    }

    @Test
    fun recreatesBubbleWhenTextChanges() {
        val existingBubble = mockMatchingBubble("Hello", Constants.SAY_BRICK, attached = true, visible = true)
        `when`(stageListener.getBubbleActorForSprite(sprite)).thenReturn(existingBubble)

        val newBubble = mock(ShowBubbleActor::class.java)
        val action = spy(createAction("World", Constants.SAY_BRICK))
        doReturn(newBubble).`when`(action).createBubbleActorForText("World")

        action.act(1f)

        verify(stageListener).removeBubbleActorForSprite(sprite)
        verify(stageListener).setBubbleActorForSprite(sprite, newBubble)
    }

    @Test
    fun recreatesBubbleWhenTypeChanges() {
        val existingBubble = mockMatchingBubble("Hello", Constants.SAY_BRICK, attached = true, visible = true)
        `when`(stageListener.getBubbleActorForSprite(sprite)).thenReturn(existingBubble)

        val newBubble = mock(ShowBubbleActor::class.java)
        val action = spy(createAction("Hello", Constants.THINK_BRICK))
        doReturn(newBubble).`when`(action).createBubbleActorForText("Hello")

        action.act(1f)

        verify(stageListener).removeBubbleActorForSprite(sprite)
        verify(stageListener).setBubbleActorForSprite(sprite, newBubble)
    }

    private fun mockMatchingBubble(
        text: String,
        type: Int,
        attached: Boolean,
        visible: Boolean
    ): ShowBubbleActor = mock(ShowBubbleActor::class.java).apply {
        `when`(this.text).thenReturn(text)
        `when`(this.type).thenReturn(type)
        `when`(hasStage()).thenReturn(attached)
        `when`(isVisible).thenReturn(visible)
    }

    private fun createAction(text: String, type: Int): ThinkSayBubbleAction =
        ThinkSayBubbleAction().apply {
            setAndroidStringProvider(stringProvider)
            setScope(Scope(null, sprite, SequenceAction()))
            setText(Formula(FormulaElement(FormulaElement.ElementType.STRING, text, null)))
            setType(type)
        }
}
