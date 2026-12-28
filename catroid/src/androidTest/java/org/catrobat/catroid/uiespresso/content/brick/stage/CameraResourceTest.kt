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
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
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
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.PreviewView
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.actions.CameraBrickAction
import org.catrobat.catroid.content.actions.FlashAction
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.CameraBrick
import org.catrobat.catroid.content.bricks.ChooseCameraBrick
import org.catrobat.catroid.content.bricks.FlashBrick
import org.catrobat.catroid.content.bricks.NoteBrick
import org.catrobat.catroid.content.bricks.SayBubbleBrick
import org.catrobat.catroid.content.bricks.SceneTransitionBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.Functions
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
        val provider = ProcessCameraProvider.getInstance(ApplicationProvider.getApplicationContext())
            .get(10, TimeUnit.SECONDS)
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
        val project = UiTestUtils.createDefaultTestProject("pendingFlash")
        val firstScene = project.defaultScene.name
        val otherScene = Scene("Other", project).apply { addSprite(Sprite("Background")) }
        project.addScene(otherScene)
        val script = UiTestUtils.getDefaultTestScript(project)
        script.addBrick(CameraBrick(!ON))
        val ready = ScriptEvaluationGateBrick.appendToScript(script)
        baseActivityTestRule.launchActivity()
        onView(ViewMatchers.withId(R.id.button_play)).perform(ViewActions.click())
        ready.waitUntilEvaluated(10_000)

        val manager = checkNotNull(StageActivity.getActiveCameraManager())
        val flash = FlashAction().apply { flashOn = true }
        // A second script can change scenes in the frame that posted the flash request.
        onMainThread {
            onRenderThread {
                assertFalse(flash.act(0f))
                StageActivity.stageListener.transitionToScene(otherScene.name)
            }
        }
        onMainThread {
            assertFalse("The next scene must not inherit a pending flash", manager.flashOn)
        }

        onRenderThread {
            StageActivity.stageListener.transitionToScene(firstScene)
            assertFalse(flash.act(0f))
        }
        onMainThread { assertTrue(manager.flashOn) }
        onRenderThread { assertTrue(flash.act(0f)) }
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

    // Keep the UI turn open until the render thread posts its work, then let that work drain
    // before the next UI turn. Propagate failures to the test thread and bound both waits.
    private fun onMainThread(block: () -> Unit) {
        val task = FutureTask { block() }
        Handler(Looper.getMainLooper()).post(task)
        task.get(5, TimeUnit.SECONDS)
    }

    private fun onRenderThread(block: () -> Unit) {
        val task = FutureTask { block() }
        Gdx.app.postRunnable(task)
        task.get(3, TimeUnit.SECONDS)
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
        val provider = ProcessCameraProvider.getInstance(ApplicationProvider.getApplicationContext())
            .get(10, TimeUnit.SECONDS)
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
        val provider = ProcessCameraProvider.getInstance(ApplicationProvider.getApplicationContext())
            .get(10, TimeUnit.SECONDS)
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

    companion object {
        private const val FRAME_RETRY_MS = 100L
        private const val FRONT = true
        private const val ON = true
    }
}
