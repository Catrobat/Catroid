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

import android.graphics.PointF
import android.speech.tts.TextToSpeech
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.bluetooth.base.BluetoothDeviceService
import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.common.CatroidService
import org.catrobat.catroid.common.ServiceProvider
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.actions.FaceNameTrainAction
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.devices.raspberrypi.RPiSocketConnection
import org.catrobat.catroid.devices.raspberrypi.RaspberryPiService
import org.catrobat.catroid.embroidery.RunningStitchType
import org.catrobat.catroid.ui.runtimepermissions.RequiresPermissionTask
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import java.lang.ref.WeakReference

class StageLifeCycleControllerTest {

    @Before
    fun setUp() {
        // Other tests may leave a stage behind, which would count as a newer, running stage here.
        StageActivity.activeStageActivity = null
        FaceNameTrainAction.resetStateForTest(null)
    }

    @After
    fun tearDown() {
        RaspberryPiService.getInstance().connection = null
        StageActivity.stageListener = null
        StageActivity.activeStageActivity = null
        FaceNameTrainAction.resetStateForTest(null)
    }

    @Test
    fun testStageDestroyOfALeftStageAfterNewerStageStartedDropsOnlyItsPickerResult() {
        val leftStage = mock(StageActivity::class.java)
        org.mockito.Mockito.`when`(leftStage.isFinishing).thenReturn(true)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        // No brick runs on the current stage yet, so the photos the user picked wait for one.
        FaceNameTrainAction.onPickerResult(FaceNameTrainAction.REQUEST_CODE, StageActivity.RESULT_CANCELED, null)
        val newerStageBrick = mock(FaceNameTrainAction::class.java)
        FaceNameTrainAction.currentInstance = newerStageBrick

        StageLifeCycleController.stageDestroy(leftStage)

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        assertNull(
            "The newer stage is no recreation of the left one, so the picker result of the left one is dropped",
            waitingPickerResult()
        )
        assertSame("The brick of the newer stage stays", newerStageBrick, FaceNameTrainAction.currentInstance)
    }

    @Test
    fun testStageDestroyOfALeftStageAfterNewerStageStartedDropsTheNameOfItsPickerResult() {
        val leftStage = mock(StageActivity::class.java)
        org.mockito.Mockito.`when`(leftStage.isFinishing).thenReturn(true)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        // A brick of the newer stage may have taken the waiting result already, and its handler
        // runs on the main thread only after this stage is destroyed. It trains under this name.
        FaceNameTrainAction.setPendingNameForTest("Alice")

        StageLifeCycleController.stageDestroy(leftStage)

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        assertNull(
            "Without its name, the photos the user picked on the left stage are not trained",
            FaceNameTrainAction.getPendingNameForTest()
        )
    }

    @Test
    fun testStageDestroyOfALeftStageAfterNewerStageStartedKeepsTheNameWhileThePickerIsOpen() {
        val leftStage = mock(StageActivity::class.java)
        org.mockito.Mockito.`when`(leftStage.isFinishing).thenReturn(true)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        // The newer stage opened the picker, so the name belongs to its brick.
        FaceNameTrainAction.setPickerOpenForTest(true)
        FaceNameTrainAction.setPendingNameForTest("Bob")

        StageLifeCycleController.stageDestroy(leftStage)

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        assertEquals("Bob", FaceNameTrainAction.getPendingNameForTest())
    }

    /** The picker result that waits for a training brick; private, so it is read by reflection. */
    private fun waitingPickerResult(): Any? =
        FaceNameTrainAction::class.java.getDeclaredField("pendingPickerResult")
            .apply { isAccessible = true }
            .get(null)

    @Test
    fun testStageDestroyAfterNewerStageStartedKeepsTheSharedStageState() {
        val olderStage = mock(StageActivity::class.java)
        val olderStageCamera = mock(CameraManager::class.java)
        olderStage.cameraManager = olderStageCamera
        val newerStageListener = mock(StageListener::class.java)
        StageActivity.stageListener = newerStageListener
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        val mockProjectManager = mock(ProjectManager::class.java)
        val mockProject = mock(Project::class.java)

        val pmMock = mockStatic(ProjectManager::class.java)
        val rpMock = mockStatic(RequiresPermissionTask::class.java)
        val srhMock = mockStatic(StageResourceHolder::class.java)
        val spMock = mockStatic(ServiceProvider::class.java)

        try {
            val mockBluetoothDeviceService = mock(BluetoothDeviceService::class.java)
            spMock.`when`<Any> {
                ServiceProvider.getService(CatroidService.BLUETOOTH_DEVICE_SERVICE)
            }.thenReturn(mockBluetoothDeviceService)

            pmMock.`when`<Any> {
                ProjectManager.getInstance()
            }.thenReturn(mockProjectManager)
            org.mockito.Mockito.`when`(mockProjectManager.currentProject).thenReturn(mockProject)
            // The newer stage uses Bluetooth, so the connected devices are shared stage state too.
            val newerStageResources = Brick.ResourcesSet().apply { add(Brick.BLUETOOTH_LEGO_NXT) }
            org.mockito.Mockito.`when`(mockProject.requiredResources).thenReturn(newerStageResources)

            srhMock.`when`<Any> {
                StageResourceHolder.getProjectsRuntimePermissionList(anyInt())
            }.thenReturn(emptyList<String>())
            rpMock.`when`<Any> {
                RequiresPermissionTask.checkPermission(any(), any())
            }.thenReturn(true)

            StageLifeCycleController.stageDestroy(olderStage)

            // Also keeps the newer stage reachable: a collected mock would empty the WeakReference.
            assertSame(newerStage, StageActivity.activeStageActivity?.get())
            assertSame(newerStageListener, StageActivity.stageListener)
            verify(olderStage, never()).manageLoadAndFinish()
            verify(mockBluetoothDeviceService, never()).destroy()
            verify(mockProjectManager, never()).setCurrentlyPlayingScene(any())
            verify(olderStageCamera).destroy()
            assertNull(olderStage.cameraManager)
        } finally {
            pmMock.close()
            rpMock.close()
            srhMock.close()
            spMock.close()
        }
    }

    @Test
    fun destroyingAReplacedSpeakingStageShutsDownItsEngine() {
        val older = mock(StageActivity::class.java)
        val newer = mock(StageActivity::class.java)
        org.mockito.Mockito.`when`(older.isFinishing).thenReturn(true)
        mockConstruction(TextToSpeech::class.java).use { engines ->
            TextToSpeechHolder.instance.initTextToSpeech(older, mock(StageResourceHolder::class.java))
            StageActivity.activeStageActivity = WeakReference(newer)

            destroyWithNewerStageProject(older, Brick.ResourcesSet())

            verify(engines.constructed().single()).shutdown()
            assertSame(newer, StageActivity.activeStageActivity?.get())
        }
    }

    @Test
    fun destroyingAReplacedSpeakingStageKeepsTheNewSpeechEngine() {
        val older = mock(StageActivity::class.java)
        val newer = mock(StageActivity::class.java)
        val speech = Brick.ResourcesSet().apply { add(Brick.TEXT_TO_SPEECH) }
        mockConstruction(TextToSpeech::class.java).use { engines ->
            TextToSpeechHolder.instance.initTextToSpeech(older, mock(StageResourceHolder::class.java))
            TextToSpeechHolder.instance.initTextToSpeech(newer, mock(StageResourceHolder::class.java))
            StageActivity.activeStageActivity = WeakReference(newer)

            destroyWithNewerStageProject(older, speech)

            verify(engines.constructed().first()).shutdown()
            verify(engines.constructed().last(), never()).shutdown()
            assertSame(newer, StageActivity.activeStageActivity?.get())
            TextToSpeechHolder.instance.shutDownTextToSpeech(newer)
        }
    }

    @Test
    fun testStageDestroyAfterNewerStageStartedClosesTheRaspberryPiConnectionTheNewerStageDoesNotUse() {
        val leftStage = mock(StageActivity::class.java)
        org.mockito.Mockito.`when`(leftStage.isFinishing).thenReturn(true)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        // A stage finished by a brick does not disconnect when it is left, only when it is destroyed.
        val leftStageConnection = mock(RPiSocketConnection::class.java)
        RaspberryPiService.getInstance().connection = leftStageConnection

        destroyWithNewerStageProject(leftStage, Brick.ResourcesSet())

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        // The connection closes in the background, because closing waits for the Raspberry Pi.
        verify(leftStageConnection, timeout(CLOSE_TIMEOUT_MS)).disconnect()
        assertNull(RaspberryPiService.getInstance().connection)
    }

    @Test
    fun testStageDestroyAfterNewerStageStartedKeepsTheRaspberryPiConnectionOfTheNewerStage() {
        val leftStage = mock(StageActivity::class.java)
        org.mockito.Mockito.`when`(leftStage.isFinishing).thenReturn(true)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        val newerStageConnection = mock(RPiSocketConnection::class.java)
        RaspberryPiService.getInstance().connection = newerStageConnection
        val newerStageResources = Brick.ResourcesSet().apply { add(Brick.SOCKET_RASPI) }

        destroyWithNewerStageProject(leftStage, newerStageResources)

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        verify(newerStageConnection, never()).disconnect()
        assertSame(newerStageConnection, RaspberryPiService.getInstance().connection)
    }

    @Test
    fun testStageDestroyAfterNewerStageStartedDestroysTheBluetoothDevicesTheNewerStageDoesNotUse() {
        val leftStage = mock(StageActivity::class.java)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        // Pausing does not stop every device: an Arduino reports its sensors until it is destroyed.
        val bluetoothDeviceService = mock(BluetoothDeviceService::class.java)
        val newerStageResources = Brick.ResourcesSet().apply { add(Brick.TEXT_TO_SPEECH) }

        destroyWithNewerStageProject(leftStage, newerStageResources, bluetoothDeviceService)

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        verify(bluetoothDeviceService).destroy()
    }

    @Test
    fun testStageDestroyAfterNewerStageStartedKeepsTheBluetoothDevicesOfTheNewerStage() {
        val leftStage = mock(StageActivity::class.java)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        val bluetoothDeviceService = mock(BluetoothDeviceService::class.java)
        // A stage that uses Bluetooth starts every connected device, not only those of its project.
        val newerStageResources = Brick.ResourcesSet().apply { add(Brick.BLUETOOTH_SENSORS_ARDUINO) }

        destroyWithNewerStageProject(leftStage, newerStageResources, bluetoothDeviceService)

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        verify(bluetoothDeviceService, never()).destroy()
    }

    @Test
    fun testStageDestroyWhileNewerStageWaitsForItsPermissionsClosesTheRaspberryPiConnection() {
        val leftStage = mock(StageActivity::class.java)
        org.mockito.Mockito.`when`(leftStage.isFinishing).thenReturn(true)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        // The newer stage connects only with its permissions, so this connection is still the one of the left stage.
        val leftStageConnection = mock(RPiSocketConnection::class.java)
        RaspberryPiService.getInstance().connection = leftStageConnection
        val newerStageResources = Brick.ResourcesSet().apply { add(Brick.SOCKET_RASPI) }

        destroyWithNewerStageProject(leftStage, newerStageResources, newerStageHasPermissions = false)

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        verify(leftStageConnection, timeout(CLOSE_TIMEOUT_MS)).disconnect()
        assertNull(RaspberryPiService.getInstance().connection)
    }

    @Test
    fun testStageDestroyWhileNewerStageWaitsForItsPermissionsDestroysTheBluetoothDevices() {
        val leftStage = mock(StageActivity::class.java)
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        val bluetoothDeviceService = mock(BluetoothDeviceService::class.java)
        val newerStageResources = Brick.ResourcesSet().apply { add(Brick.BLUETOOTH_SENSORS_ARDUINO) }

        destroyWithNewerStageProject(
            leftStage, newerStageResources, bluetoothDeviceService, newerStageHasPermissions = false
        )

        assertSame(newerStage, StageActivity.activeStageActivity?.get())
        verify(bluetoothDeviceService).destroy()
    }

    /** Destroys [stage] while the current project, the one of the newer stage, needs [requiredResources]. */
    private fun destroyWithNewerStageProject(
        stage: StageActivity,
        requiredResources: Brick.ResourcesSet,
        bluetoothDeviceService: BluetoothDeviceService = mock(BluetoothDeviceService::class.java),
        newerStageHasPermissions: Boolean = true
    ) {
        val mockProjectManager = mock(ProjectManager::class.java)
        val mockProject = mock(Project::class.java)
        org.mockito.Mockito.`when`(mockProjectManager.currentProject).thenReturn(mockProject)
        org.mockito.Mockito.`when`(mockProject.requiredResources).thenReturn(requiredResources)

        val pmMock = mockStatic(ProjectManager::class.java)
        val rpMock = mockStatic(RequiresPermissionTask::class.java)
        val srhMock = mockStatic(StageResourceHolder::class.java)
        val spMock = mockStatic(ServiceProvider::class.java)

        try {
            pmMock.`when`<Any> {
                ProjectManager.getInstance()
            }.thenReturn(mockProjectManager)
            spMock.`when`<Any> {
                ServiceProvider.getService(CatroidService.BLUETOOTH_DEVICE_SERVICE)
            }.thenReturn(bluetoothDeviceService)
            srhMock.`when`<Any> {
                StageResourceHolder.getProjectsRuntimePermissionList(anyInt())
            }.thenReturn(emptyList<String>())
            rpMock.`when`<Any> {
                RequiresPermissionTask.checkPermission(any(), any())
            }.thenReturn(newerStageHasPermissions)

            StageLifeCycleController.stageDestroy(stage)
        } finally {
            pmMock.close()
            rpMock.close()
            srhMock.close()
            spMock.close()
        }
    }

    @Test
    fun testStageDestroyDoesNotCrashWhenStageListenerIsNull() {
        val mockStageActivity = mock(StageActivity::class.java)
        val mockProjectManager = mock(ProjectManager::class.java)
        val mockProject = mock(Project::class.java)

        val pmMock = mockStatic(ProjectManager::class.java)
        val rpMock = mockStatic(RequiresPermissionTask::class.java)
        val srhMock = mockStatic(StageResourceHolder::class.java)
        val spMock = mockStatic(ServiceProvider::class.java)

        try {
            val mockBluetoothDeviceService = mock(BluetoothDeviceService::class.java)
            spMock.`when`<Any> {
                ServiceProvider.getService(CatroidService.BLUETOOTH_DEVICE_SERVICE)
            }.thenReturn(mockBluetoothDeviceService)

            pmMock.`when`<Any> {
                ProjectManager.getInstance()
            }.thenReturn(mockProjectManager)
            org.mockito.Mockito.`when`(mockProjectManager.currentProject).thenReturn(mockProject)
            org.mockito.Mockito.`when`(mockProjectManager.currentlyEditedScene).thenReturn(null)

            srhMock.`when`<Any> {
                StageResourceHolder.getProjectsRuntimePermissionList(anyInt())
            }.thenReturn(emptyList<String>())
            rpMock.`when`<Any> {
                RequiresPermissionTask.checkPermission(any(), any())
            }.thenReturn(true)

            StageActivity.stageListener = null

            StageLifeCycleController.stageDestroy(mockStageActivity)

            verify(mockStageActivity).manageLoadAndFinish()
            verify(mockBluetoothDeviceService).destroy()
            assertNull(StageActivity.stageListener)
        } finally {
            pmMock.close()
            rpMock.close()
            srhMock.close()
            spMock.close()
        }
    }

    @Test
    fun testStageDestroyResetsDrawingStateForNextFreshStart() {
        val mockStageActivity = mock(StageActivity::class.java)
        val mockProjectManager = mock(ProjectManager::class.java)
        val project = Project()
        val scene = Scene("scene", project)
        val sprite = Sprite("sprite")
        scene.addSprite(sprite)
        project.sceneList.add(scene)

        val previousPenConfiguration = sprite.penConfiguration
        val previousPlot = sprite.plot
        val previousRunningStitch = sprite.runningStitch

        sprite.penConfiguration.setPenDown(true)
        sprite.penConfiguration.addQueue()
        sprite.penConfiguration.addPosition(PointF(1f, 2f))

        sprite.plot.startNewPlotLine(PointF(0f, 0f))
        sprite.plot.resumePlot()
        sprite.plot.startNewCutLine(PointF(1f, 1f))
        sprite.plot.resumeCut()
        sprite.plot.startNewEngraveLine(PointF(2f, 2f))
        sprite.plot.resumeEngrave()

        sprite.runningStitch.activateStitching(sprite, mock(RunningStitchType::class.java))

        val pmMock = mockStatic(ProjectManager::class.java)
        val rpMock = mockStatic(RequiresPermissionTask::class.java)
        val srhMock = mockStatic(StageResourceHolder::class.java)
        val spMock = mockStatic(ServiceProvider::class.java)

        try {
            val mockBluetoothDeviceService = mock(BluetoothDeviceService::class.java)
            spMock.`when`<Any> {
                ServiceProvider.getService(CatroidService.BLUETOOTH_DEVICE_SERVICE)
            }.thenReturn(mockBluetoothDeviceService)

            pmMock.`when`<Any> {
                ProjectManager.getInstance()
            }.thenReturn(mockProjectManager)
            org.mockito.Mockito.`when`(mockProjectManager.currentProject).thenReturn(project)
            org.mockito.Mockito.`when`(mockProjectManager.currentlyEditedScene).thenReturn(scene)

            srhMock.`when`<Any> {
                StageResourceHolder.getProjectsRuntimePermissionList(anyInt())
            }.thenReturn(emptyList<String>())
            rpMock.`when`<Any> {
                RequiresPermissionTask.checkPermission(any(), any())
            }.thenReturn(true)

            StageActivity.stageListener = mock(StageListener::class.java)

            StageLifeCycleController.stageDestroy(mockStageActivity)

            assertNotSame(previousPenConfiguration, sprite.penConfiguration)
            assertFalse(sprite.penConfiguration.isPenDown)
            assertTrue(sprite.penConfiguration.positions.isEmpty)

            assertNotSame(previousPlot, sprite.plot)
            assertFalse(sprite.plot.isPlotting())
            assertFalse(sprite.plot.isCutting())
            assertFalse(sprite.plot.isEngraving())
            assertTrue(sprite.plot.data().isEmpty())
            assertTrue(sprite.plot.cutDataPointLists.isEmpty())
            assertTrue(sprite.plot.engraveDataPointLists.isEmpty())

            assertNotSame(previousRunningStitch, sprite.runningStitch)
            assertFalse(sprite.runningStitch.isRunning)
            assertNull(StageActivity.stageListener)
        } finally {
            pmMock.close()
            rpMock.close()
            srhMock.close()
            spMock.close()
        }
    }

    companion object {
        private const val CLOSE_TIMEOUT_MS = 1000L
    }
}
