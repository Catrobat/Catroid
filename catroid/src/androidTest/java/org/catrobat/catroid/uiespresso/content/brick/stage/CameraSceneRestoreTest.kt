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
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.camera.core.Camera
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.lifecycle.Lifecycle
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers
import androidx.test.rule.GrantPermissionRule
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.actions.Actions
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.verify
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.common.ThreadScheduler
import org.catrobat.catroid.content.EventWrapper
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.WhenConditionScript
import org.catrobat.catroid.content.actions.CameraAction
import org.catrobat.catroid.content.actions.CameraBrickAction
import org.catrobat.catroid.content.actions.ChooseCameraAction
import org.catrobat.catroid.content.actions.FlashAction
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.CameraBrick
import org.catrobat.catroid.content.bricks.ChooseCameraBrick
import org.catrobat.catroid.content.bricks.FlashBrick
import org.catrobat.catroid.content.bricks.SayBubbleBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.Sensors
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.testsuites.annotations.Cat.AppUi
import org.catrobat.catroid.testsuites.annotations.Level.Functional
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.uiespresso.stage.utils.ScriptEvaluationGateBrick
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.catrobat.catroid.utils.ToastUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

@Category(AppUi::class, Functional::class)
class CameraSceneRestoreTest {
    @get:Rule
    val activityRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_SCRIPTS
    )

    @get:Rule
    val cameraPermission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private lateinit var original: String
    private lateinit var other: String
    private lateinit var manager: CameraManager
    private val listener get() = StageActivity.stageListener
    private val bindings get() = CameraBindings(manager, original, other)

    @Test
    fun pauseDuringContinueKeepsPreviewWithOutgoingScene() =
        checkPausedExit(CameraBrickAction().apply { active = true }) { listener.transitionToScene(other) }

    @Test
    fun pauseDuringStartKeepsFlashlightWithOutgoingScene() {
        requireRearFlashOnly(cameraProvider())
        checkPausedExit(FlashAction().apply { flashOn = true }) { listener.startScene(other) }
    }

    private fun checkPausedExit(action: CameraAction, leave: () -> Unit) {
        launch(rear = true)
        val owner = listener.sceneRun
        onMainThread {
            manager.onStagePause()
            onRenderThread {
                val look = listener.spritesFromStage.first().look
                // The menu pauses the stage during a tick. A second script is still due in this tick.
                look.addAction(Actions.run {
                    listener.setPaused(true)
                    leave()
                })
                look.addAction(action)
                look.act(0f)
                assertTrue(owner !== listener.sceneRun)
            }
        }
        onMainThread {
            assertFalse(manager.isCameraActive)
            manager.onStageResume()
            listener.setPaused(false)
            assertFalse("Idle scene inherited an outgoing camera command", manager.isCameraActive)
            assertFalse(manager.previewVisible || manager.flashOn)
        }
        onRenderThread { listener.transitionToScene(original) }
        onMainThread { assertSame(owner, listener.sceneRun) }
        onRenderThread { listener.spritesFromStage.first().look.act(0f) }
        onMainThread { assertTrue("Outgoing command was lost on return", manager.isCameraActive) }
    }

    @Test
    fun returningToSceneSavedDuringPauseDoesNotPauseTheStage() {
        launch()
        onRenderThread {
            listener.setPaused(true)
            listener.transitionToScene(other)
            listener.setPaused(false)
        }
        onRenderThread { listener.transitionToScene(original) }
        assertScriptRunsAfterResume()
    }

    @Test
    fun returningToRunningSceneDoesNotDismissCurrentPause() {
        launch()
        onRenderThread { listener.transitionToScene(other) }
        onRenderThread {
            listener.setPaused(true)
            listener.transitionToScene(original)
        }
        assertScriptRunsAfterResume(paused = true)
    }

    private fun assertScriptRunsAfterResume(paused: Boolean = false) {
        var runs = 0
        onMainThread { assertFalse(listener.sceneRun.isRestoring) }
        onRenderThread { listener.spritesFromStage.first().look.addAction(Actions.run { runs++ }) }
        if (paused) {
            // Each posted render task gives the stage another frame without sleeping the test thread.
            repeat(3) { onRenderThread { assertEquals("Script ran while paused", 0, runs) } }
            listener.setPaused(false)
        }
        repeat(3) { onRenderThread { } }
        assertEquals("Restored script did not run exactly once", 1, runs)
    }

    @Test
    fun restartingFromAnotherSceneSkipsTheDiscardedPreview() {
        val ready = launch(preview = true)
        assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
        onMainThread {
            assertTrue(manager.isCameraFacingFront && manager.previewVisible)
            onRenderThread { listener.transitionToScene(other) }
        }
        onMainThread {
            assertFalse(manager.isCameraActive)
            manager.switchToBackCamera()
            assertFalse(manager.isCameraFacingFront)
        }

        pressBack()
        ready.reset()
        val provider = cameraProvider()
        var rearBinds = 0
        mockkObject(provider) {
            // Only the discarded preview would use the rear lens. A fresh start uses front.
            every {
                provider.bindToLifecycle(manager, CameraSelector.DEFAULT_BACK_CAMERA, match<UseCase> { it is Preview })
            } answers {
                rearBinds++
                throw IllegalStateException("Rear camera unavailable during restart")
            }
            onView(ViewMatchers.withId(R.id.stage_dialog_button_restart)).inRoot(isDialog()).perform(ViewActions.click())
            ready.waitUntilEvaluated(10_000)
            onMainThread {
                assertEquals("Restart rebound the discarded preview", 0, rearBinds)
                assertTrue(manager.isCameraFacingFront)
                assertTrue("Restart lost the fresh preview", manager.previewVisible && manager.isCameraActive)
            }
        }
    }

    @Test
    fun restartCancelsRearLensAlreadyHandedToRestore() = checkRestart(initiallyFront = true)

    @Test
    fun restartCancelsFrontLensAlreadyHandedToRestore() = checkRestart(initiallyFront = false)

    @Test
    fun restartingLastLensChoicePreservesAnotherScriptsEarlierChoice() =
        checkRestart(initiallyFront = true, earlierChoice = true)

    private fun checkRestart(initiallyFront: Boolean, earlierChoice: Boolean = false) {
        launch(preview = true)
        assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
        val expectedFront = initiallyFront && !earlierChoice
        val choose = ChooseCameraAction().apply {
            if (expectedFront) setBackCamera() else setFrontCamera()
        }
        onMainThread {
            if (initiallyFront) manager.switchToFrontCamera() else manager.switchToBackCamera()
            assertEquals(initiallyFront, manager.isCameraFacingFront)
        }
        bindings.restartDuringRestore(choose, if (earlierChoice) ChooseCameraAction().apply { setBackCamera() } else null)
        onMainThread {
            assertTrue(manager.previewVisible && manager.isCameraActive)
            assertEquals("Restarted script changed the restored lens", expectedFront, manager.isCameraFacingFront)
        }
    }

    @Test
    fun restartCancelsPreviewOnAlreadyHandedToRestore() = checkPreviewRestart(on = true)

    @Test
    fun restartCancelsPreviewOffAlreadyHandedToRestore() = checkPreviewRestart(on = false)

    private fun checkPreviewRestart(on: Boolean) {
        launch(preview = !on)
        bindings.restartDuringRestore(CameraBrickAction().apply { active = on })
        onMainThread {
            assertEquals("Restarted script changed the restored preview", !on, manager.previewVisible)
            assertEquals(!on, manager.isCameraActive)
        }
    }

    @Test
    fun restartCancelsFlashOnAlreadyHandedToRestore() = checkFlashRestart(on = true)

    @Test
    fun restartCancelsFlashOffAlreadyHandedToRestore() = checkFlashRestart(on = false)

    private fun checkFlashRestart(on: Boolean) {
        requireRearFlashOnly(cameraProvider())
        launch(torch = !on, rear = true)
        bindings.restartDuringRestore(FlashAction().apply { flashOn = on })
        onMainThread {
            assertEquals("Restarted script changed the restored flashlight", !on, manager.flashOn)
            assertEquals(!on, manager.isCameraActive)
        }
    }

    @Test
    fun restartingFlashDuringBindReleasesTheTorchOnlyPreview() = checkFlashBind(preview = false)

    @Test
    fun restartingFlashDuringBindKeepsTheRequestedPreview() = checkFlashBind(preview = true)

    @Test
    fun restartingFlashDuringBindKeepsAnotherScriptsRequest() = checkFlashBind(preview = false, earlierFlash = true)

    @Test
    fun restartingDirectFlashDuringBindReleasesTheTorchOnlyPreview() = checkFlashBind(preview = false, restore = false)

    @Test
    fun restartingDirectFlashDuringLensSwitchKeepsThePreview() = checkFlashBind(preview = true, restore = false)

    @Test
    fun restartingDirectFlashDuringBindKeepsAnotherScriptsRequest() =
        checkFlashBind(preview = false, earlierFlash = true, restore = false)

    private fun checkFlashBind(preview: Boolean, earlierFlash: Boolean = false, restore: Boolean = true) {
        // A direct Flash On must rebind an existing front preview to the rear camera.
        launch(preview = preview, rear = restore || !preview, detection = earlierFlash && !restore)
        bindings.checkFlashBind(preview, earlierFlash, restore)
    }

    @Test
    fun restartingPreviewOffPreservesAnotherScriptsPreviewOn() {
        launch()
        bindings.restartDuringRestore(CameraBrickAction(), CameraBrickAction().apply { active = true })
        onMainThread { assertTrue("Lost the earlier preview request", manager.previewVisible) }
    }

    @Test
    fun restoreStartingInsideTickHoldsRemainingActions() {
        val actor = Actor()
        val scheduler = ThreadScheduler(actor)
        var restoring = true
        var runs = 0
        actor.addAction(Actions.run { scheduler.setState(ThreadScheduler.RUNNING) { restoring } })
        actor.addAction(Actions.run { runs++ })
        scheduler.tick(0f)
        assertEquals("Action ran after restore began in the same tick", 0, runs)
        restoring = false
        scheduler.tick(0f)
        assertEquals(1, runs)
    }

    @Test
    fun freshDetectionSceneWaitsForCameraSetup() {
        launch(detection = true)
        var runs = 0
        onMainThread {
            onRenderThread {
                listener.startScene(original)
                assertTrue(listener.sceneRun.isRestoring)
                val look = listener.spritesFromStage.first().look
                look.addAction(Actions.run { runs++ })
                look.act(0f)
                assertEquals("Fresh scene ran before analysis setup", 0, runs)
            }
        }
        onMainThread { onRenderThread { listener.spritesFromStage.first().look.act(0f) } }
        assertEquals(1, runs)
    }

    @Test
    fun conditionTriggersWaitForSceneRestore() {
        launch(preview = true)
        onRenderThread { listener.transitionToScene(other) }
        var events = 0
        onMainThread {
            onRenderThread {
                listener.transitionToScene(original)
                assertTrue(listener.sceneRun.isRestoring)
                // A true condition makes the first evaluation observable even without a sensor reading.
                val sprite = listener.spritesFromStage.first()
                sprite.addScript(WhenConditionScript(Formula(1)))
                sprite.initConditionScriptTriggers()
                sprite.look.addListener {
                    if (it is EventWrapper) events++
                    false
                }
                sprite.look.act(0f)
                assertEquals("Condition fired during camera restore", 0, events)
            }
        }
        onMainThread { onRenderThread { listener.spritesFromStage.first().look.act(0f) } }
        assertEquals(1, events)
    }

    @Test
    fun continuingAnotherSceneWaitsForTorchSubmission() = checkTorchSubmission { listener.transitionToScene(other) }

    @Test
    fun startingAnotherSceneWaitsForTorchSubmission() = checkTorchSubmission { listener.startScene(other) }

    @Test
    fun stagePauseHoldsDeferredSceneChange() =
        checkTorchSubmission(pause = true) { listener.transitionToScene(other) }

    private fun checkTorchSubmission(pause: Boolean = false, changeScene: () -> Unit) {
        val provider = cameraProvider()
        val control = mockk<CameraControl>()
        val atSubmission = FutureTask {
            onRenderThread {
                changeScene()
                if (pause) listener.setPaused(true)
            }
            listener.sceneRun
        }
        every { control.enableTorch(false) } returns mockk()
        every { control.enableTorch(true) } answers {
            // The render thread must finish this frame even while the UI is submitting the request.
            atSubmission.run()
            mockk()
        }
        mockkObject(provider) {
            every { provider.bindToLifecycle(any(), any<CameraSelector>(), match<UseCase> { it is Preview }) } answers {
                val camera = callOriginal()
                object : Camera by camera {
                    override fun getCameraControl() = control
                }
            }
            launch(preview = true, rear = true)
        }
        assumeTrue(manager.hasFlash && manager.hasBackCamera)
        val owner = listener.sceneRun
        val flash = FlashAction().apply { flashOn = true }
        onRenderThread { assertFalse(flash.act(0f)) }
        val during = atSubmission.get(5, TimeUnit.SECONDS)
        // Wait for the submission to return and for another frame before checking cleanup.
        if (pause) {
            onMainThread {
                onRenderThread {
                    listener.setPaused(false)
                    assertSame("Scene advanced while the stage was paused", owner, listener.sceneRun)
                }
            }
        }
        onMainThread { onRenderThread { assertTrue(owner.flash) } }
        onRenderThread { assertTrue(listener.sceneRun !== owner) }
        onMainThread {
            assertFalse(manager.isCameraActive)
            assertFalse(manager.flashOn)
        }
        verify(exactly = 1) { control.enableTorch(true) }
        assertSame("Scene changed during torch submission", owner, during)
    }

    @Test
    fun pendingFlashDuringRestoreKeepsTheNewerFrontChoice() = checkFlashOrder()

    @Test
    fun pendingFlashDuringOtherSceneKeepsTheNewerFrontChoice() = checkFlashOrder(deliverInOther = true)

    @Test
    fun replacingSavedFlashKeepsTheNewerFrontChoice() = checkFlashOrder(FlashAtExit.REPLACED)

    @Test
    fun restoringAnUninterruptedFlashTakesPriorityOverAnOlderFrontChoice() = checkFlashOrder(FlashAtExit.ON)

    private fun checkFlashOrder(flash: FlashAtExit = FlashAtExit.PENDING, deliverInOther: Boolean = false) {
        requireRearFlashOnly(cameraProvider())
        launch(torch = flash != FlashAtExit.PENDING, rear = true)
        bindings.checkFlashOrder(flash, deliverInOther)
    }

    @Test
    fun frameDeliveredAfterSceneExitIsClosedWithoutAnalysis() = checkStaleFrame(returnToScene = false)

    @Test
    fun oldAnalyzerCannotReadFramesAfterTheSameSceneReturns() = checkStaleFrame(returnToScene = true)

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    private fun checkStaleFrame(returnToScene: Boolean) {
        val analyzer = slot<ImageAnalysis.Analyzer>()
        mockkConstructor(ImageAnalysis::class) {
            every { anyConstructed<ImageAnalysis>().setAnalyzer(any(), capture(analyzer)) } answers {
                callOriginal()
            }
            launch(detection = true)
            val outgoing = analyzer.captured
            val frame = mockk<ImageProxy>(relaxUnitFun = true)
            var read = false
            every { frame.image } answers {
                read = true
                null
            }
            onMainThread {
                assertTrue(manager.isCameraActive)
                onRenderThread { listener.transitionToScene(other) }
                // CameraX can deliver a frame before the UI unbinds the outgoing use case.
                if (!returnToScene) outgoing.analyze(frame)
            }
            onMainThread { assertFalse(manager.isCameraActive) }
            if (returnToScene) {
                onRenderThread { listener.transitionToScene(original) }
                onMainThread {
                    assertTrue(manager.isCameraActive)
                    outgoing.analyze(frame)
                }
            }
            verify(exactly = 1) { frame.close() }
            assertFalse("Detector read a frame after scene exit", read)
        }
    }

    @Test
    fun oldAnalyzerClosesFramesWhileSwitchingLenses() {
        val analyzer = slot<ImageAnalysis.Analyzer>()
        mockkConstructor(ImageAnalysis::class) {
            every { anyConstructed<ImageAnalysis>().setAnalyzer(any(), capture(analyzer)) } answers { callOriginal() }
            launch(rear = true, detection = true)
            assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
            val outgoing = analyzer.captured
            bindings.checkLensSwitch(outgoing)
            assertTrue(analyzer.captured !== outgoing)
        }
    }

    @Test
    fun failedOutgoingPreviewDoesNotDisableNextScenesCamera() {
        launch(rear = true)
        bindings.checkOutgoingFailure(CameraBrickAction().apply { active = true })
    }

    @Test
    fun failedOutgoingFlashlightDoesNotDisableNextScenesCamera() {
        launch(rear = true)
        bindings.checkOutgoingFailure(FlashAction().apply { flashOn = true })
    }

    @Test
    fun deferredPreviewTakesPriorityOverRestoredAnalysis() {
        launch(rear = true, detection = true)
        bindings.checkDeferredControl(torch = false)
    }

    @Test
    fun deferredFlashlightTakesPriorityOverRestoredAnalysis() {
        launch(rear = true, detection = true)
        bindings.checkDeferredControl(torch = true)
    }

    @Test
    fun unavailablePreviewPreservesWorkingAnalysis() {
        launch(rear = true, detection = true)
        val provider = cameraProvider()
        var attempts = 0
        mockkObject(provider) {
            every {
                provider.bindToLifecycle(manager, CameraSelector.DEFAULT_BACK_CAMERA, match<UseCase> { it is Preview })
            } answers {
                attempts++
                throw IllegalArgumentException("Preview unsupported even without analysis")
            }
            onMainThread {
                assertTrue(manager.isCameraActive)
                manager.startPreview()
                assertTrue("Preview failure disabled working analysis", manager.isCameraActive)
                assertFalse(manager.previewVisible || manager.flashOn)
                assertEquals("Expected a single retry without analysis", 2, attempts)
            }
        }
    }

    @Test
    fun unavailablePreviewOnReturnKeepsDetection() {
        launch(rear = true, detection = true)
        bindings.checkUnavailableOnReturn(CameraBrickAction().apply { active = true })
    }

    @Test
    fun unavailableFlashlightOnReturnKeepsDetection() {
        requireRearFlashOnly(cameraProvider())
        launch(rear = true, detection = true)
        bindings.checkUnavailableOnReturn(FlashAction().apply { flashOn = true })
    }

    @Test
    fun releasingPreviewLastRecoversAnalysis() = checkLastRelease(previewLast = true)

    @Test
    fun releasingFlashlightLastRecoversAnalysis() = checkLastRelease(previewLast = false)

    private fun checkLastRelease(previewLast: Boolean) {
        requireRearFlashOnly(cameraProvider())
        launch(preview = true, torch = true, rear = true, detection = true)
        bindings.checkLastRelease(previewLast)
    }

    @Test
    fun incompatibleAnalysisDoesNotLoseRestoredPreview() =
        checkIncompatibleUseCases(preview = true, torch = false)

    @Test
    fun incompatibleAnalysisDoesNotLoseRestoredFlashlight() =
        checkIncompatibleUseCases(preview = false, torch = true)

    @Test
    fun incompatibleAnalysisKeepsBothControlsWhilePaused() =
        checkIncompatibleUseCases(preview = true, torch = true, paused = true)

    private fun checkIncompatibleUseCases(preview: Boolean, torch: Boolean, paused: Boolean = false) {
        val provider = cameraProvider()
        if (torch) requireRearFlashOnly(provider)
        launch(preview = preview, torch = torch, rear = true, detection = true)
        onMainThread {
            assertTrue(manager.isCameraActive)
            assertEquals(preview, manager.previewVisible)
            assertEquals(torch, manager.flashOn)
            onRenderThread { listener.transitionToScene(other) }
        }
        onMainThread {
            assertFalse(manager.isCameraActive)
            if (paused) manager.onStagePause()
        }
        val analysis = bindings.restoreWithExclusiveUseCases {
            onMainThread {
                assertEquals("Restore lost the requested preview", preview, manager.previewVisible)
                assertEquals("Restore lost the requested flashlight", torch, manager.flashOn)
                assertEquals(!paused, manager.isCameraActive)
            }
        }
        onMainThread {
            if (!paused) manager.onStagePause()
            manager.onStageResume()
            assertTrue("Resume did not recover analysis", provider.isBound(analysis))
            assertTrue(manager.isCameraActive)
            assertEquals(preview, manager.previewVisible)
            assertEquals(torch, manager.flashOn)
        }
    }

    @Test
    fun flashlightRecoveryRestoresTheSavedPicture() = checkRestoredControls(RejectedBind.FIRST_PREVIEW)

    @Test
    fun unavailableFrontPreviewDoesNotPreventRearFlashWithoutDetection() =
        checkRestoredControls(RejectedBind.FRONT_PREVIEW)

    @Test
    fun successfulRearRestoreDoesNotReportAnIntermediateError() = checkRestoredControls(RejectedBind.FRONT_ANALYSIS)

    @Test
    fun persistentPreviewFailureReportsOneErrorAndKeepsAnalysis() = checkRestoredControls(RejectedBind.ALL_PREVIEWS)

    @Test
    fun persistentPreviewFailureWithoutDetectionClosesTheCamera() = checkRestoredControls(RejectedBind.NO_CAMERA)

    private fun checkRestoredControls(reject: RejectedBind) {
        requireRearFlashOnly(cameraProvider())
        launch(preview = true, torch = true, rear = true, detection = reject.withDetection)
        bindings.checkRestoredControls(reject)
    }

    @Test
    fun failedAnalysisRebindKeepsPreview() = checkAnalysisFailure(preview = true, torch = false)

    @Test
    fun failedAnalysisRebindKeepsFlashlight() = checkAnalysisFailure(preview = false, torch = true)

    @Test
    fun failedAnalysisRebindKeepsCombinedCameraState() = checkAnalysisFailure(preview = true, torch = true)

    @Test
    fun failedAnalysisRebindWithoutPreviewRetriesOnResume() = checkAnalysisFailure(preview = false, torch = false)

    @Test
    fun failedAnalysisAfterSwitchingBackForFlashKeepsCameraState() =
        checkAnalysisFailure(preview = true, torch = true, changeLens = true)

    private fun checkAnalysisFailure(preview: Boolean, torch: Boolean, changeLens: Boolean = false) {
        launch(preview = preview, torch = torch, rear = torch, detection = true)
        if (torch) assumeTrue(manager.hasFlash && manager.hasBackCamera)
        onMainThread {
            assertTrue(manager.isCameraActive)
            assertEquals(preview, manager.previewVisible)
            assertEquals(torch, manager.flashOn)
            onRenderThread { listener.transitionToScene(other) }
        }
        val provider = cameraProvider()
        if (changeLens) {
            requireRearFlashOnly(provider)
            onMainThread { manager.switchToFrontCamera() }
        }
        var attempts = 0
        mockkObject(provider) {
            // CameraX takes vararg UseCase. Match the actual type so a preview bind cannot count as a retry.
            every {
                provider.bindToLifecycle(manager, any<CameraSelector>(), match<UseCase> { it is ImageAnalysis })
            } answers {
                val targetLens = !changeLens || arg<CameraSelector>(1) == CameraSelector.DEFAULT_BACK_CAMERA
                if (targetLens && ++attempts == 1) throw IllegalArgumentException("Rejected analysis rebind")
                callOriginal()
            }
            onRenderThread { listener.transitionToScene(original) }
            onMainThread {
                assertEquals(1, attempts)
                assertFalse(listener.sceneRun.isRestoring)
                assertEquals("Analysis failure lost independent camera state", preview || torch, manager.isCameraActive)
                assertEquals(preview, manager.previewVisible)
                assertEquals(torch, manager.flashOn)
                manager.onStagePause()
                manager.onStageResume()
                assertEquals("Analysis was not retried on resume", 2, attempts)
                assertTrue(manager.isCameraActive)
                assertEquals(preview, manager.previewVisible)
                assertEquals(torch, manager.flashOn)
            }
        }
    }

    @Test
    fun choosingRearRetriesMissingFrontAnalysis() = checkLensRecovery(restoreFlash = false)

    @Test
    fun restoringFlashBindsAnalysisOnlyOnTheTorchLens() = checkLensRecovery(restoreFlash = true)

    @Test
    fun repeatedAnalysisFailureOnLensChangeKeepsPreview() =
        checkLensRecovery(restoreFlash = false, rejectRear = true)

    private fun checkLensRecovery(restoreFlash: Boolean, rejectRear: Boolean = false) {
        val provider = cameraProvider()
        if (restoreFlash) requireRearFlashOnly(provider)
        launch(preview = true, torch = restoreFlash, rear = true, detection = true)
        assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
        onRenderThread { listener.transitionToScene(other) }
        onMainThread { manager.switchToFrontCamera() }
        var frontAttempts = 0
        var rearAttempts = 0
        mockkObject(provider) {
            every {
                provider.bindToLifecycle(manager, any<CameraSelector>(), match<UseCase> { it is ImageAnalysis })
            } answers {
                if (arg<CameraSelector>(1) == CameraSelector.DEFAULT_FRONT_CAMERA) {
                    frontAttempts++
                    throw IllegalArgumentException("Front analysis unavailable")
                }
                if (++rearAttempts == 1 && rejectRear) throw IllegalArgumentException("Rear analysis unavailable")
                callOriginal()
            }
            onRenderThread { listener.transitionToScene(original) }
            onMainThread {
                // A rear-only flashlight must select its final lens before the first analysis bind.
                assertEquals(if (restoreFlash) 0 else 1, frontAttempts)
                assertFalse(listener.sceneRun.isRestoring)
                if (!restoreFlash) {
                    onRenderThread { assertFalse(ChooseCameraAction().apply { setBackCamera() }.act(0f)) }
                }
            }
            onMainThread {
                assertFalse(manager.isCameraFacingFront)
                assertEquals("Missing analysis was not retried on the rear lens", 1, rearAttempts)
                assertTrue(manager.previewVisible && manager.isCameraActive)
                assertEquals(restoreFlash, manager.flashOn)
                manager.onStagePause()
                manager.onStageResume()
                assertEquals(if (rejectRear) 2 else 1, rearAttempts)
            }
        }
    }

    private fun launch(
        preview: Boolean = false,
        torch: Boolean = false,
        rear: Boolean = false,
        detection: Boolean = false
    ): ScriptEvaluationGateBrick {
        val project = UiTestUtils.createDefaultTestProject("cameraRestore")
        original = project.defaultScene.name
        other = "Idle"
        project.addScene(Scene(other, project).apply { addSprite(Sprite("Background")) })
        val script = UiTestUtils.getDefaultTestScript(project)
        if (rear) script.addBrick(ChooseCameraBrick(false))
        script.addBrick(CameraBrick(preview))
        if (torch) script.addBrick(FlashBrick())
        if (detection) {
            val faceX = FormulaElement(FormulaElement.ElementType.SENSOR, Sensors.FACE_X.name, null)
            script.addBrick(SayBubbleBrick().apply {
                setFormulaWithBrickField(Brick.BrickField.STRING, Formula(faceX))
            })
        }
        val ready = ScriptEvaluationGateBrick.appendToScript(script)
        activityRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        ready.waitUntilEvaluated(10_000)
        manager = checkNotNull(StageActivity.getActiveCameraManager())
        return ready
    }
}

private enum class FlashAtExit { PENDING, ON, REPLACED }

private enum class RejectedBind(val withDetection: Boolean = true) {
    FIRST_PREVIEW, FRONT_PREVIEW(false), FRONT_ANALYSIS, ALL_PREVIEWS, NO_CAMERA(false)
}

private class CameraBindings(
    private val manager: CameraManager,
    private val original: String,
    private val other: String
) {
    private val listener = StageActivity.stageListener
    private val provider = cameraProvider()

    fun restartDuringRestore(action: CameraAction, earlier: CameraAction? = null) {
        val restart = FutureTask {
            assertTrue(listener.sceneRun.isRestoring)
            onRenderThread { action.restart() }
        }
        onMainThread {
            onRenderThread {
                earlier?.let { assertFalse(it.act(0f)) }
                assertFalse(action.act(0f))
                // The callback sees A again. Restart after it runs, but before A restores its camera.
                Handler(Looper.getMainLooper()).post(restart)
                listener.transitionToScene(other)
                listener.transitionToScene(original)
            }
        }
        restart.get(5, TimeUnit.SECONDS)
        onMainThread { assertFalse(listener.sceneRun.isRestoring) }
    }

    fun checkFlashBind(preview: Boolean, earlierFlash: Boolean, restore: Boolean) {
        requireRearFlashOnly(provider)
        val owner = listener.sceneRun
        val flash = FlashAction().apply { flashOn = true }
        val keepFlash = FlashAction().apply { flashOn = true }
        if (earlierFlash && !restore) leaveFlashWaitingForPreview(keepFlash)
        val control = mockk<CameraControl>()
        every { control.enableTorch(any()) } returns mockk()
        val binding = slot<Preview>()
        val restart = FutureTask {
            assertEquals(restore, owner.isRestoring)
            onRenderThread { flash.restart() }
        }
        mockkObject(provider) {
            every { provider.bindToLifecycle(manager, any<CameraSelector>(), capture(binding)) } answers {
                val camera = callOriginal()
                // Flash On has been accepted but CameraX has not returned the control for this binding yet.
                restart.run()
                object : Camera by camera {
                    override fun getCameraControl() = control
                }
            }
            onMainThread {
                onRenderThread {
                    if (earlierFlash && restore) assertFalse(keepFlash.act(0f))
                    assertFalse(flash.act(0f))
                    if (restore) {
                        listener.transitionToScene(other)
                        listener.transitionToScene(original)
                    }
                }
            }
            restart.get(5, TimeUnit.SECONDS)
            onMainThread {
                assertEquals("Unexpected flashlight after restart", earlierFlash, manager.flashOn)
                assertEquals("Unexpected saved flashlight", earlierFlash, owner.flash)
                assertEquals(preview || earlierFlash, provider.isBound(binding.captured))
                assertEquals(preview, manager.previewVisible)
                onRenderThread { listener.transitionToScene(other) }
            }
            onRenderThread { listener.transitionToScene(original) }
            onMainThread {
                assertSame(owner, listener.sceneRun)
                assertEquals("Unexpected flashlight on return", earlierFlash, manager.flashOn)
                assertEquals(preview || earlierFlash, manager.isCameraActive)
            }
            if (earlierFlash) {
                verify { control.enableTorch(true) }
            } else {
                verify(exactly = 0) { control.enableTorch(true) }
            }
        }
    }

    private fun leaveFlashWaitingForPreview(action: FlashAction) {
        // Detection keeps the camera available after the first script's preview bind fails.
        mockkObject(provider) {
            every {
                provider.bindToLifecycle(manager, CameraSelector.DEFAULT_BACK_CAMERA, match<UseCase> { it is Preview })
            } throws IllegalArgumentException("Preview unavailable")
            onRenderThread { assertFalse(action.act(0f)) }
            onMainThread {
                onRenderThread { assertTrue(action.act(0f)) }
                assertTrue(listener.sceneRun.flash)
                assertFalse(manager.flashOn)
            }
        }
    }

    fun checkFlashOrder(state: FlashAtExit, deliverInOther: Boolean) {
        val flash = FlashAction().apply { flashOn = true }
        val front = ChooseCameraAction().apply { setFrontCamera() }
        val preview = CameraBrickAction().apply { active = true }
        val returnToOriginal = FutureTask { onRenderThread { listener.transitionToScene(original) } }
        // Queue both commands in the same order. Move only the return across the first callback.
        onMainThread {
            onRenderThread {
                if (state == FlashAtExit.REPLACED) assertFalse(FlashAction().act(0f))
                assertFalse(flash.act(0f))
                listener.transitionToScene(other)
                if (deliverInOther) Handler(Looper.getMainLooper()).post(returnToOriginal)
                assertFalse(front.act(0f))
                if (!deliverInOther) listener.transitionToScene(original)
            }
        }
        if (deliverInOther) returnToOriginal.get(5, TimeUnit.SECONDS)
        // An On delivered while away needs a script tick to retry.
        onMainThread { onRenderThread { flash.act(0f) } }
        onMainThread {
            assertTrue(manager.flashOn && manager.isCameraActive)
            assertFalse(manager.isCameraFacingFront)
            onRenderThread {
                assertTrue(flash.act(0f))
                assertFalse(FlashAction().act(0f))
            }
        }
        onMainThread {
            assertFalse(manager.flashOn)
            onRenderThread { listener.transitionToScene(other) }
        }
        onMainThread { onRenderThread { front.act(0f) } }
        val expectFront = state != FlashAtExit.ON
        val expected = if (expectFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        mockkObject(provider) {
            onRenderThread {
                assertTrue(front.act(0f))
                assertFalse(preview.act(0f))
            }
            onMainThread {
                onRenderThread { assertTrue(preview.act(0f)) }
                assertTrue(manager.previewVisible && manager.isCameraActive)
                assertFalse(manager.flashOn)
                assertEquals("Flash restore changed the next brick's lens", expectFront, manager.isCameraFacingFront)
            }
            verify(exactly = 1) { provider.bindToLifecycle(manager, expected, match<UseCase> { it is Preview }) }
        }
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    fun checkLensSwitch(outgoing: ImageAnalysis.Analyzer) {
        val frame = mockk<ImageProxy>(relaxUnitFun = true)
        every { frame.image } returns null
        mockkObject(provider) {
            every { provider.unbind(any<UseCase>(), any<UseCase>()) } answers {
                // A frame from the rear lens can arrive while CameraX detaches that binding.
                outgoing.analyze(frame)
                callOriginal()
            }
            onMainThread {
                assertTrue(manager.isCameraActive && !manager.isCameraFacingFront)
                manager.switchToFrontCamera()
                assertTrue(manager.isCameraActive && manager.isCameraFacingFront)
            }
        }
        verify(exactly = 1) { frame.close() }
        verify(exactly = 0) { frame.image }
    }

    fun checkRestoredControls(reject: RejectedBind) {
        onMainThread {
            assertTrue(manager.previewVisible && manager.flashOn)
            onRenderThread { listener.transitionToScene(other) }
        }
        onMainThread {
            if (reject == RejectedBind.FRONT_PREVIEW || reject == RejectedBind.FRONT_ANALYSIS) {
                manager.switchToFrontCamera()
                assertTrue(manager.isCameraFacingFront)
            }
        }
        var errors = 0
        var previewAttempts = 0
        val request = slot<UseCase>()
        var rearAnalysis: UseCase? = null
        var rearPreview: UseCase? = null
        mockkStatic(ToastUtil::class) {
            every { ToastUtil.showError(any(), any<String>()) } answers {
                errors += 1
            }
            mockkObject(provider) {
                every { provider.bindToLifecycle(manager, any<CameraSelector>(), capture(request)) } answers {
                    val front = arg<CameraSelector>(1) == CameraSelector.DEFAULT_FRONT_CAMERA
                    val useCase = request.captured
                    if (useCase is Preview) previewAttempts++
                    val unavailable = when (reject) {
                        RejectedBind.FIRST_PREVIEW -> useCase is Preview && previewAttempts == 1
                        RejectedBind.FRONT_PREVIEW -> front && useCase is Preview
                        RejectedBind.FRONT_ANALYSIS -> front && useCase is ImageAnalysis
                        RejectedBind.ALL_PREVIEWS, RejectedBind.NO_CAMERA -> useCase is Preview
                    }
                    if (unavailable) throw IllegalArgumentException("Unavailable camera combination")
                    callOriginal().also {
                        if (!front && useCase is ImageAnalysis) rearAnalysis = useCase
                        if (!front && useCase is Preview) rearPreview = useCase
                    }
                }
                onRenderThread { listener.transitionToScene(original) }
                onMainThread {
                    assertFalse(listener.sceneRun.isRestoring)
                    val recovered = reject != RejectedBind.ALL_PREVIEWS && reject != RejectedBind.NO_CAMERA
                    if (reject == RejectedBind.NO_CAMERA) {
                        assertEquals(Lifecycle.State.DESTROYED, manager.getLifecycle().currentState)
                    } else {
                        assertTrue("Restore lost the rear camera", manager.isCameraActive && !manager.isCameraFacingFront)
                    }
                    if (reject.withDetection) assertTrue(provider.isBound(checkNotNull(rearAnalysis)))
                    if (recovered) assertTrue(provider.isBound(checkNotNull(rearPreview)))
                    assertEquals(recovered, manager.flashOn)
                    assertEquals("Saved picture was lost during torch recovery", recovered, manager.previewVisible)
                    assertEquals(if (recovered) View.VISIBLE else View.INVISIBLE, manager.previewView.visibility)
                    assertEquals("Report only the final restore failure", if (recovered) 0 else 1, errors)
                }
            }
        }
    }

    fun checkOutgoingFailure(turnOn: CameraAction) {
        if (turnOn is FlashAction) requireRearFlashOnly(provider)
        assumeTrue(manager.hasFrontCamera && manager.hasBackCamera)
        val owner = listener.sceneRun
        val leave = FutureTask { onRenderThread { listener.transitionToScene(other) } }
        mockkObject(provider) {
            every {
                provider.bindToLifecycle(manager, CameraSelector.DEFAULT_BACK_CAMERA, match<UseCase> { it is Preview })
            } answers {
                // Retire the requesting scene while CameraX is still inside its bind.
                leave.run()
                throw IllegalStateException("Outgoing rear camera unavailable")
            }
            onRenderThread { assertFalse(turnOn.act(0f)) }
            leave.get(5, TimeUnit.SECONDS)
            val preview = CameraBrickAction().apply { active = true }
            onMainThread {
                assertTrue(owner !== listener.sceneRun)
                assertFalse(manager.isCameraActive)
                onRenderThread {
                    assertFalse(ChooseCameraAction().apply { setFrontCamera() }.act(0f))
                    assertFalse(preview.act(0f))
                }
            }
            onMainThread {
                onRenderThread { assertTrue(preview.act(0f)) }
                assertTrue("Outgoing bind disabled the next scene's camera", manager.isCameraActive)
                assertTrue(manager.isCameraFacingFront && manager.previewVisible)
                assertFalse(manager.flashOn)
            }
            verify(exactly = 1) {
                provider.bindToLifecycle(manager, CameraSelector.DEFAULT_FRONT_CAMERA, match<UseCase> { it is Preview })
            }
        }
    }

    fun checkDeferredControl(torch: Boolean) {
        if (torch) requireRearFlashOnly(provider)
        val turnOn = if (torch) FlashAction().apply { flashOn = true } else CameraBrickAction().apply { active = true }
        onMainThread {
            onRenderThread {
                assertFalse(turnOn.act(0f))
                listener.transitionToScene(other)
            }
        }
        // Deliver On while the other scene is current. The script retries it after analysis is restored.
        onMainThread { assertFalse(manager.isCameraActive) }
        restoreWithExclusiveUseCases {
            onMainThread {
                assertTrue(manager.isCameraActive)
                onRenderThread { assertFalse(turnOn.act(0f)) }
            }
            onMainThread {
                onRenderThread { assertTrue(turnOn.act(0f)) }
                assertTrue("Restored analysis prevented camera activation", manager.isCameraActive)
                assertEquals(!torch, manager.previewVisible)
                assertEquals(torch, manager.flashOn)
            }
        }
    }

    fun checkLastRelease(previewLast: Boolean) {
        onRenderThread { listener.transitionToScene(other) }
        onMainThread { assertFalse(manager.isCameraActive) }
        val analysis = restoreWithExclusiveUseCases {
            onMainThread {
                assertTrue(manager.previewVisible && manager.flashOn)
                if (previewLast) manager.disableFlash() else manager.stopPreview()
                assertTrue(manager.isCameraActive)
                if (previewLast) manager.stopPreview() else manager.disableFlash()
                assertFalse(manager.previewVisible || manager.flashOn)
            }
        }
        onMainThread {
            assertTrue("Last release did not restore analysis", provider.isBound(analysis))
            assertTrue(manager.isCameraActive)
        }
    }

    fun checkUnavailableOnReturn(turnOn: CameraAction) {
        var attempts = 0
        mockkObject(provider) {
            every {
                provider.bindToLifecycle(manager, CameraSelector.DEFAULT_BACK_CAMERA, match<UseCase> { it is Preview })
            } answers {
                attempts++
                throw IllegalArgumentException("Rear preview unavailable")
            }
            onMainThread { onRenderThread { assertFalse(turnOn.act(0f)) } }
            onMainThread {
                assertTrue("Initial failure lost detection", manager.isCameraActive)
                assertFalse(manager.previewVisible || manager.flashOn)
                onRenderThread {
                    assertTrue(turnOn.act(0f))
                    listener.transitionToScene(other)
                }
            }
            onMainThread { assertFalse(manager.isCameraActive) }
            onRenderThread { listener.transitionToScene(original) }
            onMainThread {
                // The returning scene retries its saved control before binding analysis.
                assertFalse(listener.sceneRun.isRestoring)
                assertTrue("Unavailable control disabled detection on return", manager.isCameraActive)
                assertFalse(manager.previewVisible || manager.flashOn)
                assertEquals("Retry once with analysis removed, then once on return", 3, attempts)
            }
        }
    }

    fun restoreWithExclusiveUseCases(checkControls: () -> Unit): ImageAnalysis {
        val request = slot<UseCase>()
        var bound: UseCase? = null
        var analysis: ImageAnalysis? = null
        var conflicts = 0
        mockkObject(provider) {
            // Either use case works alone. Reject the combination in either binding order.
            every {
                provider.bindToLifecycle(manager, CameraSelector.DEFAULT_BACK_CAMERA, capture(request))
            } answers {
                val useCase = request.captured
                if (useCase is ImageAnalysis) analysis = useCase
                if (bound?.let { provider.isBound(it) } == true) {
                    conflicts++
                    throw IllegalArgumentException("Preview and analysis cannot run together")
                }
                callOriginal().also { bound = useCase }
            }
            onRenderThread { listener.transitionToScene(original) }
            onMainThread { assertFalse(listener.sceneRun.isRestoring) }
            checkControls()
            assertEquals("Expected one use case conflict", 1, conflicts)
        }
        return checkNotNull(analysis)
    }
}
