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

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.badlogic.gdx.scenes.scene2d.Action
import org.catrobat.catroid.CatroidApplication
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.InterpretationException

class ShowToastAction : Action() {
    lateinit var scope: Scope
    lateinit var toast: Formula

    override fun act(delta: Float): Boolean {
        val message = try {
            toast.interpretString(scope) ?: ""
        } catch (_: InterpretationException) {
            ""
        }

        uiHandler.post {
            currentToast?.cancel()

            val newToast = Toast.makeText(CatroidApplication.getAppContext(), message, Toast.LENGTH_SHORT)
            newToast.show()
            currentToast = newToast
        }

        return true
    }

    companion object {
        private val uiHandler = Handler(Looper.getMainLooper())
        private var currentToast: Toast? = null

        /**
         * Hides the message that is shown and drops the messages that still wait to be shown.
         * Runs on the main thread when the stage is left.
         */
        @JvmStatic
        fun cancelToasts() {
            uiHandler.removeCallbacksAndMessages(null)
            currentToast?.cancel()
            currentToast = null
        }
    }
}
