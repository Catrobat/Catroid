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

import android.util.Log
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.huawei.hmf.tasks.Task
import com.huawei.hms.mlsdk.MLAnalyzerFactory
import com.huawei.hms.mlsdk.common.MLFrame
import com.huawei.hms.mlsdk.skeleton.MLSkeletonAnalyzerFactory
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.VisualDetectionHandler.handleAlreadyExistingFaces
import org.catrobat.catroid.camera.VisualDetectionHandler.handleNewFaces
import org.catrobat.catroid.camera.VisualDetectionHandler.translateHuaweiFaceToVisualDetectionFace
import org.catrobat.catroid.camera.VisualDetectionHandler.updateAllFaceSensorValues
import org.catrobat.catroid.camera.VisualDetectionHandler.updateAllPoseSensorValuesHuawei
import org.catrobat.catroid.camera.VisualDetectionHandler.updateTextSensorValues
import org.catrobat.catroid.utils.TextBlockUtil.setTextBlocksHuawei
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

object FaceTextPoseDetectorHuawei : ImageAnalysis.Analyzer {
    private const val DETECTION_PROCESS_ERROR_MESSAGE = "Could not analyze image."
    private const val QUADRANT_DEGREES = 90
    private const val DETECTOR_TASK_COUNT = 3
    private val analyzer = MLAnalyzerFactory.getInstance().faceAnalyzer
    private val textAnalyzer = MLAnalyzerFactory.getInstance().localTextAnalyzer
    private val poseAnalyzer = MLSkeletonAnalyzerFactory.getInstance().skeletonAnalyzer

    @Volatile
    private var frontCamera = true
    @Volatile
    private var detectionSession = CameraDetectionSession()
    @Volatile
    private var onDetectionError: (Int, Exception) -> Unit = { _, _ -> }

    private data class DetectorConfiguration(
        val session: CameraDetectionSession,
        val frontCamera: Boolean,
        val onError: (Int, Exception) -> Unit
    )

    @ExperimentalGetImage
    override fun analyze(imageProxy: ImageProxy) {
        val configuration = DetectorConfiguration(detectionSession, frontCamera, onDetectionError)
        if (!configuration.session.isActive()) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image ?: run {
            imageProxy.close()
            return
        }
        val mlFrame = try {
            MLFrame.fromMediaImage(
                mediaImage,
                imageProxy.imageInfo.rotationDegrees / QUADRANT_DEGREES
            )
        } catch (exception: IllegalArgumentException) {
            reportError(configuration, R.string.camera_error_generic, exception)
            imageProxy.close()
            return
        } catch (exception: IllegalStateException) {
            reportError(configuration, R.string.camera_error_generic, exception)
            imageProxy.close()
            return
        }

        val completedTasks = AtomicInteger()
        fun taskCompleted() {
            if (completedTasks.incrementAndGet() == DETECTOR_TASK_COUNT) imageProxy.close()
        }

        observeTask(
            task = { textAnalyzer.asyncAnalyseFrame(mlFrame) },
            messageResId = R.string.camera_error_text_detection,
            taskCompleted = ::taskCompleted,
            configuration = configuration
        ) { text ->
            if (!configuration.session.isActive()) return@observeTask
            setTextBlocksHuawei(
                text.blocks,
                mediaImage.width,
                mediaImage.height,
                configuration.frontCamera,
                configuration.session
            )
            updateTextSensorValues(text.stringValue, text.blocks.size)
        }

        observeTask(
            task = { analyzer.asyncAnalyseFrame(mlFrame) },
            messageResId = R.string.camera_error_face_detection,
            taskCompleted = ::taskCompleted,
            configuration = configuration
        ) { huaweiMLFaces ->
            if (!configuration.session.isActive()) return@observeTask
            val faces = translateHuaweiFaceToVisualDetectionFace(huaweiMLFaces)
            handleAlreadyExistingFaces(faces)
            handleNewFaces(faces)
            updateAllFaceSensorValues(
                mediaImage.width,
                mediaImage.height,
                configuration.frontCamera
            )
        }

        observeTask(
            task = { poseAnalyzer.asyncAnalyseFrame(mlFrame) },
            messageResId = R.string.camera_error_generic,
            taskCompleted = ::taskCompleted,
            configuration = configuration
        ) { huaweiMLPoseList ->
            if (!configuration.session.isActive()) return@observeTask
            updateAllPoseSensorValuesHuawei(
                huaweiMLPoseList,
                mediaImage.width,
                mediaImage.height,
                configuration.frontCamera
            )
        }
    }

    private fun <T> observeTask(
        task: () -> Task<T>,
        messageResId: Int,
        taskCompleted: () -> Unit,
        configuration: DetectorConfiguration,
        onSuccess: (T) -> Unit
    ) {
        val completionHandled = AtomicBoolean()
        fun completeOnce() {
            if (completionHandled.compareAndSet(false, true)) taskCompleted()
        }
        try {
            task()
                .addOnSuccessListener { value ->
                    try {
                        onSuccess(value)
                    } catch (exception: IllegalArgumentException) {
                        reportError(configuration, messageResId, exception)
                    } catch (exception: IllegalStateException) {
                        reportError(configuration, messageResId, exception)
                    }
                }
                .addOnFailureListener { exception ->
                    reportError(configuration, messageResId, exception)
                }
                .addOnCompleteListener { completeOnce() }
        } catch (exception: IllegalArgumentException) {
            reportError(configuration, messageResId, exception)
            completeOnce()
        } catch (exception: IllegalStateException) {
            reportError(configuration, messageResId, exception)
            completeOnce()
        }
    }

    private fun reportError(
        configuration: DetectorConfiguration,
        messageResId: Int,
        exception: Exception
    ) {
        if (!configuration.session.isActive()) return
        try {
            configuration.onError(messageResId, exception)
        } catch (callbackException: IllegalArgumentException) {
            Log.e(javaClass.simpleName, "Visual detection error callback failed", callbackException)
        } catch (callbackException: IllegalStateException) {
            Log.e(javaClass.simpleName, "Visual detection error callback failed", callbackException)
        }
        Log.e(javaClass.simpleName, DETECTION_PROCESS_ERROR_MESSAGE, exception)
    }

    fun setFrontCamera(
        frontCamera: Boolean,
        onError: (Int, Exception) -> Unit,
        session: CameraDetectionSession
    ) {
        this.frontCamera = frontCamera
        this.onDetectionError = onError
        this.detectionSession = session
    }

    fun clearDetectionErrorCallback() {
        onDetectionError = { _, _ -> }
    }

    fun clearDetectionErrorCallbackIfCurrent(callback: (Int, Exception) -> Unit) {
        if (onDetectionError === callback) clearDetectionErrorCallback()
    }
}
