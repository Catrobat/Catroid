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

package org.catrobat.catroid.stage

import com.badlogic.gdx.scenes.scene2d.Action
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction
import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.content.actions.CameraBrickAction
import org.catrobat.catroid.content.actions.ChooseCameraAction
import org.catrobat.catroid.content.actions.FlashAction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CameraActionTest {
    private val previousStage = StageActivity.activeStageActivity
    private val previousListener = StageActivity.stageListener
    private val stage = mock(StageActivity::class.java)
    private val camera = mock(CameraManager::class.java)
    private val listener = mock(StageListener::class.java)
    private val originalRun = CameraManager.SceneState()
    private val uiTasks = ConcurrentLinkedQueue<Runnable>()
    private val renderThread = Executors.newSingleThreadExecutor()

    @Before
    fun setUp() {
        StageActivity.stageListener = listener
        `when`(listener.sceneRun).thenReturn(originalRun)
        stage.cameraManager = camera
        StageActivity.activeStageActivity = WeakReference(stage)
        doAnswer {
            uiTasks.add(it.getArgument<Runnable>(0))
            null
        }.`when`(stage).runOnUiThread(any(Runnable::class.java))
    }

    @After
    fun tearDown() {
        renderThread.shutdownNow()
        StageActivity.activeStageActivity = previousStage
        StageActivity.stageListener = previousListener
    }

    // During a resize the UI thread waits for the frame. It cannot run a posted task until act returns.
    private fun render(action: Action): Boolean =
        renderThread.submit<Boolean> { action.act(0.016f) }.get(5, TimeUnit.SECONDS)

    @Test
    fun cameraOnLetsTheFrameFinishWhileTheUiThreadWaitsForResize() {
        val action = CameraBrickAction().apply { active = true }

        assertFalse("The camera brick must still be pending", render(action))
        assertFalse(render(action))
        verifyNoInteractions(camera)
        assertEquals(1, uiTasks.size)

        uiTasks.remove().run()
        assertTrue(render(action))
        verify(camera).startPreview()
        assertTrue(uiTasks.isEmpty())
    }

    @Test
    fun previewWaitsForTheRearCameraSelection() {
        val sequence = SequenceAction(
            ChooseCameraAction().apply { setBackCamera() },
            CameraBrickAction().apply { active = true }
        ).apply { actor = Actor() }

        assertFalse(render(sequence))
        assertFalse(render(sequence))
        assertEquals(1, uiTasks.size)
        uiTasks.remove().run()
        val calls = inOrder(camera)
        calls.verify(camera).switchToBackCamera()
        calls.verifyNoMoreInteractions()

        assertFalse(render(sequence))
        assertFalse(render(sequence))
        assertEquals(1, uiTasks.size)
        uiTasks.remove().run()
        assertTrue(render(sequence))
        calls.verify(camera).startPreview()
        calls.verifyNoMoreInteractions()
    }

    @Test
    fun switchingToFrontStoppingPreviewAndTurningOnFlashEachRunOnceOnTheUiThread() {
        val actions = listOf(
            ChooseCameraAction().apply { setFrontCamera() },
            CameraBrickAction().apply { active = false },
            FlashAction().apply { flashOn = true }
        )
        for (action in actions) {
            assertFalse(render(action))
            assertFalse(render(action))
            assertEquals(1, uiTasks.size)
            uiTasks.remove().run()
            assertTrue(render(action))
        }

        inOrder(camera).apply {
            verify(camera).switchToFrontCamera()
            verify(camera).stopPreview()
            verify(camera).enableFlash(anyList())
        }
        verifyNoMoreInteractions(camera)
    }

    @Test
    fun aDeferredFlashIsPostedOnlyOnceWhenItsSceneContinues() {
        val action = FlashAction().apply { flashOn = true }
        assertFalse(render(action))

        `when`(listener.sceneRun).thenReturn(CameraManager.SceneState())
        uiTasks.remove().run()
        assertFalse(render(action))
        assertTrue(uiTasks.isEmpty())
        verifyNoInteractions(camera)

        `when`(listener.sceneRun).thenReturn(originalRun)
        assertFalse(render(action))
        assertFalse(render(action))
        assertEquals(1, uiTasks.size)
        uiTasks.remove().run()
        assertTrue(render(action))
        verify(camera).enableFlash(anyList())
        verifyNoMoreInteractions(camera)
        assertTrue(uiTasks.isEmpty())
    }

    @Test
    fun changingScenesDuringCameraLookupDefersTheFlashUntilItsSceneContinues() {
        val flash = FlashAction().apply { flashOn = true }
        assertFalse(render(flash))

        // Complete another script's transition while the UI task is looking up the shared camera.
        mockStatic(StageActivity::class.java).use { activity ->
            activity.`when`<CameraManager> { StageActivity.getActiveCameraManager() }.thenAnswer {
                `when`(listener.sceneRun).thenReturn(CameraManager.SceneState())
                camera
            }
            uiTasks.remove().run()
        }
        verifyNoInteractions(camera)
        assertFalse(render(flash))
        assertTrue(uiTasks.isEmpty())

        `when`(listener.sceneRun).thenReturn(originalRun)
        assertFalse(render(flash))
        uiTasks.remove().run()
        assertTrue(render(flash))
        verify(camera).enableFlash(anyList())
        verifyNoMoreInteractions(camera)
    }

    @Test
    fun flashIsRecordedBeforeCameraWorkWithoutHoldingTheSceneLock() {
        val flash = FlashAction().apply { flashOn = true }
        assertFalse(render(flash))
        doAnswer {
            assertFalse(Thread.holdsLock(originalRun))
            assertTrue(originalRun.flash)
            `when`(listener.sceneRun).thenReturn(CameraManager.SceneState())
            null
        }.`when`(camera).enableFlash(anyList())

        uiTasks.remove().run()

        assertTrue(render(flash))
        verify(camera).enableFlash(anyList())
        assertFalse(listener.sceneRun.flash)
    }

    @Test
    fun restartingTheFlashBrickDiscardsItsPreviousRequest() {
        val action = FlashAction().apply { flashOn = true }
        assertFalse(render(action))
        action.restart()
        action.flashOn = false
        assertFalse(render(action))

        uiTasks.remove().run()
        assertFalse(render(action))
        verifyNoInteractions(camera)
        uiTasks.remove().run()
        assertTrue(render(action))
        verify(camera).disableFlash()
        verifyNoMoreInteractions(camera)
    }

    @Test
    fun aQueuedCameraBrickCannotAffectAReplacementStage() {
        val action = CameraBrickAction().apply { active = true }
        assertFalse(render(action))
        val replacement = mock(StageActivity::class.java)
        val otherCamera = mock(CameraManager::class.java)
        replacement.cameraManager = otherCamera
        StageActivity.activeStageActivity = WeakReference(replacement)

        uiTasks.remove().run()
        assertTrue(render(action))
        verifyNoInteractions(camera, otherCamera)
    }

    @Test
    fun aMissingStageDoesNotStallTheScript() {
        StageActivity.activeStageActivity = null
        assertTrue(render(CameraBrickAction()))
        assertTrue(uiTasks.isEmpty())
    }
}
