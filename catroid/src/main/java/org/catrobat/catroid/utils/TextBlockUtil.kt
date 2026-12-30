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
import org.catrobat.catroid.camera.DetectionResultPublisher
import org.catrobat.catroid.camera.VisualDetectionHandler.coordinatesFromRelativePosition
import org.catrobat.catroid.common.ScreenValues.currentScreenResolution
import org.catrobat.catroid.stage.StageActivity
import org.koin.java.KoinJavaComponent.get
import kotlin.math.roundToInt

object TextBlockUtil {
    private const val TRUSTED_THRESHOLD = 0.01f
    private const val MAX_TEXT_SIZE = 100

    private data class Block(val text: String?, val bounds: Rect?) {
        @Volatile
        var language: String? = null
    }

    private data class Frame(val blocks: List<Block>, val width: Int, val height: Int)

    @Volatile
    private var frame = Frame(emptyList(), 0, 0)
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

    // A language task belongs to its original block, even if the next frame reuses the index.
    internal fun setTextBlocksGoogle(
        text: List<Text.TextBlock>,
        width: Int,
        height: Int,
        results: DetectionResultPublisher = DetectionResultPublisher { it() }
    ) {
        val blocks = text.map { item ->
            val block = Block(item.text, item.boundingBox)
            languageIdentifierGoogle?.identifyLanguage(item.text)?.addOnSuccessListener { code ->
                results.publish { block.language = code }
            }
            block
        }
        frame = Frame(blocks, width, height)
    }

    internal fun setTextBlocksHuawei(
        text: List<MLText.Block>,
        width: Int,
        height: Int,
        results: DetectionResultPublisher
    ) {
        val blocks = text.map { item ->
            val block = Block(item.stringValue, item.border)
            block.text?.let { value ->
                languageIdentifierHuawei?.firstBestDetect(value)?.addOnSuccessListener { code ->
                    results.publish { block.language = code }
                }
            }
            block
        }
        frame = Frame(blocks, width, height)
    }

    fun getTextBlock(index: Int): String = frame.blocks.getOrNull(index - 1)?.text ?: "0"

    fun getTextBlockLanguage(index: Int): String = frame.blocks.getOrNull(index - 1)?.language ?: "0"

    fun getCenterCoordinates(index: Int): Point {
        val current = frame
        val textBlockBounds = current.blocks.getOrNull(index - 1)?.bounds ?: return Point(0, 0)
        val imageWidth = current.width
        val imageHeight = current.height
        val isCameraFacingFront = StageActivity.getActiveCameraManager()?.isCameraFacingFront ?: return Point(0, 0)
        val aspectRatio = imageWidth.toDouble() / imageHeight

        return if (ProjectManager.getInstance().isCurrentProjectLandscapeMode) {
            var relativeX = textBlockBounds.exactCenterX().toDouble() / imageWidth
            relativeX = if (isCameraFacingFront) 1 - relativeX else relativeX
            coordinatesFromRelativePosition(
                relativeX,
                currentScreenResolution.width.toDouble(),
                1 - textBlockBounds.exactCenterY().toDouble() / imageHeight,
                currentScreenResolution.width.toFloat() / aspectRatio
            )
        } else {
            var relativeX = textBlockBounds.exactCenterX().toDouble() / imageHeight
            relativeX = if (isCameraFacingFront) 1 - relativeX else relativeX
            coordinatesFromRelativePosition(
                relativeX,
                currentScreenResolution.height / aspectRatio,
                1 - textBlockBounds.exactCenterY().toDouble() / imageWidth,
                currentScreenResolution.height.toDouble()
            )
        }
    }

    fun getSize(index: Int): Double {
        val current = frame
        val textBlockBounds = current.blocks.getOrNull(index - 1)?.bounds ?: return 0.0
        var relativeTextBlockSize = textBlockBounds.width().toFloat() / current.width
        if (relativeTextBlockSize > 1f) {
            relativeTextBlockSize = 1f
        }
        return (MAX_TEXT_SIZE * relativeTextBlockSize).roundToInt().toDouble()
    }
}
