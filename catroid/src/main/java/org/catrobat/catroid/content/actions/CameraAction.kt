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

import androidx.annotation.UiThread
import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.stage.StageActivity
import java.util.concurrent.atomic.AtomicReference

/**
 * While resizing the stage, Android's UI thread can be waiting for the current frame.
 * Yield the script until the UI task has run so the render thread can finish that frame.
 */
abstract class CameraAction : AsynchronousAction() {
    private class Request {
        private val sceneRun = StageActivity.stageListener?.sceneRun

        @Volatile
        var deferred = false

        fun belongsToCurrentScene() = sceneRun === StageActivity.stageListener?.sceneRun
    }

    private val pending = AtomicReference<Request?>()

    override fun act(delta: Float): Boolean {
        // Only a continued scene ticks its suspended actions again. A fresh start gets a new run.
        val request = pending.get()
        if (request?.deferred == true && request.belongsToCurrentScene()) {
            restart()
        }
        return super.act(delta)
    }

    override fun initialize() {
        val stage = StageActivity.activeStageActivity?.get() ?: return
        // A restarted script can reuse this action before the previous task runs.
        val request = Request()
        pending.set(request)
        stage.runOnUiThread {
            try {
                if (pending.get() !== request || !stage.isCurrentStage()) return@runOnUiThread
                if (!request.belongsToCurrentScene()) {
                    request.deferred = true
                    return@runOnUiThread
                }
                StageActivity.getActiveCameraManager()?.let { updateCamera(it) }
            } finally {
                if (!request.deferred) pending.compareAndSet(request, null)
            }
        }
    }

    private fun StageActivity.isCurrentStage(): Boolean =
        this === StageActivity.activeStageActivity?.get() && !isFinishing && !isDestroyed

    @UiThread
    protected abstract fun updateCamera(cameraManager: CameraManager)

    override fun isFinished(): Boolean = pending.get() == null

    override fun restart() {
        pending.set(null)
        super.restart()
    }
}
