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

import android.content.Intent
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageActivity.IntentListener

/**
 * The system file picker that a file brick opens on Android 10 and later. The brick's action
 * asks the stage once to open the picker and then waits, as an ask brick waits for its answer,
 * until the picker has answered with a file or a cancel. Without the wait, the next bricks run
 * while the picker is still open and do not see the file.
 *
 * Each request registers its own listener with the stage, which passes the answer on to the
 * action, and keeps its own answered state. When the brick runs again before its picker has
 * answered, the earlier picker's answer is ignored, so it neither ends the new wait nor
 * overwrites the brick's variable. An answer that the stage is already handling when the brick
 * runs again counts as given before the restart: it can still reach the action, but only marks
 * its own request answered, so the restarted brick waits for its own picker.
 */
class FilePickerRequest(private val action: IntentListener) {
    @Volatile
    private var request: Request? = null

    /**
     * Asks the stage to open the picker on the first call.
     *
     * @return true once the picker has answered, or at once if there is no stage to open it
     */
    fun isAnswered(): Boolean {
        val current = request ?: Request().also {
            request = it
            it.open()
        }
        return current.answered
    }

    /** The brick runs again, for example in a loop, and opens the picker again. */
    fun reset() {
        request = null
    }

    private inner class Request : IntentListener {
        @Volatile
        var answered = false

        fun open() {
            val handler = StageActivity.messageHandler
            if (handler == null) {
                answered = true
            } else {
                handler.obtainMessage(StageActivity.REGISTER_INTENT, arrayListOf(this))
                    .sendToTarget()
            }
        }

        override fun getTargetIntent(): Intent = action.targetIntent

        override fun onIntentResult(resultCode: Int, data: Intent?) {
            if (request !== this) {
                return
            }
            action.onIntentResult(resultCode, data)
            answered = true
        }
    }
}
