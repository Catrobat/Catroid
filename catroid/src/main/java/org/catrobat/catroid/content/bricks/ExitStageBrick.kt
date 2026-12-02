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

package org.catrobat.catroid.content.bricks

import org.catrobat.catroid.R
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.WhenStageExitedScript
import org.catrobat.catroid.content.actions.ScriptSequenceAction

/**
 * The brick "Finish stage", a real exit of the stage that first lets the "When stage is exited"
 * scripts run. Inside such a catch script it finishes the stage at once, see
 * [org.catrobat.catroid.stage.StageExitController].
 */
class ExitStageBrick : BrickBaseType() {

    override fun getViewResource(): Int = R.layout.brick_exit_stage

    override fun addActionToSequence(sprite: Sprite, sequence: ScriptSequenceAction) {
        val insideCatchScript = sequence.script is WhenStageExitedScript
        sequence.addAction(sprite.actionFactory.createFinishStageAction(true, insideCatchScript))
    }

    companion object {
        private const val serialVersionUID = 1L
    }
}
