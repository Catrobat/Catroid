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
import com.google.android.gms.tasks.OnSuccessListener
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.CameraDetectionSession
import org.catrobat.catroid.camera.DetectorsCompleteListener

private val objectDetectionClient by lazy {
    ObjectDetection.getClient(
        ObjectDetectorOptions.Builder().enableMultipleObjects()
            .enableClassification().build()
    )
}

class ObjectDetectorOnSuccessListener(
    private val session: CameraDetectionSession
) : OnSuccessListener<MutableList<DetectedObject>> {
    override fun onSuccess(detectedObjects: MutableList<DetectedObject>) {
        ObjectDetectorResults.updateResult(session, detectedObjects)
    }
}

object ObjectDetector : Detector {
    override fun processImage(
        mediaImage: Image,
        inputImage: InputImage,
        onCompleteListener: DetectorsCompleteListener,
        frontCamera: Boolean,
        onError: (messageResId: Int, exception: Exception) -> Unit,
        session: CameraDetectionSession
    ) {
        objectDetectionClient.process(inputImage)
            .addOnSuccessListener(ObjectDetectorOnSuccessListener(session))
            .addOnFailureListener { exception ->
                if (session.isActive()) onError(R.string.camera_error_generic, exception)
            }.addOnCompleteListener {
                onCompleteListener.onComplete()
            }
    }
}

object ObjectDetectorResults {
    @get:Synchronized
    @set:Synchronized
    var result: Map<Int?, DetectedObject> = emptyMap()
        private set

    private val listeners = mutableSetOf<() -> Unit>()
    private var activeSession: CameraDetectionSession? = null

    @Synchronized
    fun beginSession(session: CameraDetectionSession) {
        activeSession = session
        result = emptyMap()
    }

    @Synchronized
    fun endSession(session: CameraDetectionSession) {
        if (activeSession === session) {
            activeSession = null
            result = emptyMap()
        }
    }

    @Synchronized
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun updateResult(session: CameraDetectionSession, detectedObjects: List<DetectedObject>) {
        synchronized(this) {
            if (activeSession !== session || !session.isActive()) return
            result = detectedObjects.associateBy { it.trackingId }
        }
        notifyListeners()
    }

    private fun notifyListeners() {
        val currentListeners = synchronized(this) {
            listeners.toList()
        }
        currentListeners.forEach { it() }
    }
}
