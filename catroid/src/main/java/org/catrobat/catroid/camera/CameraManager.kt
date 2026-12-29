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
package org.catrobat.catroid.camera

import android.content.pm.PackageManager
import android.util.Log
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.annotation.UiThread
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.content.CameraDistanceSource
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.isAIFaceNameDetectionSharedPreferenceEnabled
import org.catrobat.catroid.utils.MobileServiceAvailability
import org.catrobat.catroid.utils.ToastUtil
import java.util.EnumMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import org.koin.java.KoinJavaComponent.get

class CameraManager(private val stageActivity: StageActivity, stageView: View?) : LifecycleOwner, CameraDistanceSource {
    enum class Control { PREVIEW, FLASH, LENS }

    enum class Command(val control: Control, val applyTo: (CameraManager) -> Unit) {
        PREVIEW_ON(Control.PREVIEW, CameraManager::startPreview),
        PREVIEW_OFF(Control.PREVIEW, CameraManager::stopPreview),
        FLASH_ON(Control.FLASH, CameraManager::enableFlash),
        FLASH_OFF(Control.FLASH, CameraManager::disableFlash),
        FRONT(Control.LENS, CameraManager::switchToFrontCamera),
        BACK(Control.LENS, CameraManager::switchToBackCamera)
    }

    internal class Operation(private val id: Long, private val command: Command) {
        @UiThread
        fun applyTo(manager: CameraManager) {
            if (command.control == Control.LENS && id <= manager.lastLensRequest) return
            command.applyTo(manager)
            // Scenes share the lens. Flash On can select the rear camera or keep it selected.
            val rearFlash = command == Command.FLASH_ON &&
                manager.currentCameraSelector == CameraSelector.DEFAULT_BACK_CAMERA
            if (command.control == Control.LENS || rearFlash) {
                manager.lastLensRequest = maxOf(manager.lastLensRequest, id)
            }
        }
    }

    // The render thread saves this intent even when CameraX is still applying the previous scene.
    class SceneState {
        var preview = false
        var flash = false
        var detection = false

        private val lastApplied = EnumMap<Control, Long>(Control::class.java)
        private val deferred = mutableMapOf<Long, Command>()
        private var pendingLens: Operation? = null

        // Retries keep the original issue order, including across scene changes.
        internal fun nextRequestId() = requestIds.incrementAndGet()

        // Off and lens choices affect the restore itself. An On brick must wait for its script.
        internal fun defer(id: Long, command: Command) {
            if (command != Command.PREVIEW_ON && command != Command.FLASH_ON) {
                deferred[id] = command
            }
        }

        @Synchronized
        internal fun cancel(id: Long) {
            deferred.remove(id)
        }

        // Called under the scene lock. CameraX runs only after the lock is released.
        @UiThread
        internal fun prepare(id: Long, command: Command): Operation? {
            if (id <= lastApplied.getOrDefault(command.control, 0L)) return null
            lastApplied[command.control] = id
            when (command.control) {
                Control.PREVIEW -> preview = command == Command.PREVIEW_ON
                Control.FLASH -> flash = command == Command.FLASH_ON
                // Switching now would rebind the outgoing preview or torch before its cleanup.
                Control.LENS -> if (isRestoring) pendingLens = Operation(id, command)
            }
            return if (isRestoring) null else Operation(id, command)
        }

        @UiThread
        internal fun prepareRestore(): Operation? {
            for ((id, command) in deferred) {
                prepare(id, command)
            }
            deferred.clear()
            return pendingLens.also { pendingLens = null }
        }

        // Several returns to the same run can be queued. Only the latest can release its scripts.
        internal val pendingRestore = AtomicReference<Any?>()
        fun beginRestore(): Any = Any().also(pendingRestore::set)

        val isRestoring: Boolean
            get() = pendingRestore.get() != null
    }

    private val distance = stageView?.let { CameraDistance(stageActivity.mainExecutor) }
    private val cameraProvider = ProcessCameraProvider.getInstance(stageActivity).get()
    private val lifecycle = LifecycleRegistry(this)
    // Formula reads on the render thread must not query the UI lifecycle or wait for a camera bind.
    @Volatile
    private var isDestroyed = false
    private var stagePaused = false
    val previewView = PreviewView(stageActivity).apply {
        if (stageView != null && distance != null) trackGeometry(stageView, distance::setGeometry)
        visibility = View.INVISIBLE
    }

    private val previewUseCase = distance?.preview ?: Preview.Builder().build()
    private val analysisUseCase = ImageAnalysis.Builder().build()

    private var currentCamera: Camera? = null
    private var lastLensRequest = 0L
    private val defaultCameraSelector: CameraSelector
    @Volatile
    private var currentCameraSelector: CameraSelector

    val hasFrontCamera = cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
    val hasBackCamera = cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
    val hasFlash = stageActivity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)

    // A scene can leave and return before even its first UI cleanup has run.
    private val pendingSceneExits = AtomicInteger()

    private val canActivateCamera: Boolean
        get() = !isDestroyed && !stagePaused && pendingSceneExits.get() == 0

    @Volatile
    private var previewOwner: SceneState? = null

    val previewVisible: Boolean
        get() {
            if (pendingSceneExits.get() != 0) return false
            val owner = previewOwner ?: return false
            return owner === StageActivity.stageListener?.sceneRun
        }

    @Volatile
    var detectionOn = false
        private set

    @Volatile
    var flashOn = false
        private set

    companion object {
        private val TAG = CameraManager::class.java.simpleName
        private val requestIds = AtomicLong()
        private val detectionResources = setOf(
            Brick.FACE_DETECTION, Brick.FACE_NAME_DETECTION, Brick.OBJECT_DETECTION,
            Brick.POSE_DETECTION, Brick.TEXT_DETECTION
        )
    }

    init {
        if (hasFrontCamera || hasBackCamera) {
            stageActivity.addContentView(
                previewView,
                FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            )
        }

        defaultCameraSelector = if (hasFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        currentCameraSelector = defaultCameraSelector
        lifecycle.currentState = Lifecycle.State.CREATED
    }

    val isCameraFacingFront: Boolean
        get() = currentCameraSelector == CameraSelector.DEFAULT_FRONT_CAMERA

    val isCameraActive: Boolean
        get() {
            if (pendingSceneExits.get() != 0) return false
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return false
            val previewInUse = previewVisible || flashOn
            return (previewInUse && cameraProvider.isBound(previewUseCase)) || cameraProvider.isBound(analysisUseCase)
        }

    override fun distanceAt(x: Double, y: Double): Double {
        val stage = StageActivity.stageListener?.cameraStage
        if (!previewVisible || stage == null) return DistanceReadings.UNKNOWN
        return distance?.distanceAt(stage, x, y) ?: DistanceReadings.UNKNOWN
    }

    fun reset() {
        leaveScene()
        runOnUiThreadIfAlive { switchToDefaultCamera() }
    }

    @Synchronized
    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        previewOwner = null
        flashOn = false
        detectionOn = false
        currentCamera = null
        distance?.bind(null)
        previewView.clearGeometry()
        previewView.visibility = View.INVISIBLE
        lifecycle.currentState = Lifecycle.State.DESTROYED
        analysisExecutor.shutdown()
    }

    // Scene changes run on the render thread. Activity callbacks already run on the UI thread.
    private fun runOnUiThreadIfAlive(operation: () -> Unit) = stageActivity.runOnUiThread {
        if (!isDestroyed) operation()
    }

    fun leaveScene() {
        pendingSceneExits.incrementAndGet()
        stageActivity.runOnUiThread {
            try {
                if (isDestroyed) return@runOnUiThread
                disableFlash()
                stopPreview()
                pause()
                if (detectionOn && cameraProvider.isBound(analysisUseCase)) {
                    cameraProvider.unbind(analysisUseCase)
                    currentCamera = null
                }
            } finally {
                pendingSceneExits.decrementAndGet()
            }
        }
    }

    // Detectors are initialized once for the project, but only scenes using them need the camera.
    fun startScene(state: SceneState, scene: Scene) {
        if (!detectionOn) return
        val resources = Brick.ResourcesSet()
        scene.spriteList.forEach { it.addRequiredResources(resources) }
        state.detection = resources.any { it in detectionResources }
        if (state.detection) continueScene(state)
    }

    fun continueScene(state: SceneState, restore: Any = state.beginRestore()) {
        // Order a restored flashlight before any new bricks from the returning scene.
        val restoreId = state.nextRequestId()
        stageActivity.runOnUiThread {
            try {
                val lens = synchronized(state) {
                    if (state.pendingRestore.get() !== restore || state !== StageActivity.stageListener?.sceneRun) {
                        return@runOnUiThread
                    }
                    state.prepareRestore()
                }
                restoreScene(state, lens, restoreId)
            } finally {
                state.pendingRestore.compareAndSet(restore, null)
            }
        }
    }

    @UiThread
    private fun restoreScene(state: SceneState, lens: Operation?, restoreId: Long) {
        if (isDestroyed) return
        // Flash On may need to switch away from the chosen lens to one with a torch.
        lens?.applyTo(this)
        if (state.detection && !bindUseCase(analysisUseCase)) return
        if (state.preview) startPreview()
        if (state.flash) Operation(restoreId, Command.FLASH_ON).applyTo(this)
        if (state.preview || state.flash || state.detection) resume()
    }

    // A queued scene resume must never undo a pause from the activity or the stage menu.
    @UiThread
    fun onStagePause() {
        stagePaused = true
        pause()
    }

    @UiThread
    fun onStageResume() {
        stagePaused = false
        resume()
    }

    fun pause() = runOnUiThreadIfAlive {
        distance?.bind(null)
        lifecycle.currentState = Lifecycle.State.CREATED
    }

    fun resume() = runOnUiThreadIfAlive {
        if (activateCamera(Lifecycle.State.RESUMED) && previewOwner != null) distance?.bind(currentCamera)
    }

    @UiThread
    private fun activateCamera(state: Lifecycle.State): Boolean {
        if (!canActivateCamera) return false
        lifecycle.currentState = state
        // Lifecycle observers run synchronously. The render thread can leave during ON_START.
        if (!canActivateCamera) {
            pause()
            return false
        }
        applyTorch()
        return true
    }

    @UiThread
    @Synchronized
    fun switchToFrontCamera() {
        if (hasFrontCamera) {
            switchCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        }
    }

    @UiThread
    @Synchronized
    fun switchToBackCamera() {
        if (hasBackCamera) {
            switchCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        }
    }

    private fun switchToDefaultCamera() = switchCamera(defaultCameraSelector)

    private fun switchCamera(cameraSelector: CameraSelector): Boolean {
        if (!isDestroyed && currentCameraSelector != cameraSelector) {
            distance?.bind(null)
            previewView.clearGeometry()
            currentCameraSelector = cameraSelector
            currentCamera = null
            val analysisBound = cameraProvider.isBound(analysisUseCase)
            cameraProvider.unbind(previewUseCase, analysisUseCase)
            if (previewOwner != null || flashOn) bindPreview()
            if (analysisBound) bindUseCase(analysisUseCase)
            return true
        }
        return false
    }

    @UiThread
    @Synchronized
    fun startPreview() {
        if (!isDestroyed && previewOwner == null) {
            previewOwner = StageActivity.stageListener?.sceneRun ?: return
            previewView.visibility = View.VISIBLE
            if (cameraProvider.isBound(previewUseCase).not()) {
                bindPreview()
            } else if (canActivateCamera) {
                distance?.bind(currentCamera)
            }
        }
    }

    @UiThread
    @Synchronized
    fun stopPreview() {
        if (previewOwner != null) {
            previewOwner = null
            if (flashOn.not()) {
                unbindPreview()
            } else {
                distance?.bind(null)
            }
            previewView.visibility = View.INVISIBLE
        }
    }

    @Synchronized
    fun enableFlash() {
        if (!isDestroyed && !flashOn) {
            flashOn = true
            updateFlash()
        }
    }

    @Synchronized
    fun disableFlash() {
        if (flashOn) {
            flashOn = false
            updateFlash()
        }
    }

    private fun needsBackCameraForFlash() =
        hasBackCamera && isCameraFacingFront && currentCamera?.cameraInfo?.hasFlashUnit() != true

    private fun updateFlash() = runOnUiThreadIfAlive {
        if (flashOn && needsBackCameraForFlash()) {
            // The switch binds the preview and applies the torch request itself.
            switchToBackCamera()
            return@runOnUiThreadIfAlive
        }
        if (flashOn && !cameraProvider.isBound(previewUseCase)) {
            bindPreview()
        } else {
            if (!stagePaused) applyTorch()
            if (!flashOn && previewOwner == null) unbindPreview()
        }
    }

    private fun applyTorch() {
        val control = currentCamera?.cameraControl ?: return
        // Cleanup must still be able to turn off the outgoing scene's torch.
        if (!flashOn || canActivateCamera) control.enableTorch(flashOn)
    }

    fun canStartDetection() = !detectionOn && !isDestroyed

    @Synchronized
    fun startDetection(): Boolean {
        if (canStartDetection()) {
            configureDetector()
            detectionOn = true
            StageActivity.stageListener?.let {
                val projectManager = get<ProjectManager>(ProjectManager::class.java)
                startScene(it.sceneRun, projectManager.currentlyPlayingScene)
            }
        }
        return detectionOn
    }

    private fun bindPreview() {
        if (!bindUseCase(previewUseCase)) return
        previewView.clearGeometry()
        previewUseCase.setSurfaceProvider(previewView.createSurfaceProvider())
        if (previewOwner != null && canActivateCamera) distance?.bind(currentCamera)
    }

    @UiThread
    private fun unbindPreview() {
        distance?.bind(null)
        previewView.clearGeometry()
        cameraProvider.unbind(previewUseCase)
        if (cameraProvider.isBound(analysisUseCase).not()) {
            currentCamera = null
        }
    }

    /** One analysis thread per camera manager, reused on every bind, ended in [destroy]. */
    private val analysisExecutor: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

    @UiThread
    private fun configureDetector() {
        val mobileServiceAvailability = get(MobileServiceAvailability::class.java)
        // Face names need no mobile services, unlike the ML Kit and Huawei detectors.
        val faceNames = isAIFaceNameDetectionSharedPreferenceEnabled(stageActivity)
        when {
            mobileServiceAvailability.isGmsAvailable(stageActivity) -> {
                CatdroidImageAnalyzer.setActiveDetectorsWithContext(this.stageActivity.context)
                analysisUseCase.setAnalyzer(analysisExecutor, CatdroidImageAnalyzer)
            }
            mobileServiceAvailability.isHmsAvailable(stageActivity) -> analysisUseCase.setAnalyzer(
                analysisExecutor,
                if (faceNames) FaceNameFirstAnalyzer(FaceTextPoseDetectorHuawei) else FaceTextPoseDetectorHuawei
            )
            faceNames -> analysisUseCase.setAnalyzer(analysisExecutor, FaceNameFirstAnalyzer(null))
        }
    }

    @UiThread
    private fun bindUseCase(useCase: UseCase): Boolean {
        // A previous use case in the same lens switch may already have failed.
        if (isDestroyed || pendingSceneExits.get() != 0) return false
        if (cameraProvider.isBound(useCase)) {
            cameraProvider.unbind(useCase)
        }
        return try {
            // CameraX can activate a STARTED owner inside bindToLifecycle. Bind inactive,
            // then check again because the render thread can leave the scene during the bind.
            lifecycle.currentState = Lifecycle.State.CREATED
            currentCamera = cameraProvider.bindToLifecycle(
                this,
                currentCameraSelector,
                useCase
            )
            activateCamera(Lifecycle.State.STARTED)
            !isDestroyed && pendingSceneExits.get() == 0
        } catch (exception: IllegalStateException) {
            Log.e(TAG, "Could not bind use case.", exception)
            handleError()
            false
        } catch (exception: IllegalArgumentException) {
            Log.e(TAG, "No suitable camera found.", exception)
            handleError()
            false
        }
    }

    private fun handleError() {
        ToastUtil.showError(stageActivity, stageActivity.getString(R.string.camera_error_generic))
        destroy()
    }

    override fun getLifecycle() = lifecycle
}
