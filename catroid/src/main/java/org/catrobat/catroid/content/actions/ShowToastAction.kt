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
import java.util.concurrent.atomic.AtomicReference

class ShowToastAction : Action() {
    var scope: Scope? = null
    var message: Formula? = null

    override fun act(delta: Float): Boolean {
        val text = try {
            message?.interpretString(scope).orEmpty()
        } catch (_: InterpretationException) {
            ""
        }

        showSoon(text)
        return true
    }

    /** libGDX keeps a removed action for reuse. The project must not stay in memory with it. */
    override fun reset() {
        super.reset()
        scope = null
        message = null
    }

    companion object {
        private val uiHandler = Handler(Looper.getMainLooper())

        /** The newest message that has no toast yet. The render thread sets it, the main thread takes it. */
        private val waitingMessage = AtomicReference<String?>()
        private var currentToast: Toast? = null

        /** Scripts can send many messages before the main thread shows one. Only the newest gets a toast. */
        private fun showSoon(message: String) {
            if (waitingMessage.getAndSet(message) == null) {
                uiHandler.post { showWaitingMessage() }
            }
        }

        private fun showWaitingMessage() {
            val message = waitingMessage.getAndSet(null) ?: return
            currentToast?.cancel()
            currentToast = Toast.makeText(CatroidApplication.getAppContext(), message, Toast.LENGTH_SHORT)
                .also { toast -> toast.show() }
        }

        /**
         * Hides the message that is shown and drops the message that still waits to be shown.
         * Runs on the main thread when the stage pauses.
         */
        @JvmStatic
        fun cancelToasts() {
            waitingMessage.set(null)
            currentToast?.cancel()
            currentToast = null
        }
    }
}
