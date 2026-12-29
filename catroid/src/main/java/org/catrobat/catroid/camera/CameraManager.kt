/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2025 The Catrobat Team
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
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.mlkitdetectors.ObjectDetectorResults
import org.catrobat.catroid.content.CameraDistanceSource
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.isAIFaceNameDetectionSharedPreferenceEnabled
import org.catrobat.catroid.utils.MobileServiceAvailability
import org.catrobat.catroid.utils.TextBlockUtil
import org.catrobat.catroid.utils.ToastUtil
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.koin.java.KoinJavaComponent.get
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

class CameraManager(private val stageActivity: StageActivity, stageView: View?) : LifecycleOwner, CameraDistanceSource {
    private val detectionSession = CameraDetectionSession()
    private var activeDetectionErrorCallback: ((Int, Exception) -> Unit)? = null
    private var activeDetectionCallbackEnabled: AtomicBoolean? = null
    private val distance = stageView?.let { CameraDistance(stageActivity.mainExecutor) }
    private val cameraProvider = ProcessCameraProvider.getInstance(stageActivity).get()
    private val lifecycle = LifecycleRegistry(this)
    val previewView = PreviewView(stageActivity).apply {
        if (stageView != null && distance != null) trackGeometry(stageView, distance::setGeometry)
        visibility = View.INVISIBLE
    }

    private val previewUseCase = distance?.preview ?: Preview.Builder().build()
    private val analysisUseCase = ImageAnalysis.Builder().build()

    private var currentCamera: Camera? = null
    private val defaultCameraSelector: CameraSelector
    private var currentCameraSelector: CameraSelector
    val hasFrontCamera = cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
    val hasBackCamera = cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
    val hasFlash = stageActivity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)

    @Volatile
    var previewVisible = false
        private set

    var detectionOn = false
        private set

    var flashOn = false
        private set

    companion object {
        private val TAG = CameraManager::class.java.simpleName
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
        get() = lifecycle.currentState in listOf(Lifecycle.State.STARTED, Lifecycle.State.RESUMED) &&
            (cameraProvider.isBound(previewUseCase) || cameraProvider.isBound(analysisUseCase))

    override fun distanceAt(x: Double, y: Double): Double {
        val stage = StageActivity.stageListener?.cameraStage
        if (!previewVisible || stage == null) return DistanceReadings.UNKNOWN
        return distance?.distanceAt(stage, x, y) ?: DistanceReadings.UNKNOWN
    }

    private enum class DetectorBackend {
        GOOGLE, HUAWEI
    }

    private var activeDetectorBackend: DetectorBackend? = null

    @Synchronized
    fun reset() {
        flashOn = false
        previewVisible = false
        detectionOn = false
        unbindPreview()
        switchToDefaultCamera()
    }

    @Synchronized
    fun destroy() {
        detectionSession.close()
        ObjectDetectorResults.endSession(detectionSession)
        TextBlockUtil.endSession(detectionSession)
        distance?.bind(null)
        analysisUseCase.clearAnalyzer()
        cameraProvider.unbind(previewUseCase, analysisUseCase)
        lifecycle.currentState = Lifecycle.State.DESTROYED

        clearActiveDetectionErrorCallback()
        activeDetectorBackend = null

        analysisExecutor.shutdown()
    }

    @Synchronized
    fun pause() {
        distance?.bind(null)
        lifecycle.currentState = Lifecycle.State.CREATED
    }

    @Synchronized
    fun resume() {
        lifecycle.currentState = Lifecycle.State.RESUMED
        if (previewVisible) distance?.bind(currentCamera)
        currentCamera?.cameraControl?.enableTorch(flashOn)
    }

    @Synchronized
    fun switchToFrontCamera() {
        if (hasFrontCamera) {
            runInMainThreadAndWait(Runnable { switchCamera(CameraSelector.DEFAULT_FRONT_CAMERA) })
        }
    }

    @Synchronized
    fun switchToBackCamera() {
        if (hasBackCamera) {
            runInMainThreadAndWait(Runnable { switchCamera(CameraSelector.DEFAULT_BACK_CAMERA) })
        }
    }

    private fun switchToDefaultCamera() = switchCamera(defaultCameraSelector)

    private fun switchCamera(cameraSelector: CameraSelector): Boolean {
        if (currentCameraSelector != cameraSelector) {
            distance?.bind(null)
            previewView.clearGeometry()
            currentCameraSelector = cameraSelector
            currentCamera = null
            val analysisBound = cameraProvider.isBound(analysisUseCase)
            cameraProvider.unbind(previewUseCase, analysisUseCase)
            if (previewVisible || flashOn) bindPreview()
            if (analysisBound) bindFaceAndTextDetector()
            return true
        }
        return false
    }

    @Synchronized
    fun startPreview() {
        if (previewVisible.not()) {
            previewVisible = true
            runInMainThreadAndWait(Runnable {
                previewView.visibility = View.VISIBLE
                if (cameraProvider.isBound(previewUseCase).not()) {
                    bindPreview()
                } else {
                    distance?.bind(currentCamera)
                }
            })
        }
    }

    @Synchronized
    fun stopPreview() {
        if (previewVisible) {
            previewVisible = false
            runInMainThreadAndWait(Runnable {
                if (flashOn.not()) {
                    unbindPreview()
                } else {
                    distance?.bind(null)
                }
                previewView.visibility = View.INVISIBLE
            })
        }
    }

    @Synchronized
    fun enableFlash() {
        if (flashOn.not()) {
            flashOn = true
            if (currentCamera?.cameraInfo?.hasFlashUnit()?.not() != false && isCameraFacingFront) {
                switchToBackCamera()
            }
            if (cameraProvider.isBound(previewUseCase).not()) {
                runInMainThreadAndWait(Runnable { bindPreview() })
            } else {
                currentCamera?.cameraControl?.enableTorch(true)
            }
        }
    }

    @Synchronized
    fun disableFlash() {
        if (flashOn) {
            flashOn = false
            currentCamera?.cameraControl?.enableTorch(false)
            if (previewVisible.not()) {
                runInMainThreadAndWait(Runnable { unbindPreview() })
            }
        }
    }

    @Synchronized
    fun startDetection(): Boolean {
        if (detectionOn.not()) {
            detectionOn = true
            ObjectDetectorResults.beginSession(detectionSession)
            TextBlockUtil.beginSession(detectionSession)
            bindFaceAndTextDetector()
        }
        return true
    }

    private fun bindPreview(): Boolean {
        previewView.visibility = View.VISIBLE
        return bindUseCase(previewUseCase).also {
            previewView.clearGeometry()
            previewUseCase.setSurfaceProvider(previewView.createSurfaceProvider())
            if (it && previewVisible) distance?.bind(currentCamera)
            if (previewVisible.not()) {
                previewView.visibility = View.INVISIBLE
            }
        }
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
    private fun bindFaceAndTextDetector() {
        if (!bindUseCase(analysisUseCase)) return
        clearActiveDetectionErrorCallback()
        val mobileServiceAvailability = get(MobileServiceAvailability::class.java)
        // Face names need no mobile services, unlike the ML Kit and Huawei detectors.
        val faceNames = isAIFaceNameDetectionSharedPreferenceEnabled(stageActivity)
        when {
            mobileServiceAvailability.isGmsAvailable(stageActivity) -> {
                activeDetectorBackend = DetectorBackend.GOOGLE
                val errorCallback = createDetectionErrorCallback()
                activeDetectionErrorCallback = errorCallback
                CatdroidImageAnalyzer.setActiveDetectorsWithContext(
                    stageActivity,
                    isCameraFacingFront,
                    errorCallback,
                    detectionSession
                )
                analysisUseCase.setAnalyzer(analysisExecutor, CatdroidImageAnalyzer)
            }
            mobileServiceAvailability.isHmsAvailable(stageActivity) -> {
                activeDetectorBackend = DetectorBackend.HUAWEI
                val errorCallback = createDetectionErrorCallback()
                activeDetectionErrorCallback = errorCallback
                FaceTextPoseDetectorHuawei.setFrontCamera(isCameraFacingFront, errorCallback, detectionSession)
                analysisUseCase.setAnalyzer(
                    analysisExecutor,
                    FaceNameFirstAnalyzer(FaceTextPoseDetectorHuawei, isCameraFacingFront, detectionSession)
                )
            }
            else -> {
                activeDetectorBackend = null
                analysisUseCase.setAnalyzer(
                    analysisExecutor,
                    if (faceNames) {
                        FaceNameFirstAnalyzer(null, isCameraFacingFront, detectionSession)
                    } else {
                        ImageAnalysis.Analyzer { it.close() }
                    }
                )
            }
        }
    }

    private fun createDetectionErrorCallback(): (Int, Exception) -> Unit {
        val activityReference = WeakReference(stageActivity)
        val active = AtomicBoolean(true)
        activeDetectionCallbackEnabled = active
        return callback@{ messageResId, exception ->
            if (!active.get() || !detectionSession.isActive()) return@callback
            Log.e(TAG, "Visual detection failed", exception)
            val activity = activityReference.get() ?: return@callback
            activity.runOnUiThread {
                if (active.get() && detectionSession.isActive()) {
                    ToastUtil.showError(activity, activity.getString(messageResId))
                }
            }
        }
    }

    private fun clearActiveDetectionErrorCallback() {
        val callback = activeDetectionErrorCallback ?: return
        activeDetectionCallbackEnabled?.set(false)
        when (activeDetectorBackend) {
            DetectorBackend.GOOGLE -> CatdroidImageAnalyzer.clearDetectionErrorCallback(callback)
            DetectorBackend.HUAWEI -> FaceTextPoseDetectorHuawei.clearDetectionErrorCallback(callback)
            null -> Unit
        }
        activeDetectionErrorCallback = null
        activeDetectionCallbackEnabled = null
    }

    @UiThread
    private fun bindUseCase(useCase: UseCase): Boolean {
        if (cameraProvider.isBound(useCase)) {
            cameraProvider.unbind(useCase)
        }
        return try {
            currentCamera = cameraProvider.bindToLifecycle(
                this,
                currentCameraSelector,
                useCase
            )
            currentCamera?.cameraControl?.enableTorch(flashOn)
            lifecycle.currentState = Lifecycle.State.STARTED
            true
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

    private fun runInMainThreadAndWait(runnable: Runnable) {
        val executionLatch = CountDownLatch(1)
        stageActivity.runOnUiThread {
            try {
                runnable.run()
            } finally {
                executionLatch.countDown()
            }
        }
        executionLatch.await()
    }

    private fun handleError() {
        ToastUtil.showError(stageActivity, stageActivity.getString(R.string.camera_error_generic))
        destroy()
    }

    override fun getLifecycle() = lifecycle
}
