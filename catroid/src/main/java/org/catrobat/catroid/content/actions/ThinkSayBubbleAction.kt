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

import android.util.Log
import com.badlogic.gdx.scenes.scene2d.actions.TemporalAction
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.InterpretationException
import org.catrobat.catroid.stage.ShowBubbleActor
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.utils.ShowTextUtils.AndroidStringProvider

open class ThinkSayBubbleAction : TemporalAction() {
    var androidStringProvider: AndroidStringProvider? = null
    var scope: Scope? = null
    var text: Formula? = null
    var type: Int = 0

    override fun update(delta: Float) {
        val sprite = scope?.sprite ?: return
        val textToDisplay = try {
            text?.getUserFriendlyString(androidStringProvider, scope) ?: if (text == null) "" else null
        } catch (e: InterpretationException) {
            Log.d(TAG, "Failed to create Bubble Actor", e)
            return
        }

        val existingBubbleActor = StageActivity.stageListener.getBubbleActorForSprite(sprite)
        if (!textToDisplay.isNullOrEmpty() &&
            existingBubbleActor != null &&
            existingBubbleActor.hasStage() &&
            existingBubbleActor.isVisible &&
            existingBubbleActor.type == type &&
            textToDisplay == existingBubbleActor.text
        ) {
            return
        }

        val showBubbleActor = try {
            if (textToDisplay == null) {
                createBubbleActor(androidStringProvider)
            } else {
                createBubbleActorForText(textToDisplay)
            }
        } catch (e: InterpretationException) {
            Log.d(TAG, "Failed to create Bubble Actor", e)
            return
        }

        if (existingBubbleActor != null) {
            StageActivity.stageListener.removeBubbleActorForSprite(sprite)
        }
        if (showBubbleActor != null) {
            StageActivity.stageListener.setBubbleActorForSprite(sprite, showBubbleActor)
        }
    }

    @Throws(InterpretationException::class)
    open fun createBubbleActor(stringProvider: AndroidStringProvider?): ShowBubbleActor? {
        val textToDisplay = text?.getUserFriendlyString(stringProvider, scope) ?: if (text == null) "" else null
        return createBubbleActorForText(textToDisplay)
    }

    open fun createBubbleActorForText(textToDisplay: String?): ShowBubbleActor? {
        val sprite = scope?.sprite ?: return null
        if (textToDisplay.isNullOrEmpty()) {
            return null
        }
        return ShowBubbleActor(textToDisplay, sprite, type)
    }

    companion object {
        private val TAG = ThinkSayBubbleAction::class.java.simpleName
    }
}
