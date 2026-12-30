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

import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.stage.StageActivity
import java.util.concurrent.atomic.AtomicReference

/**
 * While resizing the stage, Android's UI thread can be waiting for the current frame.
 * Yield the script until the UI task has run so the render thread can finish that frame.
 */
abstract class CameraAction : AsynchronousAction() {
    protected abstract val command: CameraManager.Command

    private class Request(val sceneRun: CameraManager.SceneState, val operation: CameraManager.Operation) {
        @Volatile
        var deferred = false

        fun belongsToCurrentScene() = sceneRun === StageActivity.stageListener?.sceneRun
    }

    private val pending = AtomicReference<Request?>()
    // A restore can still own this operation after the UI callback has finished.
    private var issuedOperation: CameraManager.Operation? = null

    override fun act(delta: Float): Boolean {
        // Only a continued scene ticks its suspended actions again. A fresh start gets a new run.
        val request = pending.get()
        if (request?.deferred == true && request.belongsToCurrentScene()) {
            // Use a new callback token so the previous callback's cleanup cannot clear this retry.
            post(Request(request.sceneRun, request.operation))
        }
        return super.act(delta)
    }

    override fun initialize() {
        val scene = StageActivity.stageListener?.sceneRun ?: return
        val operation = CameraManager.Operation(scene.nextRequestId(), command)
        issuedOperation = operation
        post(Request(scene, operation))
    }

    private fun post(request: Request) {
        val stage = StageActivity.activeStageActivity?.get()
        if (stage == null) {
            pending.set(null)
            return
        }
        pending.set(request)
        stage.runOnUiThread {
            try {
                val manager = StageActivity.getActiveCameraManager() ?: return@runOnUiThread
                if (!stage.isCurrentStage()) return@runOnUiThread
                val operation = synchronized(request.sceneRun) {
                    if (pending.get() !== request) return@runOnUiThread
                    if (!request.belongsToCurrentScene()) {
                        request.sceneRun.defer(request.operation)
                        request.deferred = true
                        return@runOnUiThread
                    }
                    request.sceneRun.prepare(request.operation)
                }
                operation?.applyTo(manager, request.sceneRun)
            } finally {
                if (!request.deferred) pending.compareAndSet(request, null)
            }
        }
    }

    private fun StageActivity.isCurrentStage(): Boolean =
        this === StageActivity.activeStageActivity?.get() && !isFinishing && !isDestroyed

    override fun isFinished(): Boolean =
        pending.get() == null && StageActivity.stageListener?.sceneRun?.isRestoring != true

    override fun restart() {
        issuedOperation?.cancelled = true
        issuedOperation = null
        pending.getAndSet(null)?.let { it.sceneRun.cancel(it.operation) }
        super.restart()
    }
}
