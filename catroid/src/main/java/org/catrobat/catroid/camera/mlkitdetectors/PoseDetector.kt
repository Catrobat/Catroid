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

import android.media.Image
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.CameraDetectionSession
import org.catrobat.catroid.camera.DetectorsCompleteListener
import org.catrobat.catroid.camera.VisualDetectionHandler

private val poseDetectionClient by lazy {
    PoseDetection.getClient(
        PoseDetectorOptions.Builder()
            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
            .build()
    )
}

object PoseDetector : Detector {

    override fun processImage(
        mediaImage: Image,
        inputImage: InputImage,
        onCompleteListener: DetectorsCompleteListener,
        frontCamera: Boolean,
        onError: (messageResId: Int, exception: Exception) -> Unit,
        session: CameraDetectionSession
    ) {
        poseDetectionClient.process(inputImage)
            .addOnSuccessListener { pose ->
                if (!session.isActive()) return@addOnSuccessListener
                VisualDetectionHandler.updateAllPoseSensorValues(
                    pose,
                    mediaImage.width,
                    mediaImage.height,
                    frontCamera
                )
            }
            .addOnFailureListener { exception ->
                if (session.isActive()) onError(R.string.camera_error_generic, exception)
            }.addOnCompleteListener {
                onCompleteListener.onComplete()
            }
    }
}
