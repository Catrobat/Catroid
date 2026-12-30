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

package org.catrobat.catroid.camera.mlkitdetectors

import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.VisualDetectionHandler

private val faceDetectionClient by lazy {
    FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .enableTracking()
            .build()
    )
}

object FaceDetector : Detector {
    override fun processImage(request: DetectorRequest) {
        faceDetectionClient.process(request.inputImage)
            .addOnSuccessListener { faces ->
                if (!request.session.isActive()) return@addOnSuccessListener
                val translatedFaces =
                    VisualDetectionHandler.translateGoogleFaceToVisualDetectionFace(faces)
                VisualDetectionHandler.handleAlreadyExistingFaces(translatedFaces)
                VisualDetectionHandler.handleNewFaces(translatedFaces)
                VisualDetectionHandler.updateAllFaceSensorValues(
                    request.mediaImage.width,
                    request.mediaImage.height,
                    request.frontCamera
                )
            }
            .addOnFailureListener { e ->
                if (request.session.isActive()) {
                    VisualDetectionHandler.updateFaceDetectionStatusSensorValues()
                    request.onError(R.string.camera_error_face_detection, e)
                }
            }.addOnCompleteListener {
                request.onCompleteListener.onComplete()
            }
    }
}
