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

    enum class Command(val control: Control) {
        PREVIEW_ON(Control.PREVIEW), PREVIEW_OFF(Control.PREVIEW),
        FLASH_ON(Control.FLASH), FLASH_OFF(Control.FLASH),
        FRONT(Control.LENS), BACK(Control.LENS)
    }

    internal class Operation(val id: Long, val command: Command) {
        @Volatile
        var cancelled = false
        var applied = false
            private set

        @UiThread
        fun applyTo(manager: CameraManager, scene: SceneState) {
            if (command.control == Control.LENS && (cancelled || id <= manager.lastLensRequest)) return
            when (command) {
                Command.PREVIEW_ON -> manager.startPreview()
                Command.PREVIEW_OFF -> manager.stopPreview()
                Command.FLASH_ON -> return manager.enableFlash(scene.flashCandidates(this))
                Command.FLASH_OFF -> manager.disableFlash()
                Command.FRONT -> manager.switchToFrontCamera()
                Command.BACK -> manager.switchToBackCamera()
            }
            markApplied(manager)
        }

        fun markApplied(manager: CameraManager) {
            applied = true
            // Scenes share the lens. Flash On can select the rear camera or keep it selected.
            val rearFlash = command == Command.FLASH_ON &&
                manager.currentCameraSelector == CameraSelector.DEFAULT_BACK_CAMERA
            if (command.control == Control.LENS || rearFlash) {
                manager.lastLensRequest = maxOf(manager.lastLensRequest, id)
            }
        }
    }

    internal data class RestoreRequests(val lens: Operation?, val flash: List<Operation>)

    // The render thread saves this intent even when CameraX is still applying the previous scene.
    class SceneState {
        var preview = false

        // Until the torch is applied, each script can still cancel its own Flash On during a bind.
        private val flashRequests = mutableListOf<Operation>()
        private val savedFlash get() = flashRequests.any { it.applied }
        val flash get() = savedFlash || flashRequests.any { !it.cancelled }

        @Volatile
        var detection = false

        private val lastApplied = EnumMap<Control, Long>(Control::class.java)
        private val deferred = mutableSetOf<Operation>()

        // Retries keep the original issue order, including across scene changes.
        internal fun nextRequestId() = requestIds.incrementAndGet()

        // Off and lens choices affect the restore itself. An On brick must wait for its script.
        internal fun defer(operation: Operation) {
            if (operation.command != Command.PREVIEW_ON && operation.command != Command.FLASH_ON) {
                deferred.add(operation)
            }
        }

        @Synchronized
        internal fun cancel(operation: Operation) {
            deferred.remove(operation)
        }

        // Called under the scene lock. CameraX runs only after the lock is released.
        @UiThread
        internal fun prepare(operation: Operation): Operation? {
            if (isRestoring) {
                // A restart can cancel this command without erasing another script's earlier request.
                deferred.add(operation)
                return null
            }
            return if (commit(operation)) operation else null
        }

        private fun commit(operation: Operation): Boolean {
            val command = operation.command
            if (operation.cancelled || operation.id <= lastApplied.getOrDefault(command.control, 0L)) return false
            lastApplied[command.control] = operation.id
            when (command.control) {
                Control.PREVIEW -> preview = command == Command.PREVIEW_ON
                Control.FLASH -> rememberFlash(operation)
                Control.LENS -> Unit
            }
            return true
        }

        private fun rememberFlash(operation: Operation) {
            if (operation.command == Command.FLASH_OFF) {
                flashRequests.clear()
            } else if (!savedFlash) {
                flashRequests.removeAll { it.cancelled }
                flashRequests.add(operation)
            }
        }

        // A failed bind can leave another script's earlier Flash On waiting for a camera.
        internal fun flashCandidates(request: Operation): List<Operation> =
            if (savedFlash) listOf(request) + flashRequests.asReversed() else flashRequests.asReversed()

        @UiThread
        internal fun prepareRestore(restoreId: Long): RestoreRequests {
            var lens: Operation? = null
            for (operation in deferred) {
                if (commit(operation) && operation.command.control == Control.LENS) lens = operation
            }
            deferred.clear()
            // Only an uninterrupted torch gets the priority of this return. Otherwise prefer
            // the latest surviving request, preserving its order relative to lens choices.
            val torch = if (savedFlash) listOf(Operation(restoreId, Command.FLASH_ON)) else flashRequests.asReversed()
            return RestoreRequests(lens, torch)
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
    @Volatile
    private var stagePaused = false
    val previewView = PreviewView(stageActivity).apply {
        if (stageView != null && distance != null) trackGeometry(stageView, distance::setGeometry)
        visibility = View.INVISIBLE
    }

    private val previewUseCase = distance?.preview ?: Preview.Builder().build()
    private val analysisUseCase = ImageAnalysis.Builder().build()
    private var detector: ImageAnalysis.Analyzer? = null
    @Volatile
    private var analysisSession: Any? = null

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
    private var activeCameraUpdates = 0

    private val canBindCamera: Boolean
        get() = !isDestroyed && pendingSceneExits.get() == 0

    private val canActivateCamera: Boolean
        get() = canBindCamera && !stagePaused

    @Volatile
    private var previewOwner: SceneState? = null

    private val needsPreviewBinding: Boolean
        get() = previewOwner != null || flashOn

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
        pendingSceneExits.incrementAndGet()
        finishSceneExit()
        runOnUiThreadIfAlive { switchToDefaultCamera() }
    }

    @Synchronized
    fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        previewOwner = null
        flashOn = false
        detectionOn = false
        analysisSession = null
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

    // Reserve the exit before publishing a new scene. Never wait for CameraX on the render thread.
    fun tryBeginSceneExit(): Boolean = synchronized(pendingSceneExits) {
        if (activeCameraUpdates != 0) return false
        pendingSceneExits.incrementAndGet()
        true
    }

    fun finishSceneExit() {
        stageActivity.runOnUiThread {
            try {
                if (isDestroyed) return@runOnUiThread
                disableFlash()
                stopPreview()
                pause()
                unbindAnalysis()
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
                val requests = synchronized(state) {
                    if (state.pendingRestore.get() !== restore || state !== StageActivity.stageListener?.sceneRun) {
                        return@runOnUiThread
                    }
                    state.prepareRestore(restoreId)
                }
                restoreScene(state, requests)
            } finally {
                state.pendingRestore.compareAndSet(restore, null)
            }
        }
    }

    @UiThread
    private fun restoreScene(state: SceneState, requests: RestoreRequests) {
        if (!canBindCamera) return
        requests.lens?.applyTo(this, state)
        val controlsReady = restoreControls(state, requests.flash)
        val analysisReady = !state.detection || bindAnalysis(reportError = false)
        if ((!controlsReady || !analysisReady) && canBindCamera) {
            // As for a direct preview failure, keep the manager only if analysis still needs it.
            if (!controlsReady && !state.detection) destroy()
            showCameraError()
        }
        if (needsPreviewBinding || state.detection) resume()
    }

    @UiThread
    private fun restoreControls(state: SceneState, requests: List<Operation>): Boolean {
        val flash = state.flash
        if (!state.preview && !flash) return true
        if (flash && needsBackCameraForFlash()) switchToBackCamera()

        // Both controls share one preview. If the second request recovers the binding,
        // restore the picture as well. Add optional analysis only after the controls are ready.
        val bound = cameraProvider.isBound(previewUseCase) || bindPreview {
            state.preview && flash && bindUseCase(previewUseCase)
        }
        if (!bound || !canBindCamera) {
            // An exit during bind leaves neither control owning the preview for normal cleanup.
            if (cameraProvider.isBound(previewUseCase)) unbindPreview()
            return !state.preview && !state.flash
        }
        if (state.preview) startPreview()
        if (flash) applyFlashRequests(requests)
        // A cancelled flashlight may have been the only reason for binding the preview.
        if (!needsPreviewBinding) unbindPreview()
        return true
    }

    // A queued scene resume must never undo a pause from the activity or the stage menu.
    @UiThread
    fun onStagePause() {
        stagePaused = true
        analysisSession = null
        pause()
    }

    @UiThread
    fun onStageResume() {
        // Frames submitted before the pause must not become current again on resume.
        val resumeAnalysis = stagePaused && canBindCamera && detectionOn
        if (resumeAnalysis && cameraProvider.isBound(analysisUseCase)) {
            attachAnalyzer()
        }
        stagePaused = false
        retryMissingAnalysis()
        resume()
    }

    @UiThread
    private fun retryMissingAnalysis() {
        val state = StageActivity.stageListener?.sceneRun
        val needsAnalysis = detectionOn && state?.detection == true && !state.isRestoring
        if (canActivateCamera && needsAnalysis && !cameraProvider.isBound(analysisUseCase)) {
            bindAnalysis()
        }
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
            // A queued frame can still arrive inside unbind. Retire it before publishing the new lens.
            analysisSession = null
            currentCameraSelector = cameraSelector
            currentCamera = null
            cameraProvider.unbind(previewUseCase, analysisUseCase)
            if (needsPreviewBinding) bindPreview()
            rebindAnalysisAfterLensChange()
            return true
        }
        return false
    }

    private fun rebindAnalysisAfterLensChange() {
        val scene = StageActivity.stageListener?.sceneRun ?: return
        // A restore binds analysis on its final lens and resumes the surviving controls itself.
        if (!scene.detection || scene.isRestoring) return
        if (!bindAnalysis() && needsPreviewBinding) resume()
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

    private fun List<Operation>.activeFlash() = firstOrNull { it.applied || !it.cancelled }

    @UiThread
    @Synchronized
    internal fun enableFlash(requests: List<Operation>) {
        if (isDestroyed || requests.activeFlash() == null) return
        if (flashOn) {
            acceptFlash(requests)
            return
        }

        // Binding can run lifecycle callbacks and submit the torch state before returning.
        // Keep the torch off until the requesting script has survived the entire bind.
        if (needsBackCameraForFlash()) switchToBackCamera()
        val bound = cameraProvider.isBound(previewUseCase) || bindPreview {
            if (requests.activeFlash() == null) {
                if (detectionOn) resume()
                false
            } else {
                retryPreviewWithoutAnalysis()
            }
        }
        if (bound && canBindCamera) applyFlashRequests(requests)
        if (!needsPreviewBinding && cameraProvider.isBound(previewUseCase)) unbindPreview()
    }

    private fun applyFlashRequests(requests: List<Operation>) {
        if (stagePaused) acceptFlash(requests) else applyTorch(requests)
    }

    private fun acceptFlash(requests: List<Operation>): Boolean {
        val active = requests.activeFlash() ?: return false
        active.markApplied(this)
        flashOn = true
        return true
    }

    @Synchronized
    fun disableFlash() {
        if (flashOn) {
            flashOn = false
            runOnUiThreadIfAlive {
                if (!stagePaused) applyTorch()
                if (!needsPreviewBinding) unbindPreview()
            }
        }
    }

    private fun needsBackCameraForFlash(): Boolean {
        if (!hasBackCamera || !isCameraFacingFront) return false
        // A flashlight-only restore can select its lens before any use case has been bound.
        val info = currentCamera?.cameraInfo
            ?: currentCameraSelector.filter(cameraProvider.availableCameraInfos).firstOrNull()
        return info?.hasFlashUnit() != true
    }

    private fun applyTorch(requests: List<Operation>? = null) {
        val control = currentCamera?.cameraControl ?: return
        // Cleanup must still be able to turn off the outgoing scene's torch.
        if (!flashOn && requests == null) {
            control.enableTorch(false)
            return
        }
        runCameraUpdate {
            if (requests != null && !acceptFlash(requests)) return@runCameraUpdate
            control.enableTorch(true)
        }
    }

    // Reserve the scene for one complete update. The renderer can defer a transition
    // to its next frame without waiting for either CameraX or a sensor listener.
    private inline fun runCameraUpdate(update: () -> Unit) {
        synchronized(pendingSceneExits) {
            if (!canActivateCamera) return
            activeCameraUpdates++
        }
        try {
            update()
        } finally {
            synchronized(pendingSceneExits) { activeCameraUpdates-- }
        }
    }

    fun canStartDetection() = !detectionOn && !isDestroyed

    @Synchronized
    fun startDetection(): Boolean {
        if (canStartDetection()) {
            detector = createDetector()
            detectionOn = true
            StageActivity.stageListener?.let {
                val projectManager = get<ProjectManager>(ProjectManager::class.java)
                startScene(it.sceneRun, projectManager.currentlyPlayingScene)
            }
        }
        return detectionOn
    }

    @UiThread
    private fun bindPreview(retry: () -> Boolean = ::retryPreviewWithoutAnalysis): Boolean {
        if (!bindUseCase(previewUseCase) && !retry()) return false
        previewView.clearGeometry()
        previewUseCase.setSurfaceProvider(previewView.createSurfaceProvider())
        if (previewOwner != null && canActivateCamera) distance?.bind(currentCamera)
        return true
    }

    @UiThread
    private fun retryPreviewWithoutAnalysis(): Boolean {
        // A bind can fail after the render thread has already handed the stage to another scene.
        if (!canBindCamera) return false
        // Some devices support either use case alone. Give preview (including torch) the same
        // priority as on scene restore, even when the script requested it after detection started.
        val hadAnalysis = unbindAnalysis()
        if (hadAnalysis && bindUseCase(previewUseCase)) return true
        val needsAnalysis = detectionOn && StageActivity.stageListener?.sceneRun?.detection == true
        if (!canBindCamera) return false

        if (needsAnalysis) {
            previewOwner = null
            flashOn = false
            previewView.visibility = View.INVISIBLE
            // Restore and lens changes bind analysis next. Only replace a binding removed here.
            // A failed rebind already reports the error or discards it if the scene has left.
            if (hadAnalysis && canActivateCamera && !bindAnalysis()) return false
        } else {
            destroy()
        }
        showCameraError()
        return false
    }

    @UiThread
    private fun unbindPreview() {
        distance?.bind(null)
        previewView.clearGeometry()
        cameraProvider.unbind(previewUseCase)
        if (cameraProvider.isBound(analysisUseCase).not()) {
            currentCamera = null
            retryMissingAnalysis()
        }
    }

    /** One analysis thread per camera manager, reused on every bind, ended in [destroy]. */
    private val analysisExecutor: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

    @UiThread
    private fun createDetector(): ImageAnalysis.Analyzer? {
        val mobileServiceAvailability = get(MobileServiceAvailability::class.java)
        // Face names need no mobile services, unlike the ML Kit and Huawei detectors.
        val faceNames = isAIFaceNameDetectionSharedPreferenceEnabled(stageActivity)
        return when {
            mobileServiceAvailability.isGmsAvailable(stageActivity) -> {
                CatdroidImageAnalyzer.setActiveDetectorsWithContext(this.stageActivity.context)
                CatdroidImageAnalyzer
            }
            mobileServiceAvailability.isHmsAvailable(stageActivity) ->
                if (faceNames) FaceNameFirstAnalyzer(FaceTextPoseDetectorHuawei) else FaceTextPoseDetectorHuawei
            faceNames -> FaceNameFirstAnalyzer(null)
            else -> null
        }
    }

    @UiThread
    private fun attachAnalyzer() {
        val analyzer = detector ?: return
        val owner = StageActivity.stageListener?.sceneRun ?: return
        // A continued scene can have the same run, but a new binding. Reject frames from the old binding.
        val session = Any()
        analysisSession = session
        fun isCurrent() = analysisSession === session && StageActivity.stageListener?.sceneRun === owner
        val results = DetectionResultPublisher { update ->
            runCameraUpdate {
                if (isCurrent()) update()
            }
        }
        analysisUseCase.setAnalyzer(analysisExecutor) { frame ->
            if (canActivateCamera && isCurrent()) {
                analyzer.analyze(AnalysisFrame(frame, results))
            } else {
                frame.close()
            }
        }
    }

    @UiThread
    private fun unbindAnalysis(): Boolean {
        analysisSession = null
        if (!detectionOn || !cameraProvider.isBound(analysisUseCase)) return false
        cameraProvider.unbind(analysisUseCase)
        currentCamera = null
        return true
    }

    @UiThread
    private fun bindAnalysis(reportError: Boolean = true): Boolean {
        if (bindUseCase(analysisUseCase)) return true
        analysisSession = null
        if (reportError && canBindCamera) showCameraError()
        return false
    }

    private fun showCameraError() {
        ToastUtil.showError(stageActivity, stageActivity.getString(R.string.camera_error_generic))
    }

    @UiThread
    private fun bindUseCase(useCase: UseCase): Boolean {
        if (!canBindCamera) return false
        if (cameraProvider.isBound(useCase)) {
            cameraProvider.unbind(useCase)
        }
        try {
            // CameraX can activate a STARTED owner inside bindToLifecycle. Bind inactive,
            // then check again because the render thread can leave the scene during the bind.
            lifecycle.currentState = Lifecycle.State.CREATED
            if (useCase === analysisUseCase) attachAnalyzer()
            currentCamera = cameraProvider.bindToLifecycle(
                this,
                currentCameraSelector,
                useCase
            )
            activateCamera(Lifecycle.State.STARTED)
            return canBindCamera
        } catch (exception: IllegalStateException) {
            Log.e(TAG, "Could not bind use case.", exception)
        } catch (exception: IllegalArgumentException) {
            Log.e(TAG, "No suitable camera found.", exception)
        }
        return false
    }

    override fun getLifecycle() = lifecycle
}
