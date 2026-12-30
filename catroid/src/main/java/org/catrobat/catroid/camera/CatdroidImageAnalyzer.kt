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

import android.content.Context
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import org.catrobat.catroid.camera.mlkitdetectors.Detector
import org.catrobat.catroid.camera.mlkitdetectors.DetectorRequest
import org.catrobat.catroid.camera.mlkitdetectors.FaceDetector
import org.catrobat.catroid.camera.mlkitdetectors.FaceNameDetector
import org.catrobat.catroid.camera.mlkitdetectors.ObjectDetector
import org.catrobat.catroid.camera.mlkitdetectors.PoseDetector
import org.catrobat.catroid.camera.mlkitdetectors.TextDetector
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.isAIFaceDetectionSharedPreferenceEnabled
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.isAIFaceNameDetectionSharedPreferenceEnabled
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.isAIObjectDetectionSharedPreferenceEnabled
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.isAIPoseDetectionSharedPreferenceEnabled
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment.isAITextRecognitionSharedPreferenceEnabled
import java.util.concurrent.atomic.AtomicInteger

object CatdroidImageAnalyzer : ImageAnalysis.Analyzer {
    private val activeDetectors = ArrayList<Detector>()
    private var frontCamera = true
    @Volatile
    private var onDetectionError: (Int, Exception) -> Unit = { _, _ -> }
    @Volatile
    private var detectionSession = CameraDetectionSession()

    @ExperimentalGetImage
    override fun analyze(imageProxy: ImageProxy) {
        val session = detectionSession
        if (!session.isActive()) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null || activeDetectors.isEmpty()) {
            // Nobody would release this frame, and the camera sends no more until
            // it is: every AI setting off, or a frame without an image.
            imageProxy.close()
            return
        }
        mediaImage.let { mediaImage ->
            val completeListener = DetectorsCompleteListener(activeDetectors.size, imageProxy)
            val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
            for (detector in activeDetectors) {
                detector.processImage(
                    DetectorRequest(
                        mediaImage,
                        image,
                        completeListener,
                        frontCamera,
                        onDetectionError,
                        session
                    )
                )
            }
        }
    }

    fun setActiveDetectorsWithContext(
        context: Context?,
        frontCamera: Boolean,
        onError: (messageResId: Int, exception: Exception) -> Unit,
        session: CameraDetectionSession
    ) {
        this.frontCamera = frontCamera
        onDetectionError = onError
        detectionSession = session
        activeDetectors.clear()
        context?.let {
            if (isAIFaceDetectionSharedPreferenceEnabled(it)) {
                activeDetectors.add(FaceDetector)
            }
            if (isAIPoseDetectionSharedPreferenceEnabled(it)) {
                activeDetectors.add(PoseDetector)
            }
            if (isAITextRecognitionSharedPreferenceEnabled(it)) {
                activeDetectors.add(TextDetector)
            }
            if (isAIObjectDetectionSharedPreferenceEnabled(it)) {
                activeDetectors.add(ObjectDetector)
            }
            if (isAIFaceNameDetectionSharedPreferenceEnabled(it)) {
                activeDetectors.add(FaceNameDetector)
            }
        }
    }

    fun clearDetectionErrorCallback() {
        onDetectionError = { _, _ -> }
    }

    fun clearDetectionErrorCallbackIfCurrent(callback: (Int, Exception) -> Unit) {
        if (onDetectionError === callback) clearDetectionErrorCallback()
    }
}

class DetectorsCompleteListener(
    private val numActiveDetectors: Int,
    private val imageProxy: ImageProxy
) {
    // Detectors finish on different threads (ML Kit on the main thread, face names on the analysis thread).
    private val finishedDetectors = AtomicInteger()
    fun onComplete() {
        if (finishedDetectors.incrementAndGet() == numActiveDetectors) {
            imageProxy.close()
        }
    }
}
