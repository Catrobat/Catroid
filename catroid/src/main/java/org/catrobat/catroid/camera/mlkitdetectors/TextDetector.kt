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

import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.VisualDetectionHandler
import org.catrobat.catroid.utils.TextBlockUtil

private val textDetectionClient by lazy {
    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
}

object TextDetector : Detector {
    override fun processImage(request: DetectorRequest) {
        textDetectionClient.process(request.inputImage)
            .addOnSuccessListener { text ->
                if (!request.session.isActive()) return@addOnSuccessListener
                TextBlockUtil.setTextBlocksGoogle(
                    text.textBlocks,
                    request.mediaImage.width,
                    request.mediaImage.height,
                    request.frontCamera,
                    request.session
                )
                VisualDetectionHandler.updateTextSensorValues(text.text, text.textBlocks.size)
            }
            .addOnFailureListener { e ->
                if (request.session.isActive()) {
                    request.onError(R.string.camera_error_text_detection, e)
                }
            }.addOnCompleteListener {
                request.onCompleteListener.onComplete()
            }
    }
}
