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
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers
import androidx.test.rule.GrantPermissionRule
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.CameraDistance
import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.camera.PreviewView
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.actions.CameraAction
import org.catrobat.catroid.content.actions.CameraBrickAction
import org.catrobat.catroid.content.actions.ChooseCameraAction
import org.catrobat.catroid.content.actions.FlashAction
import org.catrobat.catroid.content.actions.ScriptSequenceAction
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.CameraBrick
import org.catrobat.catroid.content.bricks.ChooseCameraBrick
import org.catrobat.catroid.content.bricks.FlashBrick
import org.catrobat.catroid.content.bricks.NoteBrick
import org.catrobat.catroid.content.bricks.SayBubbleBrick
import org.catrobat.catroid.content.bricks.SceneStartBrick
import org.catrobat.catroid.content.bricks.SceneTransitionBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.Functions
import org.catrobat.catroid.formulaeditor.Sensors
import org.catrobat.catroid.formulaeditor.function.TextBlockFunctionProvider
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageLifeCycleController
import org.catrobat.catroid.testsuites.annotations.Cat.AppUi
import org.catrobat.catroid.testsuites.annotations.Cat.Quarantine
import org.catrobat.catroid.testsuites.annotations.Level.Functional
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.dialogs.FormulaEditorComputeDialog
import org.catrobat.catroid.uiespresso.formulaeditor.utils.FormulaEditorWrapper
import org.catrobat.catroid.uiespresso.stage.utils.ScriptEvaluationGateBrick
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.junit.Assert
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class CameraResourceTest {
    @get:Rule
    val baseActivityTestRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_SCRIPTS
    )

    @get:Rule
    val runtimePermissionRule: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    @Category(AppUi::class, Functional::class, Quarantine::class)
    @Test
    fun cameraResourceNotUsedTest() {
        val script = UiTestUtils.createProjectAndGetStartScript("cameraResourceNotUsed")
        val lastBrickInScript = ScriptEvaluationGateBrick.appendToScript(script)

        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        lastBrickInScript.waitUntilEvaluated(3000)

        Assert.assertNull(StageActivity.getActiveCameraManager())
    }

    @Category(AppUi::class, Functional::class, Quarantine::class)
    @Test
    fun cameraOnTest() {
        val script = UiTestUtils.createProjectAndGetStartScript("cameraOnTest").also {
            it.addBrick(CameraBrick(ON))
        }
        val lastBrickInScript = ScriptEvaluationGateBrick.appendToScript(script)

        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        lastBrickInScript.waitUntilEvaluated(3000)

        assertTrue(StageActivity.getActiveCameraManager().isCameraActive)
        assertTrue(StageActivity.getActiveCameraManager().isCameraFacingFront)
    }

    @Category(AppUi::class, Functional::class, Quarantine::class)
    @Test
    fun cameraStagePausedTest() {
        val script = UiTestUtils.createProjectAndGetStartScript("cameraStagePausedTest").also {
            it.addBrick(CameraBrick(ON))
        }
        val lastBrickInScript = ScriptEvaluationGateBrick.appendToScript(script)

        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        lastBrickInScript.waitUntilEvaluated(3000)

        Espresso.pressBack()
        assertFalse(StageActivity.getActiveCameraManager().isCameraActive)
    }

    @Category(AppUi::class, Functional::class, Quarantine::class)
    @Test
    fun cameraOffTest() {
        val script = UiTestUtils.createProjectAndGetStartScript("cameraOffTest").also {
            it.addBrick(CameraBrick(!ON))
        }
        val lastBrickInScript = ScriptEvaluationGateBrick.appendToScript(script)

        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        lastBrickInScript.waitUntilEvaluated(3000)

        assertFalse(StageActivity.getActiveCameraManager().isCameraActive)
    }

    @Category(AppUi::class, Functional::class, Quarantine::class)
    @Test
    fun cameraFacingFrontTest() {
        val script = UiTestUtils.createProjectAndGetStartScript("cameraFacingFrontTest").also {
            it.addBrick(ChooseCameraBrick(FRONT))
            it.addBrick(CameraBrick(ON))
        }
        val lastBrickInScript = ScriptEvaluationGateBrick.appendToScript(script)

        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        lastBrickInScript.waitUntilEvaluated(3000)

        assertTrue(StageActivity.getActiveCameraManager().isCameraActive)
        assertTrue(StageActivity.getActiveCameraManager().isCameraFacingFront)
    }

    @Category(AppUi::class, Functional::class, Quarantine::class)
    @Test
    fun cameraFacingBackTest() {
        val script = UiTestUtils.createProjectAndGetStartScript("cameraFacingBackTest").also {
            it.addBrick(ChooseCameraBrick(!FRONT))
            it.addBrick(CameraBrick(ON))
        }
        val lastBrickInScript = ScriptEvaluationGateBrick.appendToScript(script)

        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        lastBrickInScript.waitUntilEvaluated(3000)

        assertTrue(StageActivity.getActiveCameraManager().isCameraActive)
        assertFalse(StageActivity.getActiveCameraManager().isCameraFacingFront)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun changingScenesReleasesTheCameraUsedOnlyForTheFlashlight() {
        val project = UiTestUtils.createDefaultTestProject("flashlightSceneTransition")
        val nextScene = Scene("Without flashlight", project)
        val nextScript = StartScript()
        nextScene.addSprite(Sprite("Background").apply { addScript(nextScript) })
        project.addScene(nextScene)
        val gate = ScriptEvaluationGateBrick.appendToScript(nextScript)
        UiTestUtils.getDefaultTestScript(project).apply {
            addBrick(FlashBrick())
            addBrick(SceneTransitionBrick(nextScene.name))
        }

        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        gate.waitUntilEvaluated(10_000)

        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        assertFalse(manager.flashOn)
        assertFalse(manager.isCameraActive)
        val provider = cameraProvider()
        val lens = if (manager.isCameraFacingFront) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        awaitState(provider, lens, CameraState.Type.CLOSED)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun pendingFlashWaitsUntilItsSceneContinues() {
        launchCameraScenes("pendingFlash").checkPendingFlash()
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun stageResumeDoesNotReopenTheOutgoingPreview() {
        launchCameraScenes().checkResumeBeforeCleanup(CameraBrickAction().apply { active = ON })
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun stageResumeDoesNotReactivateTheOutgoingFlash() {
        launchCameraScenes().checkResumeBeforeCleanup(FlashAction().apply { flashOn = true })
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringPreviewBindKeepsTheCameraInactive() {
        launchCameraScenes().checkExitDuringBind(CameraBrickAction().apply { active = ON })
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringFlashBindKeepsTheTorchOff() {
        launchCameraScenes().checkExitDuringBind(FlashAction().apply { flashOn = true })
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringPreviewRestorationKeepsTheCameraInactive() {
        launchCameraScenes().checkExitDuringBind(CameraBrickAction().apply { active = ON }, BindSource.RESTORE)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringFlashRestorationKeepsTheTorchOff() {
        launchCameraScenes().checkExitDuringBind(FlashAction().apply { flashOn = true }, BindSource.RESTORE)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringFlashLensSwitchDoesNotRequestTheTorch() {
        launchCameraScenes().checkExitDuringBind(FlashAction().apply { flashOn = true }, BindSource.LENS_SWITCH)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringLensSwitchDoesNotBindAnActivePreview() {
        launchCameraScenes().checkExitDuringBind(ChooseCameraAction().apply { setBackCamera() }, BindSource.LENS_SWITCH)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun delayedFrontSelectionCannotOverrideAnotherScenesBackCamera() =
        launchCameraScenes().checkLaterLens(ChooseCameraAction().apply { setBackCamera() }, expectFront = false)

    @Category(AppUi::class, Functional::class)
    @Test
    fun delayedBackSelectionCannotOverrideAnotherScenesFrontCamera() =
        launchCameraScenes().checkLaterLens(ChooseCameraAction().apply { setFrontCamera() }, expectFront = true)

    @Category(AppUi::class, Functional::class)
    @Test
    fun delayedFrontSelectionCannotOverrideAnotherScenesFlashLens() =
        launchCameraScenes().checkLaterLens(FlashAction().apply { flashOn = true }, expectFront = false)

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringPreviewStartStopsTheCameraBeforeCleanup() =
        launchCameraScenes().checkExitDuringStart(CameraBrickAction().apply { active = ON }, Activation.BRICK)

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringFlashStartStopsTheCameraBeforeCleanup() =
        launchCameraScenes().checkExitDuringStart(FlashAction().apply { flashOn = true }, Activation.BRICK)

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringPreviewResumeStopsTheCameraBeforeCleanup() =
        launchCameraScenes().checkExitDuringStart(CameraBrickAction().apply { active = ON }, Activation.STAGE_RESUME)

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringFlashResumeStopsTheCameraBeforeCleanup() =
        launchCameraScenes().checkExitDuringStart(FlashAction().apply { flashOn = true }, Activation.STAGE_RESUME)

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringPreviewRestoreStopsTheCameraBeforeCleanup() =
        launchCameraScenes().checkExitDuringStart(CameraBrickAction().apply { active = ON }, Activation.SCENE_RESTORE)

    @Category(AppUi::class, Functional::class)
    @Test
    fun leavingDuringFlashRestoreStopsTheCameraBeforeCleanup() =
        launchCameraScenes().checkExitDuringStart(FlashAction().apply { flashOn = true }, Activation.SCENE_RESTORE)

    @Category(AppUi::class, Functional::class)
    @Test
    fun textFormulasDoNotRestartDetectionAfterCameraDestruction() {
        launchCameraScenes().checkTextDetectionAfterDestruction()
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun failedPreviewBindDiscardsQueuedLensChange() {
        launchCameraScenes().checkFailedBind(CameraBrickAction().apply { active = ON })
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun failedFlashBindDiscardsQueuedLensChange() {
        launchCameraScenes().checkFailedBind(FlashAction().apply { flashOn = true })
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun cameraOnWaitsForPreviewAfterRapidSceneReturn() {
        launchCameraScenes().checkRapidSceneReturn(CameraBrickAction().apply { active = ON }) { it.previewVisible }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun flashOnWaitsForTorchAfterRapidSceneReturn() {
        launchCameraScenes().checkRapidSceneReturn(FlashAction().apply { flashOn = true }) { it.flashOn }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun deferredPreviewCannotOverrideLaterCameraOff() {
        launchCameraScenes().checkCommandOrder(
            CameraBrickAction().apply { active = ON },
            CameraBrickAction().apply { active = !ON }
        )
        assertFalse("Deferred preview overrode camera off", StageActivity.getActiveCameraManager().previewVisible)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun deferredFlashCannotOverrideLaterFlashOff() {
        launchCameraScenes().checkCommandOrder(
            FlashAction().apply { flashOn = true },
            FlashAction().apply { flashOn = false }
        )
        assertFalse("Deferred flashlight overrode flash off", StageActivity.getActiveCameraManager().flashOn)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun deferredFrontCameraCannotOverrideLaterBackCamera() {
        launchCameraScenes().checkCommandOrder(
            ChooseCameraAction().apply { setFrontCamera() },
            ChooseCameraAction().apply { setBackCamera() }
        )
        assertFalse("Deferred lens overrode back camera", StageActivity.getActiveCameraManager().isCameraFacingFront)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun deferredFrontCameraCannotOverrideLaterFlashOn() {
        val provider = cameraProvider()
        requireRearFlashOnly(provider)

        launchCameraScenes().checkCommandOrder(
            ChooseCameraAction().apply { setFrontCamera() },
            FlashAction().apply { flashOn = true }
        )
        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        assertTrue(manager.flashOn)
        assertFalse("Deferred front camera overrode the flash lens", manager.isCameraFacingFront)
        awaitState(provider, CameraSelector.DEFAULT_BACK_CAMERA, CameraState.Type.OPEN)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun pendingCameraOffPreventsPreviewRestoration() {
        launchCameraScenes().checkDeferredOff(
            CameraBrickAction().apply { active = ON },
            CameraBrickAction().apply { active = !ON }
        ) {
            it.previewVisible
        }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun pendingFlashOffPreventsTorchRestoration() {
        launchCameraScenes().checkDeferredOff(
            FlashAction().apply { flashOn = true },
            FlashAction().apply { flashOn = false }
        ) {
            it.flashOn
        }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun cameraOffPreventsLensSwitchBeforeSceneCleanup() {
        launchCameraScenes().checkLensAfterOff(
            CameraBrickAction().apply { active = ON },
            CameraBrickAction().apply { active = !ON }
        ) { it.previewVisible }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun flashOffPreventsLensSwitchBeforeSceneCleanup() {
        launchCameraScenes().checkLensAfterOff(
            FlashAction().apply { flashOn = true },
            FlashAction().apply { flashOn = false }
        ) { it.flashOn }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun scriptWaitsForPreviewWhenCameraBrickAlreadyFinished() {
        launchCameraScenes().checkFollowingBrick(CameraBrickAction().apply { active = ON }) { it.previewVisible }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun scriptWaitsForTorchWhenFlashBrickAlreadyFinished() {
        launchCameraScenes().checkFollowingBrick(FlashAction().apply { flashOn = true }) { it.flashOn }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun rapidSceneChangesKeepThePreviewWithItsOriginalScene() {
        val project = UiTestUtils.createDefaultTestProject("rapidCameraScenes")
        val original = project.defaultScene.name
        val second = Scene("Second", project).apply { addSprite(Sprite("Background")) }
        val third = Scene("Third", project).apply { addSprite(Sprite("Background")) }
        project.addScene(second)
        project.addScene(third)
        val script = UiTestUtils.getDefaultTestScript(project)
        script.addBrick(CameraBrick(ON))
        val ready = ScriptEvaluationGateBrick.appendToScript(script)
        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        ready.waitUntilEvaluated(10_000)

        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        val listener = StageActivity.stageListener
        assertTrue(manager.isCameraActive)
        // Leave the second scene before the UI thread can pause the original preview.
        onMainThread {
            onRenderThread { listener.transitionToScene(second.name) }
            onRenderThread { listener.transitionToScene(third.name) }
        }
        onMainThread { assertFalse(manager.isCameraActive) }
        onRenderThread { listener.transitionToScene(second.name) }
        onMainThread { assertFalse("The second scene never requested a preview", manager.isCameraActive) }

        // The reverse ordering must also work. Back up the original before its resume runs.
        onMainThread {
            onRenderThread { listener.transitionToScene(original) }
            onRenderThread { listener.transitionToScene(third.name) }
        }
        onMainThread { assertFalse(manager.isCameraActive) }
        onRenderThread { listener.transitionToScene(original) }
        onMainThread { assertTrue("The original scene lost its preview", manager.isCameraActive) }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun continuingAStartedSceneRestoresFaceDetectionWithoutAPreview() {
        val faceX = FormulaElement(FormulaElement.ElementType.SENSOR, Sensors.FACE_X.name, null)
        checkAnalysisAcrossScenes("continueFaceDetection", faceX)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun continuingAStartedSceneRestoresTextBlockDetectionWithoutAPreview() {
        val textX = FormulaElement(FormulaElement.ElementType.FUNCTION, Functions.TEXT_BLOCK_X.name, null)
        textX.setLeftChild(FormulaElement(FormulaElement.ElementType.NUMBER, "1", null))
        checkAnalysisAcrossScenes("continueTextDetection", textX)
    }

    private fun checkAnalysisAcrossScenes(projectName: String, element: FormulaElement) {
        val project = UiTestUtils.createDefaultTestProject(projectName)
        val firstScene = project.defaultScene.name
        val sensorScene = Scene("Detection", project)
        val script = StartScript()
        sensorScene.addSprite(Sprite("Background").apply { addScript(script) })
        project.addScene(sensorScene)
        UiTestUtils.getDefaultTestScript(project).addBrick(SceneStartBrick(sensorScene.name))
        script.addBrick(SayBubbleBrick().apply { setFormulaWithBrickField(Brick.BrickField.STRING, Formula(element)) })
        val ready = ScriptEvaluationGateBrick.appendToScript(script)

        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        ready.waitUntilEvaluated(10_000)

        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        val listener = StageActivity.stageListener
        val sensorRun = listener.sceneRun
        onMainThread {
            assertTrue(manager.detectionOn)
            assertFalse(manager.previewVisible)
            assertTrue(manager.isCameraActive)
        }
        onRenderThread { listener.transitionToScene(firstScene) }
        onMainThread { Assert.assertNotSame(sensorRun, listener.sceneRun) }
        onRenderThread { listener.transitionToScene(sensorScene.name) }
        onMainThread {
            Assert.assertSame(sensorRun, listener.sceneRun)
            assertFalse(manager.previewVisible)
            assertTrue("Continuing the sensor scene must resume camera analysis", manager.isCameraActive)
        }
        onRenderThread { listener.transitionToScene(firstScene) }
        onMainThread { assertFalse("The first scene has no camera sensor", manager.isCameraActive) }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun queuedCameraOnKeepsTheCameraInactiveUntilStageResume() {
        val script = UiTestUtils.createProjectAndGetStartScript("queuedCameraOn")
        script.addBrick(CameraBrick(!ON))
        val ready = ScriptEvaluationGateBrick.appendToScript(script)
        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        ready.waitUntilEvaluated(10_000)

        val stage = checkNotNull(StageActivity.activeStageActivity.get())
        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        val cameraOn = CameraBrickAction().apply { active = ON }
        assertFalse(manager.isCameraActive)
        try {
            // Pause in the same UI turn so the posted camera brick runs after stagePause.
            onMainThread {
                onRenderThread { assertFalse(cameraOn.act(0f)) }
                StageLifeCycleController.stagePause(stage)
                Assert.assertEquals(Lifecycle.State.CREATED, manager.getLifecycle().currentState)
            }
            onMainThread {
                assertTrue("The queued preview request must have run", manager.previewVisible)
                Assert.assertEquals(Lifecycle.State.CREATED, manager.getLifecycle().currentState)
                assertFalse(manager.isCameraActive)
            }
        } finally {
            onMainThread { StageLifeCycleController.stageResume(stage) }
        }
        assertTrue(manager.isCameraActive)
        onRenderThread { assertTrue(cameraOn.act(0f)) }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun queuedSceneResumeCannotUndoStagePause() {
        val script = UiTestUtils.createProjectAndGetStartScript("queuedSceneResume")
        script.addBrick(CameraBrick(ON))
        val ready = ScriptEvaluationGateBrick.appendToScript(script)
        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        ready.waitUntilEvaluated(10_000)

        val stage = checkNotNull(StageActivity.activeStageActivity.get())
        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        assertTrue(manager.isCameraActive)
        try {
            onMainThread {
                onRenderThread { manager.resume() }
                StageLifeCycleController.stagePause(stage)
            }
            onMainThread {
                Assert.assertEquals(Lifecycle.State.CREATED, manager.getLifecycle().currentState)
                assertFalse(manager.isCameraActive)
            }
        } finally {
            onMainThread { StageLifeCycleController.stageResume(stage) }
        }
        assertTrue(manager.isCameraActive)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun cameraDistanceExpiresBeforeQueuedPreviewCleanup() {
        val project = UiTestUtils.createDefaultTestProject("sceneDistance")
        val original = project.defaultScene.name
        val other = Scene("Other", project).apply { addSprite(Sprite("Background")) }
        project.addScene(other)
        val script = UiTestUtils.getDefaultTestScript(project)
        script.addBrick(CameraBrick(ON))
        val distance = FormulaElement(FormulaElement.ElementType.FUNCTION, Functions.CAMERA_DISTANCE_AT_XY.name, null)
        distance.setLeftChild(FormulaElement(FormulaElement.ElementType.NUMBER, "0", null))
        distance.setRightChild(FormulaElement(FormulaElement.ElementType.NUMBER, "0", null))
        script.addBrick(NoteBrick(Formula(distance)))
        val ready = ScriptEvaluationGateBrick.appendToScript(script)

        // Supply a cached reading even on lenses without calibrated autofocus.
        mockkConstructor(CameraDistance::class) {
            every { anyConstructed<CameraDistance>().distanceAt(any(), 0.0, 0.0) } returns 25.0
            baseActivityTestRule.launchActivity()
            onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
            ready.waitUntilEvaluated(10_000)
            val manager = checkNotNull(StageActivity.getActiveCameraManager())
            val listener = StageActivity.stageListener
            onMainThread {
                onRenderThread {
                    Assert.assertEquals(25.0, manager.distanceAt(0.0, 0.0), 0.0)
                    listener.transitionToScene(other.name)
                    Assert.assertEquals(
                        "The other scene must not read the old preview", -1.0, manager.distanceAt(0.0, 0.0), 0.0
                    )
                    assertFalse(manager.previewVisible)
                    assertFalse(manager.isCameraActive)
                    listener.transitionToScene(original)
                    Assert.assertEquals(
                        "The restored preview has not been rebound yet", -1.0, manager.distanceAt(0.0, 0.0), 0.0
                    )
                }
            }
            onMainThread {
                assertTrue(manager.previewVisible)
                Assert.assertEquals(25.0, manager.distanceAt(0.0, 0.0), 0.0)
            }
        }
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun cameraDistanceFollowsTheVisiblePreviewAndStopsWithIt() {
        val script = UiTestUtils.createProjectAndGetStartScript("cameraDistance")
        val distance = FormulaElement(FormulaElement.ElementType.FUNCTION, Functions.CAMERA_DISTANCE_AT_XY.name, null)
        distance.setLeftChild(FormulaElement(FormulaElement.ElementType.NUMBER, "0", null))
        distance.setRightChild(FormulaElement(FormulaElement.ElementType.NUMBER, "0", null))
        script.addBrick(CameraBrick(ON))
        script.addBrick(SayBubbleBrick().apply {
            setFormulaWithBrickField(Brick.BrickField.STRING, Formula(distance))
        })
        val gate = ScriptEvaluationGateBrick.appendToScript(script)
        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        gate.waitUntilEvaluated(10_000)

        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        assertTrue(manager.previewVisible)
        assertTrue(manager.isCameraActive)
        Assert.assertEquals(-1.0, manager.distanceAt(Double.NaN, 0.0), 0.0)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            if (manager.hasBackCamera && manager.hasFrontCamera) {
                manager.switchToBackCamera()
                assertFalse(manager.isCameraFacingFront)
                Assert.assertEquals(-1.0, manager.distanceAt(0.0, 0.0), 0.0)
            }
            manager.stopPreview()
            assertFalse(manager.previewVisible)
            if (manager.hasFrontCamera) manager.switchToFrontCamera()
        }
        assertFalse(manager.isCameraActive)
        assertFalse(manager.detectionOn)
        Assert.assertEquals(-1.0, manager.distanceAt(0.0, 0.0), 0.0)
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun computeDialogOpensSwitchesAndReleasesItsCamera() {
        val script = UiTestUtils.createProjectAndGetStartScript("computeCameraDistance")
        val element = FormulaElement(FormulaElement.ElementType.FUNCTION, Functions.CAMERA_DISTANCE_AT_XY.name, null)
        element.setLeftChild(FormulaElement(FormulaElement.ElementType.NUMBER, "0", null))
        element.setRightChild(FormulaElement(FormulaElement.ElementType.NUMBER, "0", null))
        script.addBrick(NoteBrick(Formula(element)))
        baseActivityTestRule.launchActivity()
        val provider = cameraProvider()
        val rear = CameraSelector.DEFAULT_BACK_CAMERA
        val front = CameraSelector.DEFAULT_FRONT_CAMERA
        var selected = if (provider.hasCamera(rear)) rear else front
        onView(ViewMatchers.withId(R.id.brick_note_edit_text)).perform(ViewActions.click())
        FormulaEditorWrapper.onFormulaEditor().performClickOn(FormulaEditorWrapper.Control.COMPUTE)
        onView(ViewMatchers.withId(R.id.compute_camera_preview)).check(matches(ViewMatchers.isDisplayed()))
        awaitState(provider, selected, CameraState.Type.OPEN)
        if (provider.hasCamera(rear) && provider.hasCamera(front)) {
            onView(ViewMatchers.withId(R.id.compute_camera_switch)).perform(ViewActions.click())
            awaitState(provider, rear, CameraState.Type.CLOSED)
            selected = front
            awaitState(provider, selected, CameraState.Type.OPEN)
        }
        Espresso.pressBack()
        awaitState(provider, selected, CameraState.Type.CLOSED)
        Assert.assertNull(StageActivity.getActiveCameraManager())
    }

    @Category(AppUi::class, Functional::class)
    @Test
    fun landscapeComputeUsesTheWrappedHostAndKeepsThePreviewUpright() {
        val project = UiTestUtils.createDefaultTestProject("landscapeCameraDistance")
        project.xmlHeader.virtualScreenWidth = 1920
        project.xmlHeader.virtualScreenHeight = 1080
        project.xmlHeader.setlandscapeMode(true)
        val scope = Scope(project, UiTestUtils.getDefaultTestSprite(project), null)
        baseActivityTestRule.launchActivity()
        val provider = cameraProvider()
        val rear = CameraSelector.DEFAULT_BACK_CAMERA
        val selected = if (provider.hasCamera(rear)) rear else CameraSelector.DEFAULT_FRONT_CAMERA
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var dialog: FormulaEditorComputeDialog
        lateinit var surface: SurfaceView
        instrumentation.runOnMainSync {
            val context = ContextThemeWrapper(baseActivityTestRule.activity, R.style.Catroid)
            dialog = FormulaEditorComputeDialog(context, scope)
            val element = FormulaElement(FormulaElement.ElementType.FUNCTION, Functions.CAMERA_DISTANCE_AT_XY.name, null)
            element.setLeftChild(FormulaElement(FormulaElement.ElementType.NUMBER, "480", null))
            element.setRightChild(FormulaElement(FormulaElement.ElementType.NUMBER, "-270", null))
            dialog.setFormula(Formula(element))
            dialog.create()
            // Delay the drawing surface until CameraX has opened the camera.
            surface = checkNotNull(dialog.findViewById<PreviewView>(R.id.compute_camera_preview)).surfaceView
            surface.visibility = View.INVISIBLE
            dialog.show()
        }
        try {
            awaitState(provider, selected, CameraState.Type.OPEN)
            instrumentation.runOnMainSync { surface.visibility = View.VISIBLE }
            awaitPreviewFrame(surface)
            onView(ViewMatchers.withId(R.id.compute_camera_preview)).inRoot(isDialog()).check { view, error ->
                if (error != null) throw error
                val display = view.resources.displayMetrics
                val screenAspect = display.widthPixels.toDouble() / display.heightPixels
                Assert.assertEquals(screenAspect, view.width.toDouble() / view.height, 0.01)
            }
            onView(ViewMatchers.withId(R.id.formula_editor_compute_dialog_textview)).inRoot(isDialog())
                .check(matches(ViewMatchers.isDisplayed()))
        } finally {
            instrumentation.runOnMainSync { dialog.dismiss() }
        }
        awaitState(provider, selected, CameraState.Type.CLOSED)
    }

    // An open camera or a visible view alone does not mean the preview has received a frame.
    private fun awaitPreviewFrame(surface: SurfaceView) {
        val frame = CountDownLatch(1)
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val handler = Handler(Looper.getMainLooper())
        val probe = object : Runnable, PixelCopy.OnPixelCopyFinishedListener {
            override fun run() {
                if (!surface.isAttachedToWindow) return
                if (surface.holder.surface.isValid) {
                    PixelCopy.request(surface, pixel, this, handler)
                } else {
                    handler.postDelayed(this, FRAME_RETRY_MS)
                }
            }

            override fun onPixelCopyFinished(result: Int) {
                if (result == PixelCopy.SUCCESS) {
                    frame.countDown()
                } else {
                    handler.postDelayed(this, FRAME_RETRY_MS)
                }
            }
        }
        handler.post(probe)
        try {
            assertTrue("No camera frame on the delayed surface", frame.await(10, TimeUnit.SECONDS))
        } finally {
            handler.removeCallbacks(probe)
        }
    }

    companion object {
        private const val FRAME_RETRY_MS = 100L
        private const val FRONT = true
        private const val ON = true
    }
}

private fun CameraResourceTest.launchCameraScenes(projectName: String = "rapidSceneReturn"): CameraScenes {
    val project = UiTestUtils.createDefaultTestProject(projectName)
    val original = project.defaultScene.name
    val other = Scene("Other", project).apply { addSprite(Sprite("Background")) }
    project.addScene(other)
    val script = UiTestUtils.getDefaultTestScript(project)
    script.addBrick(CameraBrick(false))
    val ready = ScriptEvaluationGateBrick.appendToScript(script)
    baseActivityTestRule.launchActivity()
    onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
    ready.waitUntilEvaluated(10_000)
    return CameraScenes(original, other.name)
}

private enum class Activation { BRICK, STAGE_RESUME, SCENE_RESTORE }

private enum class BindSource { BRICK, RESTORE, LENS_SWITCH }

private class CameraScenes(private val original: String, private val other: String) {
    private val listener = StageActivity.stageListener
    private val manager = checkNotNull(StageActivity.getActiveCameraManager())

    fun checkPendingFlash() {
        val flash = FlashAction().apply { flashOn = true }
        // A second script can change scenes in the frame that posted the flash request.
        onMainThread {
            onRenderThread {
                assertFalse(flash.act(0f))
                listener.transitionToScene(other)
            }
        }
        onMainThread {
            assertFalse("The next scene must not inherit a pending flash", manager.flashOn)
            onRenderThread {
                listener.transitionToScene(original)
                assertFalse(flash.act(0f))
            }
        }
        onMainThread { assertTrue(manager.flashOn) }
        onRenderThread { assertTrue(flash.act(0f)) }

        // Once committed, the flash belongs to the original scene's backup.
        onRenderThread { listener.transitionToScene(other) }
        onMainThread { assertFalse(manager.flashOn) }
        onRenderThread { listener.transitionToScene(original) }
        onMainThread { assertTrue(manager.flashOn) }
    }

    fun checkLaterLens(later: CameraAction, expectFront: Boolean) {
        val provider = cameraProvider()
        requireBothLenses(provider, later)
        val preview = CameraBrickAction().apply { active = true }
        val first = ChooseCameraAction().apply {
            if (expectFront) setBackCamera() else setFrontCamera()
        }
        onMainThread {
            onRenderThread { assertFalse(preview.act(0f)) }
        }
        // The first callback will run after its script has left the scene.
        onMainThread {
            assertTrue(manager.previewVisible)
            onRenderThread {
                assertTrue(preview.act(0f))
                assertFalse(first.act(0f))
                listener.transitionToScene(other)
            }
        }
        onMainThread {
            onRenderThread { assertFalse(later.act(0f)) }
        }
        onMainThread {
            Assert.assertEquals(expectFront, manager.isCameraFacingFront)
            if (later is FlashAction) assertTrue(manager.flashOn)
            onRenderThread {
                assertTrue(later.act(0f))
                listener.transitionToScene(original)
            }
        }
        // Give the suspended selector its retry, then check what the next brick sees.
        onMainThread { onRenderThread { first.act(0f) } }
        onMainThread {
            onRenderThread { assertTrue(first.act(0f)) }
            assertTrue(manager.previewVisible)
            assertTrue(manager.isCameraActive)
            assertFalse(manager.flashOn)
            Assert.assertEquals("Older scene changed the selected lens", expectFront, manager.isCameraFacingFront)
        }
    }

    fun checkExitDuringStart(action: CameraAction, activation: Activation) {
        if (action is FlashAction) assumeTrue(manager.hasFlash)
        prepareActivation(action, activation)
        val leave = FutureTask { onRenderThread { listener.transitionToScene(other) } }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) leave.run()
        }
        val beforeCleanup = FutureTask { manager.getLifecycle().currentState }
        try {
            onMainThread {
                Assert.assertEquals(Lifecycle.State.CREATED, manager.getLifecycle().currentState)
                manager.getLifecycle().addObserver(observer)
                when (activation) {
                    Activation.BRICK -> onRenderThread { assertFalse(action.act(0f)) }
                    Activation.SCENE_RESTORE -> onRenderThread { listener.transitionToScene(original) }
                    Activation.STAGE_RESUME -> manager.onStageResume()
                }
                // Resume runs inline. For posted work, sample between activation and the exit it queues.
                if (activation == Activation.STAGE_RESUME) {
                    beforeCleanup.run()
                } else {
                    Handler(Looper.getMainLooper()).post(beforeCleanup)
                }
            }
            leave.get(5, TimeUnit.SECONDS)
            Assert.assertEquals(
                "Outgoing camera stayed active after ON_START",
                Lifecycle.State.CREATED,
                beforeCleanup.get(5, TimeUnit.SECONDS)
            )
        } finally {
            onMainThread { manager.getLifecycle().removeObserver(observer) }
        }
        onMainThread {
            assertFalse(manager.isCameraActive)
            assertFalse(manager.flashOn)
            onRenderThread { listener.transitionToScene(original) }
        }
        onMainThread {
            assertTrue(manager.isCameraActive)
            assertTrue(if (action is FlashAction) manager.flashOn else manager.previewVisible)
            onRenderThread { assertTrue(action.act(0f)) }
        }
    }

    private fun prepareActivation(action: CameraAction, activation: Activation) {
        if (activation == Activation.BRICK) {
            onMainThread { manager.pause() }
            return
        }
        onMainThread {
            onRenderThread { assertFalse(action.act(0f)) }
        }
        onMainThread {
            assertTrue(manager.isCameraActive)
            onRenderThread { assertTrue(action.act(0f)) }
            if (activation == Activation.STAGE_RESUME) {
                manager.onStagePause()
            } else {
                onRenderThread { listener.transitionToScene(other) }
            }
        }
    }

    fun checkExitDuringBind(action: CameraAction, source: BindSource = BindSource.BRICK) {
        if (action is FlashAction) assumeTrue(manager.hasFlash)
        val provider = cameraProvider()
        if (source == BindSource.LENS_SWITCH) requireBothLenses(provider, action)
        prepareBind(action, source)
        val torchRequests = mutableListOf<Boolean>()
        val control = mockk<CameraControl>()
        every { control.enableTorch(capture(torchRequests)) } returns mockk()
        val beforeCleanup = FutureTask { manager.getLifecycle().currentState }
        var stateAtBind: Lifecycle.State? = null
        val preview = slot<Preview>()
        mockkObject(provider) {
            every { provider.bindToLifecycle(manager, any<CameraSelector>(), capture(preview)) } answers {
                // CameraX can activate an already-started owner inside bindToLifecycle itself.
                if (action is ChooseCameraAction) onRenderThread { listener.transitionToScene(original) }
                val bound = callOriginal()
                stateAtBind = manager.getLifecycle().currentState
                if (action !is ChooseCameraAction) onRenderThread { listener.transitionToScene(original) }
                object : Camera by bound {
                    override fun getCameraControl() = control
                }
            }
            onMainThread {
                onRenderThread {
                    if (source == BindSource.RESTORE) {
                        listener.transitionToScene(other)
                    } else {
                        assertFalse(action.act(0f))
                    }
                }
                // Sample after the bind, before the exit can run its cleanup.
                Handler(Looper.getMainLooper()).post(beforeCleanup)
            }
            val stateAfterBind = beforeCleanup.get(5, TimeUnit.SECONDS)
            onMainThread {
                assertFalse(manager.isCameraActive)
                assertFalse(manager.flashOn)
                assertFalse("Outgoing preview still bound in the idle scene", provider.isBound(preview.captured))
                Assert.assertEquals(
                    "Preview left visible in the idle scene", View.INVISIBLE, manager.previewView.visibility
                )
            }
            verify(exactly = 1) { provider.bindToLifecycle(manager, any<CameraSelector>(), any<Preview>()) }
            if (action is ChooseCameraAction) {
                Assert.assertEquals("CameraX bound an active outgoing preview", Lifecycle.State.CREATED, stateAtBind)
            }
            Assert.assertEquals("Requested torch after scene exit", 0, torchRequests.count { it })
            Assert.assertEquals(
                "Activated the outgoing camera after the scene changed", Lifecycle.State.CREATED, stateAfterBind
            )
        }
        checkReturnedScene(action, source)
    }

    private fun checkReturnedScene(action: CameraAction, source: BindSource) {
        onRenderThread { listener.transitionToScene(other) }
        onMainThread {
            assertTrue(manager.isCameraActive)
            if (action is FlashAction) assertTrue(manager.flashOn)
            if (action !is FlashAction || source == BindSource.LENS_SWITCH) assertTrue(manager.previewVisible)
            if (source == BindSource.LENS_SWITCH) assertFalse(manager.isCameraFacingFront)
            onRenderThread { assertTrue(action.act(0f)) }
        }
    }

    private fun requireBothLenses(provider: ProcessCameraProvider, action: CameraAction) {
        assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
        if (action is FlashAction) {
            requireRearFlashOnly(provider)
        }
    }

    private fun prepareBind(action: CameraAction, source: BindSource) {
        val initial = when (source) {
            BindSource.BRICK -> null
            BindSource.RESTORE -> action
            BindSource.LENS_SWITCH -> CameraBrickAction().apply { active = true }
        }
        onRenderThread { listener.transitionToScene(other) }
        onMainThread {
            Assert.assertEquals(Lifecycle.State.CREATED, manager.getLifecycle().currentState)
            if (source == BindSource.LENS_SWITCH) {
                manager.switchToFrontCamera()
            } else if (action is FlashAction) {
                manager.switchToBackCamera()
            }
            if (initial != null) onRenderThread { assertFalse(initial.act(0f)) }
        }
        if (initial == null) return
        onMainThread {
            assertTrue(manager.isCameraActive)
            if (source == BindSource.LENS_SWITCH) {
                assertTrue(manager.previewVisible)
                assertTrue(manager.isCameraFacingFront)
            }
            onRenderThread {
                assertTrue(initial.act(0f))
                if (source == BindSource.RESTORE) listener.transitionToScene(original)
            }
        }
        if (source == BindSource.RESTORE) {
            onMainThread { assertFalse(manager.isCameraActive) }
        }
    }

    fun checkTextDetectionAfterDestruction() {
        val formulas = TextBlockFunctionProvider()
        assertFalse(manager.detectionOn)
        onRenderThread { formulas.interpretFunctionTextBlock(1.0) }
        onMainThread {
            assertTrue("A live camera should initialize detection on demand", manager.detectionOn)
            manager.destroy()
            assertFalse(manager.detectionOn)
            // The renderer reads previewVisible every frame. Install the spy between frames.
            onRenderThread { mockkObject(manager) }
        }
        try {
            onRenderThread {
                formulas.interpretFunctionTextBlock(1.0)
                formulas.interpretFunctionTextBlockLanguage(1.0)
            }
            // Both reads have posted any work before this UI turn.
            onMainThread { Assert.assertEquals(Lifecycle.State.DESTROYED, manager.getLifecycle().currentState) }
            verify(exactly = 0) { manager.startDetection() }
        } finally {
            onMainThread { onRenderThread { unmockkObject(manager) } }
        }
    }

    fun checkFailedBind(turnOn: CameraAction) {
        assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
        if (turnOn is FlashAction) assumeTrue(manager.hasFlash)
        val chooseFront = ChooseCameraAction().apply { setFrontCamera() }
        val provider = cameraProvider()
        var attempts = 0
        mockkObject(provider) {
            every { provider.bindToLifecycle(manager, any<CameraSelector>(), any<Preview>()) } answers {
                attempts++
                throw IllegalArgumentException("Unsupported camera")
            }
            onMainThread {
                manager.switchToBackCamera()
                onRenderThread {
                    assertFalse(turnOn.act(0f))
                    assertFalse(chooseFront.act(0f))
                }
            }
            onMainThread {
                Assert.assertEquals(Lifecycle.State.DESTROYED, manager.getLifecycle().currentState)
                Assert.assertEquals("Retried a bind after camera destruction", 1, attempts)
                assertFalse(manager.isCameraFacingFront)
                assertFalse(manager.previewVisible)
                assertFalse(manager.flashOn)
                assertFalse(manager.isCameraActive)
                onRenderThread {
                    assertTrue(turnOn.act(0f))
                    assertTrue(chooseFront.act(0f))
                }
            }
        }
    }

    fun checkResumeBeforeCleanup(turnOn: CameraAction) {
        if (turnOn is FlashAction) assumeTrue(manager.hasFlash)
        onMainThread {
            onRenderThread { assertFalse(turnOn.act(0f)) }
        }
        onMainThread {
            assertTrue(manager.isCameraActive)
            onRenderThread {
                assertTrue(turnOn.act(0f))
                listener.transitionToScene(other)
            }
            // Resume in this UI turn, while the outgoing use case is still bound.
            manager.onStagePause()
            manager.onStageResume()
            Assert.assertEquals(
                "Resumed the outgoing camera before cleanup",
                Lifecycle.State.CREATED,
                manager.getLifecycle().currentState
            )
        }
        onMainThread {
            assertFalse(manager.isCameraActive)
            assertFalse(manager.flashOn)
            onRenderThread { listener.transitionToScene(original) }
        }
        onMainThread {
            assertTrue("The original scene must recover its camera", manager.isCameraActive)
            assertTrue(if (turnOn is FlashAction) manager.flashOn else manager.previewVisible)
        }
    }

    fun checkRapidSceneReturn(action: CameraAction, isOn: (CameraManager) -> Boolean) {
        val beforeRestore = FutureTask {
            assertFalse(isOn(manager))
            onRenderThread {
                assertFalse("The brick finished before the scene restored its camera", action.act(0f))
            }
        }
        // Return to the same scene run before the UI can process the original request.
        // Tick its script between the outgoing cleanup and the queued restore.
        onMainThread {
            onRenderThread {
                assertFalse(action.act(0f))
                listener.transitionToScene(other)
                Handler(Looper.getMainLooper()).post(beforeRestore)
                listener.transitionToScene(original)
            }
        }
        beforeRestore.get(5, TimeUnit.SECONDS)
        onMainThread {
            assertTrue(isOn(manager))
            assertTrue(manager.isCameraActive)
        }
        onRenderThread { assertTrue(action.act(0f)) }
    }

    fun checkCommandOrder(first: CameraAction, second: CameraAction) {
        // Let only the first callback see the other scene. Both requests belong to the same run.
        val returnToOriginal = FutureTask {
            onRenderThread {
                listener.transitionToScene(original)
                first.act(0f)
            }
        }
        onMainThread {
            onRenderThread {
                assertFalse(first.act(0f))
                Handler(Looper.getMainLooper()).post(returnToOriginal)
                assertFalse(second.act(0f))
                listener.transitionToScene(other)
            }
        }
        returnToOriginal.get(5, TimeUnit.SECONDS)
        onMainThread {
            onRenderThread {
                assertTrue(first.act(0f))
                assertTrue(second.act(0f))
            }
        }
    }

    fun checkDeferredOff(turnOn: CameraAction, turnOff: CameraAction, isOn: (CameraManager) -> Boolean) {
        onMainThread {
            onRenderThread { assertFalse(turnOn.act(0f)) }
        }
        onMainThread {
            assertTrue(isOn(manager))
            onRenderThread {
                assertTrue(turnOn.act(0f))
                assertFalse(turnOff.act(0f))
                listener.transitionToScene(other)
            }
        }
        onMainThread {
            assertFalse(isOn(manager))
            onRenderThread { listener.transitionToScene(original) }
        }
        // Check the restore itself, before the script gets another tick to retry Off.
        onMainThread {
            assertFalse("Restored an active resource despite pending Off", isOn(manager))
            assertFalse(manager.isCameraActive)
            onRenderThread { turnOff.act(0f) }
        }
        // Let the retry's UI callback finish before checking the next script tick.
        onMainThread {
            onRenderThread { assertTrue(turnOff.act(0f)) }
            assertFalse(isOn(manager))
        }
    }

    fun checkLensAfterOff(turnOn: CameraAction, turnOff: CameraAction, isOn: (CameraManager) -> Boolean) {
        assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
        if (turnOn is FlashAction) assumeTrue(manager.hasFlash)
        val chooseFront = ChooseCameraAction().apply { setFrontCamera() }
        val frontBeforeCleanup = FutureTask { manager.isCameraFacingFront }
        onMainThread {
            manager.switchToBackCamera()
            onRenderThread { assertFalse(turnOn.act(0f)) }
        }
        onMainThread {
            assertTrue(isOn(manager))
            assertTrue(manager.isCameraActive)
            assertFalse(manager.isCameraFacingFront)
            onRenderThread {
                assertTrue(turnOn.act(0f))
                assertFalse(turnOff.act(0f))
                assertFalse(chooseFront.act(0f))
                // Sample after both callbacks but before the outgoing camera has been released.
                Handler(Looper.getMainLooper()).post(frontBeforeCleanup)
                listener.transitionToScene(other)
                listener.transitionToScene(original)
            }
        }
        assertFalse("Switched lenses before scene cleanup", frontBeforeCleanup.get(5, TimeUnit.SECONDS))
        onMainThread {
            assertTrue("Lost the requested front lens", manager.isCameraFacingFront)
            assertFalse(isOn(manager))
            assertFalse(manager.isCameraActive)
            onRenderThread {
                assertTrue(turnOff.act(0f))
                assertTrue(chooseFront.act(0f))
            }
        }
    }

    fun checkFollowingBrick(action: CameraAction, isOn: (CameraManager) -> Boolean) {
        val look = checkNotNull(listener.spritesFromStage).first().look
        val observed = FutureTask { isOn(manager) }
        val sequence = ScriptSequenceAction(action, Actions.run(observed), StartScript()).apply { actor = look }
        onMainThread {
            onRenderThread { assertFalse(sequence.act(0f)) }
        }
        onMainThread {
            assertTrue(isOn(manager))
            onRenderThread {
                assertFalse(sequence.act(0f))
                assertTrue(action.isFinished())
                look.addAction(sequence)
                listener.transitionToScene(other)
            }
        }
        onMainThread {
            assertFalse(isOn(manager))
            onRenderThread {
                listener.transitionToScene(original)
                // Run the next tick before the UI can restore the previous scene's camera.
                look.act(0f)
                assertFalse("Following brick ran before camera restoration", observed.isDone)
            }
        }
        assertTrue("Following brick must see the restored state", observed.get(5, TimeUnit.SECONDS))
    }
}

internal fun cameraProvider(): ProcessCameraProvider =
    ProcessCameraProvider.getInstance(ApplicationProvider.getApplicationContext())
        .get(10, TimeUnit.SECONDS)

internal fun requireRearFlashOnly(provider: ProcessCameraProvider) {
    val lenses = provider.availableCameraInfos
    assumeTrue(CameraSelector.DEFAULT_FRONT_CAMERA.filter(lenses).firstOrNull()?.hasFlashUnit() == false)
    assumeTrue(CameraSelector.DEFAULT_BACK_CAMERA.filter(lenses).firstOrNull()?.hasFlashUnit() == true)
}

private fun awaitState(provider: ProcessCameraProvider, selector: CameraSelector, expected: CameraState.Type) {
    val state = selector.filter(provider.availableCameraInfos).first().cameraState
    val latch = CountDownLatch(1)
    val observer = Observer<CameraState> { if (it.type == expected) latch.countDown() }
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.runOnMainSync { state.observeForever(observer) }
    try {
        assertTrue("Camera never reached $expected", latch.await(10, TimeUnit.SECONDS))
    } finally {
        instrumentation.runOnMainSync { state.removeObserver(observer) }
    }
}

// Keep the UI turn open until the render thread posts its work, then let that work drain
// before the next UI turn. Propagate failures to the test thread and bound both waits.
internal fun onMainThread(block: () -> Unit) {
    val task = FutureTask { block() }
    Handler(Looper.getMainLooper()).post(task)
    task.get(5, TimeUnit.SECONDS)
}

internal fun onRenderThread(block: () -> Unit) {
    val task = FutureTask { block() }
    Gdx.app.postRunnable(task)
    task.get(3, TimeUnit.SECONDS)
}
