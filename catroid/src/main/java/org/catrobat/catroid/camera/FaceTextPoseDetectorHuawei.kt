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
import com.huawei.hms.mlsdk.MLAnalyzerFactory
import com.huawei.hms.mlsdk.common.MLFrame
import com.huawei.hms.mlsdk.skeleton.MLSkeletonAnalyzerFactory
import org.catrobat.catroid.CatroidApplication
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.VisualDetectionHandler.handleAlreadyExistingFaces
import org.catrobat.catroid.camera.VisualDetectionHandler.handleNewFaces
import org.catrobat.catroid.camera.VisualDetectionHandler.translateHuaweiFaceToVisualDetectionFace
import org.catrobat.catroid.camera.VisualDetectionHandler.updateAllFaceSensorValues
import org.catrobat.catroid.camera.VisualDetectionHandler.updateAllPoseSensorValuesHuawei
import org.catrobat.catroid.camera.VisualDetectionHandler.updateTextSensorValues
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.utils.TextBlockUtil.setTextBlocksHuawei

object FaceTextPoseDetectorHuawei : ImageAnalysis.Analyzer {
    private const val DETECTION_PROCESS_ERROR_MESSAGE = "Could not analyze image."
    private const val QUADRANT_DEGREES = 90
    private val analyzer = MLAnalyzerFactory.getInstance().faceAnalyzer
    private val textAnalyzer = MLAnalyzerFactory.getInstance().localTextAnalyzer
    private val poseAnalyzer = MLSkeletonAnalyzerFactory.getInstance().skeletonAnalyzer

    private const val DETECTOR_COUNT = 3

    @ExperimentalGetImage
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        val mlFrame = MLFrame.fromMediaImage(
            mediaImage,
            imageProxy.imageInfo.rotationDegrees / QUADRANT_DEGREES
        )
        // Count completions per frame, including failures and discarded results.
        val completion = DetectorsCompleteListener(DETECTOR_COUNT, imageProxy)
        val results = completion.results

        textAnalyzer.asyncAnalyseFrame(mlFrame).addOnSuccessListener { text ->
            results.publish {
                setTextBlocksHuawei(text.blocks, mediaImage.width, mediaImage.height, results)
                updateTextSensorValues(text.stringValue, text.blocks.size)
            }
        }.addOnFailureListener { e ->
            results.publish { reportError(R.string.camera_error_text_detection, e) }
        }.addOnCompleteListener { completion.onComplete() }

        analyzer.asyncAnalyseFrame(mlFrame).addOnSuccessListener { huaweiMLFaces ->
            results.publish {
                val faces = translateHuaweiFaceToVisualDetectionFace(huaweiMLFaces)
                handleAlreadyExistingFaces(faces)
                handleNewFaces(faces)
                updateAllFaceSensorValues(mediaImage.width, mediaImage.height)
            }
        }.addOnFailureListener { e ->
            results.publish { reportError(R.string.camera_error_face_detection, e) }
        }.addOnCompleteListener { completion.onComplete() }

        poseAnalyzer.asyncAnalyseFrame(mlFrame).addOnSuccessListener { huaweiMLPoseList ->
            results.publish {
                updateAllPoseSensorValuesHuawei(huaweiMLPoseList, mediaImage.width, mediaImage.height)
            }
        }.addOnFailureListener { e ->
            results.publish { reportError(R.string.camera_error_face_detection, e) }
        }.addOnCompleteListener { completion.onComplete() }
    }

    private fun reportError(message: Int, exception: Exception) {
        val context = CatroidApplication.getAppContext()
        StageActivity.messageHandler.obtainMessage(
            StageActivity.SHOW_TOAST,
            arrayListOf(context.getString(message))
        ).sendToTarget()
        Log.e(javaClass.simpleName, DETECTION_PROCESS_ERROR_MESSAGE, exception)
    }
}
