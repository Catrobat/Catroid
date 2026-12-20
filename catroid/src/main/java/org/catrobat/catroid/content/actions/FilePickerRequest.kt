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

import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageActivity.IntentListener

/**
 * The system file picker that a file brick opens on Android 10 and later. The brick's action
 * asks the stage once to open the picker and then waits, as an ask brick waits for its answer,
 * until the picker has answered with a file or a cancel. Without the wait, the next bricks run
 * while the picker is still open and do not see the file.
 */
class FilePickerRequest(private val listener: IntentListener) {
    private var requested = false

    @Volatile
    private var answered = false

    /**
     * Asks the stage to open the picker on the first call.
     *
     * @return true once the picker has answered, or at once if there is no stage to open it
     */
    fun isAnswered(): Boolean {
        if (!requested) {
            requested = true
            val handler = StageActivity.messageHandler
            if (handler == null) {
                answered = true
            } else {
                handler.obtainMessage(StageActivity.REGISTER_INTENT, arrayListOf(listener))
                    .sendToTarget()
            }
        }
        return answered
    }

    /** The picker has answered; called from [IntentListener.onIntentResult]. */
    fun onAnswered() {
        answered = true
    }

    /** The brick runs again, for example in a loop, and opens the picker again. */
    fun reset() {
        requested = false
        answered = false
    }
}
