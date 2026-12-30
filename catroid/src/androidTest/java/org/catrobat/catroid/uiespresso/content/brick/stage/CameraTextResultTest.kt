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
package org.catrobat.catroid.uiespresso.content.brick.stage

import android.Manifest
import android.graphics.PointF
import android.media.Image
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.rule.GrantPermissionRule
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.verify
import org.catrobat.catroid.CatroidApplication
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.VisualDetectionHandler
import org.catrobat.catroid.camera.mlkitdetectors.ObjectDetectorResults
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.SayBubbleBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.SensorCustomEventListener
import org.catrobat.catroid.formulaeditor.Sensors
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.testsuites.annotations.Cat.AppUi
import org.catrobat.catroid.testsuites.annotations.Level.Functional
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment
import org.catrobat.catroid.uiespresso.stage.utils.ScriptEvaluationGateBrick
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.catrobat.catroid.utils.MobileServiceAvailability
import org.catrobat.catroid.utils.TextBlockUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.koin.java.KoinJavaComponent.get

@Category(AppUi::class, Functional::class)
class CameraTextResultTest {
    @get:Rule
    val activityRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_SCRIPTS
    )

    @get:Rule
    val cameraPermission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private val capturedAnalyzer = slot<ImageAnalysis.Analyzer>()

    private enum class Delivery { CURRENT, SWITCH, LEAVE, RETURN, PAUSE, RESUME, DESTROY }

    @Test
    fun currentTextUpdatesTheSensorAndBlocks() = checkDelivery(Delivery.CURRENT)

    @Test
    fun changingLensesDiscardsPendingText() = checkDelivery(Delivery.SWITCH)

    @Test
    fun leavingTheSceneDiscardsPendingText() = checkDelivery(Delivery.LEAVE)

    @Test
    fun returningToTheSameSceneDoesNotRevivePendingText() = checkDelivery(Delivery.RETURN)

    @Test
    fun pausingTheStageDiscardsPendingText() = checkDelivery(Delivery.PAUSE)

    @Test
    fun resumingTheStageDoesNotRevivePendingText() = checkDelivery(Delivery.RESUME)

    @Test
    fun destroyingTheManagerDiscardsPendingText() = checkDelivery(Delivery.DESTROY)

    @Test
    fun sceneChangeCannotSplitTheTextAndBlockCountUpdates() = withTextScene { analyzer, _ ->
        val stage = StageActivity.stageListener
        val owner = stage.sceneRun
        var countOwner: Any? = null
        val listener = SensorCustomEventListener { event ->
            if (event.sensor == Sensors.TEXT_FROM_CAMERA) onRenderThread { stage.transitionToScene("Idle") }
            if (event.sensor == Sensors.TEXT_BLOCKS_NUMBER) countOwner = stage.sceneRun
        }
        VisualDetectionHandler.addListener(listener)
        try {
            recognizeFrame(analyzer, "One block")
        } finally {
            VisualDetectionHandler.removeListener(listener)
        }
        assertSame("The next scene received the old frame's block count", owner, countOwner)
        // A deferred transition must still run at the next frame boundary.
        onRenderThread {}
        onRenderThread { assertNotSame(owner, stage.sceneRun) }
    }

    @Test
    fun freshFrameAfterResumeUpdatesText() = withTextScene { _, original ->
        transition(Delivery.RESUME, original)
        recognizeFrame(capturedAnalyzer.captured, "Fresh")
        assertEquals("Fresh", TextBlockUtil.getTextBlock(1))
    }

    @Test
    fun delayedLanguageDoesNotOverwriteTheNextFrame() = withTextScene { analyzer, _ ->
        val first = TaskCompletionSource<String>()
        val second = TaskCompletionSource<String>()
        val identifier = languageIdentifier()
        mockkObject(identifier) {
            every { identifier.identifyLanguage("First") } returns first.task
            every { identifier.identifyLanguage("Zweite") } returns second.task
            recognizeFrame(analyzer, "First")
            recognizeFrame(analyzer, "Zweite")
            onMainThread { second.setResult("de") }
            onMainThread { assertEquals("de", TextBlockUtil.getTextBlockLanguage(1)) }
            onMainThread { first.setResult("en") }
            onMainThread { assertEquals("de", TextBlockUtil.getTextBlockLanguage(1)) }
        }
    }

    @Test
    fun resumingTheStageDoesNotRevivePendingLanguage() = withTextScene { analyzer, original ->
        val result = TaskCompletionSource<String>()
        val identifier = languageIdentifier()
        mockkObject(identifier) {
            every { identifier.identifyLanguage("First") } returns result.task
            recognizeFrame(analyzer, "First")
            verify(exactly = 1) { identifier.identifyLanguage("First") }
            transition(Delivery.RESUME, original)
            onMainThread { result.setResult("en") }
            onMainThread { assertEquals("0", TextBlockUtil.getTextBlockLanguage(1)) }
        }
    }

    @Test
    fun emptyResultClearsOldTextBlocks() = withTextScene { analyzer, _ ->
        recognizeFrame(analyzer, "First")
        assertEquals("First", TextBlockUtil.getTextBlock(1))
        onMainThread { TextBlockUtil.setTextBlocksGoogle(emptyList(), 480, 320) }
        assertEquals("0", TextBlockUtil.getTextBlock(1))
    }

    @Test
    fun currentFramePublishesAllDetections() = checkDetectors(Delivery.CURRENT)

    @Test
    fun retiredFrameDiscardsAllDetections() = checkDetectors(Delivery.LEAVE)

    private fun checkDetectors(delivery: Delivery) = withTextScene(others = true) { analyzer, original ->
        val face = mockk<FaceDetector>()
        val pose = mockk<PoseDetector>()
        val objects = mockk<ObjectDetector>()
        val faceTask = TaskCompletionSource<MutableList<Face>>()
        val poseTask = TaskCompletionSource<Pose>()
        val objectTask = TaskCompletionSource<MutableList<DetectedObject>>()
        val nose = mockk<PoseLandmark> {
            every { landmarkType } returns PoseLandmark.NOSE
            every { position } returns PointF(80f, 120f)
        }
        val position = mockk<Pose> { every { allPoseLandmarks } returns mutableListOf(nose) }
        val item = mockk<DetectedObject> { every { trackingId } returns 71 }
        val before = ObjectDetectorResults.result
        val published = mutableSetOf<String>()
        val listener = SensorCustomEventListener {
            if (it.sensor == Sensors.FACE_DETECTED) published.add("face")
            if (it.sensor == Sensors.NOSE_X) published.add("pose")
        }
        VisualDetectionHandler.addListener(listener)
        try {
            // Keep ML Kit's native model initialization out of this callback-order test.
            mockkStatic(detector("Face"), detector("Pose"), detector("Object")) {
                every { detectionClient("Face") } returns face
                every { detectionClient("Pose") } returns pose
                every { detectionClient("Object") } returns objects
                every { face.process(any<InputImage>()) } returns faceTask.task
                every { pose.process(any<InputImage>()) } returns poseTask.task
                every { objects.process(any<InputImage>()) } returns objectTask.task
                recognizeFrame(analyzer, "Combined") {
                    transition(delivery, original)
                    onMainThread {
                        faceTask.setResult(mutableListOf())
                        poseTask.setResult(position)
                        objectTask.setResult(mutableListOf(item))
                    }
                }
            }
            if (ObjectDetectorResults.result[71] === item) published.add("object")
        } finally {
            VisualDetectionHandler.removeListener(listener)
            ObjectDetectorResults.result = before
        }
        val expected = if (delivery == Delivery.CURRENT) setOf("face", "pose", "object") else emptySet()
        assertEquals("Wrong publication for the combined frame", expected, published)
    }

    private fun detector(type: String) =
        Class.forName("org.catrobat.catroid.camera.mlkitdetectors.${type}DetectorKt").kotlin

    private fun detectionClient(type: String): Any? = detector(type).java
        .getDeclaredMethod("get${type}DetectionClient").apply { isAccessible = true }.invoke(null)

    private fun languageIdentifier(): LanguageIdentifier =
        TextBlockUtil::class.java.getDeclaredField("languageIdentifierGoogle")
            .apply { isAccessible = true }.get(null) as LanguageIdentifier

    private fun checkDelivery(delivery: Delivery) = withTextScene { analyzer, original ->
        val values = mutableListOf<Any>()
        val listener = SensorCustomEventListener {
            if (it.sensor == Sensors.TEXT_FROM_CAMERA) values.add(it.value)
        }
        val previous = TextBlockUtil.getTextBlock(1)
        val value = "Recognized ${delivery.name}"
        VisualDetectionHandler.addListener(listener)
        try {
            recognizeFrame(analyzer, value) { transition(delivery, original) }
        } finally {
            VisualDetectionHandler.removeListener(listener)
        }
        val current = delivery == Delivery.CURRENT
        assertEquals("Text published by an obsolete frame", if (current) listOf(value) else emptyList(), values)
        assertEquals("Wrong text block", if (current) value else previous, TextBlockUtil.getTextBlock(1))
    }

    private fun withTextScene(others: Boolean = false, check: (ImageAnalysis.Analyzer, String) -> Unit) {
        val services = get<MobileServiceAvailability>(MobileServiceAvailability::class.java)
        assumeTrue(services.isGmsAvailable(CatroidApplication.getAppContext()))
        mockkConstructor(ImageAnalysis::class) {
            // Drive the real analyzer with a single synthetic frame, independent of what the camera sees.
            every { anyConstructed<ImageAnalysis>().setAnalyzer(any(), capture(capturedAnalyzer)) } just Runs
            val original = launchTextScene(others)
            check(capturedAnalyzer.captured, original)
        }
    }

    private fun launchTextScene(others: Boolean): String {
        val project = UiTestUtils.createDefaultTestProject("Text result")
        project.addScene(Scene("Idle", project).apply { addSprite(Sprite("Background")) })
        val script = UiTestUtils.getDefaultTestScript(project)
        val text = FormulaElement(FormulaElement.ElementType.SENSOR, Sensors.TEXT_FROM_CAMERA.name, null)
        script.addBrick(SayBubbleBrick().apply { setFormulaWithBrickField(Brick.BrickField.STRING, Formula(text)) })
        val started = ScriptEvaluationGateBrick.appendToScript(script)
        mockkStatic(SettingsFragment::class) {
            every { SettingsFragment.isAITextRecognitionSharedPreferenceEnabled(any()) } returns true
            every { SettingsFragment.isAIFaceDetectionSharedPreferenceEnabled(any()) } returns others
            every { SettingsFragment.isAIFaceNameDetectionSharedPreferenceEnabled(any()) } returns false
            every { SettingsFragment.isAIObjectDetectionSharedPreferenceEnabled(any()) } returns others
            every { SettingsFragment.isAIPoseDetectionSharedPreferenceEnabled(any()) } returns others
            activityRule.launchActivity()
            onView(withId(R.id.button_play)).perform(click())
            started.waitUntilEvaluated(10_000)
        }
        return project.defaultScene.name
    }

    private fun transition(delivery: Delivery, original: String) {
        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        val listener = StageActivity.stageListener
        if (delivery == Delivery.SWITCH) assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
        onMainThread {
            assertTrue(manager.isCameraActive)
            when (delivery) {
                Delivery.CURRENT -> Unit
                Delivery.SWITCH -> if (manager.isCameraFacingFront) {
                    manager.switchToBackCamera()
                } else {
                    manager.switchToFrontCamera()
                }
                Delivery.LEAVE, Delivery.RETURN -> onRenderThread { listener.transitionToScene("Idle") }
                Delivery.PAUSE, Delivery.RESUME -> manager.onStagePause()
                Delivery.DESTROY -> manager.destroy()
            }
        }
        if (delivery == Delivery.RETURN) onRenderThread { listener.transitionToScene(original) }
        onMainThread {
            if (delivery == Delivery.RESUME) manager.onStageResume()
            val inactive = delivery in setOf(Delivery.PAUSE, Delivery.LEAVE, Delivery.DESTROY)
            assertEquals(!inactive, manager.isCameraActive)
        }
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun recognizeFrame(
        analyzer: ImageAnalysis.Analyzer,
        value: String,
        beforeResult: () -> Unit = {}
    ) {
        val image = mockk<Image> {
            every { width } returns 480
            every { height } returns 320
        }
        val frame = mockk<ImageProxy>(relaxUnitFun = true)
        every { frame.image } returns image
        every { frame.imageInfo.rotationDegrees } returns 0
        val input = mockk<InputImage>()
        val task = TaskCompletionSource<Text>()
        val client = mockk<TextRecognizer>()
        mockkStatic(detector("Text")) {
            every { detectionClient("Text") } returns client
            every { client.process(input) } returns task.task
            mockkStatic(InputImage::class) {
                every { InputImage.fromMediaImage(image, 0) } returns input
                analyzer.analyze(frame)
            }
            verify(exactly = 1) { client.process(input) }
        }
        verify(exactly = 0) { frame.close() }
        beforeResult()
        val block = mockk<Text.TextBlock> {
            every { text } returns value
            every { boundingBox } returns null
        }
        val result = mockk<Text> {
            every { text } returns value
            every { textBlocks } returns listOf(block)
        }
        onMainThread { task.setResult(result) }
        onMainThread { verify(exactly = 1) { frame.close() } }
    }
}
