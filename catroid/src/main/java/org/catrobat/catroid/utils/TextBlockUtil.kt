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
package org.catrobat.catroid.utils

import android.graphics.Point
import android.graphics.Rect
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.vision.text.Text
import com.huawei.hms.mlsdk.langdetect.MLLangDetectorFactory
import com.huawei.hms.mlsdk.langdetect.local.MLLocalLangDetector
import com.huawei.hms.mlsdk.langdetect.local.MLLocalLangDetectorSetting
import com.huawei.hms.mlsdk.text.MLText
import org.catrobat.catroid.CatroidApplication
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.camera.CameraDetectionSession
import org.catrobat.catroid.camera.VisualDetectionHandler.coordinatesFromRelativePosition
import org.catrobat.catroid.common.ScreenValues.currentScreenResolution
import org.koin.java.KoinJavaComponent.get
import kotlin.math.roundToInt

object TextBlockUtil {
    private const val TRUSTED_THRESHOLD = 0.01f
    private var textBlocks = mutableListOf<String>()
    private var textBlockBoundingBoxes = mutableListOf<Rect>()
    private var textBlockLanguages = mutableMapOf<Int, String>()
    private var imageWidth = 0
    private var imageHeight = 0
    private var frontCamera = false
    private var frameGeneration = 0L
    private var activeSession: CameraDetectionSession? = null
    private const val MAX_TEXT_SIZE = 100
    private var languageIdentifierGoogle: LanguageIdentifier? = null
    private var languageIdentifierHuawei: MLLocalLangDetector? = null

    init {
        val context = CatroidApplication.getAppContext()
        val mobileServiceAvailability = get(MobileServiceAvailability::class.java)
        if (mobileServiceAvailability.isGmsAvailable(context)) {
            languageIdentifierGoogle = LanguageIdentification.getClient()
        } else if (mobileServiceAvailability.isHmsAvailable(context)) {
            val languageDetectorFactoryHuawei: MLLangDetectorFactory =
                MLLangDetectorFactory.getInstance()
            val languageDetectorSettingHuawei: MLLocalLangDetectorSetting =
                MLLocalLangDetectorSetting.Factory()
                    .setTrustedThreshold(TRUSTED_THRESHOLD)
                    .create()
            languageIdentifierHuawei =
                languageDetectorFactoryHuawei.getLocalLangDetector(languageDetectorSettingHuawei)
        }
    }

    @Synchronized
    fun beginSession(session: CameraDetectionSession) {
        activeSession = session
        clear()
    }

    @Synchronized
    fun endSession(session: CameraDetectionSession) {
        if (activeSession === session) {
            activeSession = null
            clear()
        }
    }

    @Synchronized
    fun setTextBlocksGoogle(
        text: List<Text.TextBlock>,
        width: Int,
        height: Int,
        frontCamera: Boolean,
        session: CameraDetectionSession
    ) {
        if (activeSession !== session || !session.isActive()) return
        val generation = ++frameGeneration
        imageWidth = width
        imageHeight = height
        this.frontCamera = frontCamera

        textBlocks.clear()
        textBlockLanguages.clear()
        textBlockBoundingBoxes.clear()

        text.forEachIndexed { index, textBlock ->
            textBlock.text.let { textBlocks.add(index, it) }
            textBlock.boundingBox?.let { textBlockBoundingBoxes.add(index, it) }
            languageIdentifierGoogle?.identifyLanguage(textBlock.text)
                ?.addOnSuccessListener { languageCode ->
                    synchronized(this) {
                        if (generation == frameGeneration) textBlockLanguages[index] = languageCode
                    }
                }
        }
    }

    @Synchronized
    fun setTextBlocksHuawei(
        text: List<MLText.Block>,
        width: Int,
        height: Int,
        frontCamera: Boolean,
        session: CameraDetectionSession
    ) {
        if (activeSession !== session || !session.isActive()) return
        val generation = ++frameGeneration
        imageWidth = width
        imageHeight = height
        this.frontCamera = frontCamera

        textBlocks.clear()
        textBlockLanguages.clear()
        textBlockBoundingBoxes.clear()

        text.forEachIndexed { index, textBlock ->
            textBlock.stringValue?.let { textBlocks.add(index, it) }
            textBlock.border?.let { textBlockBoundingBoxes.add(index, it) }
            val firstBestDetectTask =
                languageIdentifierHuawei?.firstBestDetect(textBlock.stringValue)
            firstBestDetectTask?.addOnSuccessListener { languageCode ->
                synchronized(this) {
                    if (generation == frameGeneration) textBlockLanguages[index] = languageCode
                }
            }
        }
    }

    @Synchronized
    fun clear() {
        frameGeneration++
        textBlocks.clear()
        textBlockBoundingBoxes.clear()
        textBlockLanguages.clear()
        imageWidth = 0
        imageHeight = 0
        frontCamera = false
    }

    @Synchronized
    fun getTextBlock(index: Int): String = textBlocks.getOrNull(index - 1) ?: "0"

    @Synchronized
    fun getTextBlockLanguage(index: Int): String = textBlockLanguages[index - 1] ?: "0"

    @Synchronized
    fun getCenterCoordinates(index: Int): Point {
        val textBlockBounds = textBlockBoundingBoxes.getOrNull(index - 1) ?: return Point(0, 0)
        if (imageWidth <= 0 || imageHeight <= 0) return Point(0, 0)
        val aspectRatio = imageWidth.toDouble() / imageHeight

        return if (ProjectManager.getInstance().isCurrentProjectLandscapeMode) {
            var relativeX = textBlockBounds.exactCenterX().toDouble() / imageWidth
            relativeX = if (frontCamera) 1 - relativeX else relativeX
            coordinatesFromRelativePosition(
                relativeX,
                currentScreenResolution.width.toDouble(),
                1 - textBlockBounds.exactCenterY().toDouble() / imageHeight,
                currentScreenResolution.width.toFloat() / aspectRatio
            )
        } else {
            var relativeX = textBlockBounds.exactCenterX().toDouble() / imageHeight
            relativeX = if (frontCamera) 1 - relativeX else relativeX
            coordinatesFromRelativePosition(
                relativeX,
                currentScreenResolution.height / aspectRatio,
                1 - textBlockBounds.exactCenterY().toDouble() / imageWidth,
                currentScreenResolution.height.toDouble()
            )
        }
    }

    @Synchronized
    fun getSize(index: Int): Double {
        val textBlockBounds = textBlockBoundingBoxes.getOrNull(index - 1) ?: return 0.0
        var relativeTextBlockSize = textBlockBounds.width().toFloat() / imageWidth
        if (relativeTextBlockSize > 1f) {
            relativeTextBlockSize = 1f
        }
        return (MAX_TEXT_SIZE * relativeTextBlockSize).roundToInt().toDouble()
    }
}
