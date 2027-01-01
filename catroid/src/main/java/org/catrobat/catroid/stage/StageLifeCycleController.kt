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

import android.content.pm.ActivityInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import android.view.WindowManager
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.badlogic.gdx.backends.android.surfaceview.GLSurfaceView20
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.bluetooth.base.BluetoothDeviceService
import org.catrobat.catroid.camera.mlkitdetectors.FaceNameDetector
import org.catrobat.catroid.cast.CastManager
import org.catrobat.catroid.common.CatroidService
import org.catrobat.catroid.common.ServiceProvider
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.actions.FaceNameTrainAction
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.devices.mindstorms.MindstormsException
import org.catrobat.catroid.devices.raspberrypi.RaspberryPiService
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.formulaeditor.UserDataWrapper
import org.catrobat.catroid.io.SoundManager
import org.catrobat.catroid.io.StageAudioFocus
import org.catrobat.catroid.pocketmusic.mididriver.MidiSoundManager
import org.catrobat.catroid.ui.dialogs.StageDialog
import org.catrobat.catroid.ui.runtimepermissions.RequiresPermissionTask
import org.catrobat.catroid.utils.ToastUtil
import org.koin.java.KoinJavaComponent.get

/**
 * Creates, pauses, resumes and destroys what a [StageActivity] needs to run a project.
 */
object StageLifeCycleController {
    private const val TAG = "StageLifeCycleController"
    private const val REQUEST_PERMISSIONS_STAGE_RESOURCE_CREATE = 601
    private const val COLOR_CHANNEL_BITS = 8

    private val bluetoothResources = setOf(
        Brick.BLUETOOTH_LEGO_NXT,
        Brick.BLUETOOTH_LEGO_EV3,
        Brick.BLUETOOTH_PHIRO,
        Brick.BLUETOOTH_SENSORS_ARDUINO,
        Brick.BLUETOOTH_MULTIPLAYER
    )

    @JvmStatic
    fun stageCreate(stageActivity: StageActivity) {
        val projectManager = ProjectManager.getInstance()
        val project = projectManager.currentProject
        if (project == null) {
            stageActivity.finish()
            Log.d(TAG, "no current project set, cowardly refusing to run")
            return
        }
        if (project.isCastProject && !CastManager.getInstance().isConnected) {
            ToastUtil.showError(stageActivity, R.string.cast_error_not_connected_msg)
            stageActivity.finish()
            return
        }

        StageActivity.numberOfSpritesCloned = 0
        stageActivity.requestedOrientation = if (projectManager.isCurrentProjectLandscapeMode) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        UserDataWrapper.resetAllUserData(project)
        project.sceneList.forEach { scene -> scene.firstStart = true }
        stageActivity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val stageListener = StageListener()
        StageActivity.stageListener = stageListener
        stageActivity.stageDialog = StageDialog(stageActivity, stageListener, R.style.StageDialog)
        stageActivity.brickDialogManager = BrickDialogManager(stageActivity)
        stageActivity.calculateScreenSizes()

        val configuration = AndroidApplicationConfiguration().apply {
            r = COLOR_CHANNEL_BITS
            g = COLOR_CHANNEL_BITS
            b = COLOR_CHANNEL_BITS
            a = if (project.isCastProject) 0 else COLOR_CHANNEL_BITS
        }
        stageActivity.configuration = configuration
        if (project.isCastProject) {
            stageActivity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            stageActivity.setContentView(R.layout.activity_stage_gamepad)
            CastManager.getInstance().initializeGamepadActivity(stageActivity)
            val stageView = stageActivity.initializeForView(stageListener, configuration) as GLSurfaceView20
            stageView.holder.setFormat(PixelFormat.OPAQUE)
            CastManager.getInstance().addStageViewToLayout(stageView)
        } else {
            stageActivity.initialize(stageListener, configuration)
            // Only the local stage needs transparency for the camera preview underneath it.
            (stageActivity.gdxGraphics.view as? SurfaceView)?.let { glView ->
                glView.holder.setFormat(PixelFormat.TRANSLUCENT)
                glView.setZOrderMediaOverlay(true)
            }
        }
        stageActivity.stageAudioFocus = StageAudioFocus(stageActivity)
        val stageResourceHolder = StageResourceHolder(stageActivity)
        stageActivity.stageResourceHolder = stageResourceHolder
        MidiSoundManager.getInstance().reset()

        val requiredPermissions = runtimePermissions()
        if (requiredPermissions.isEmpty()) {
            stageResourceHolder.initResources()
        } else {
            object : RequiresPermissionTask(
                REQUEST_PERMISSIONS_STAGE_RESOURCE_CREATE,
                requiredPermissions,
                R.string.runtime_permission_general
            ) {
                override fun task() {
                    stageResourceHolder.initResources()
                }
            }.execute(stageActivity)
        }
    }

    @JvmStatic
    fun stagePause(stageActivity: StageActivity) {
        if (!hasRuntimePermissions(stageActivity)) {
            return
        }
        disableNfcForegroundDispatch(stageActivity)
        spritesOnStage(stageActivity).forEach { sprite -> sprite.look.pauseParticleEffect() }
        get(SpeechRecognitionHolderFactory::class.java).instance.destroy()

        SensorHandler.timerPauseValue = SystemClock.uptimeMillis().toDouble()
        SensorHandler.stopSensorListeners()
        FaceNameDetector.onStagePaused()
        SoundManager.getInstance().pause()
        MidiSoundManager.getInstance().pause()
        StageActivity.stageListener?.menuPause()
        stageActivity.stageAudioFocus?.releaseAudioFocus()
        stageActivity.cameraManager?.pause()
        bluetoothDeviceService()?.pause()
        stageActivity.vibrationManager?.pause()
        if (ProjectManager.getInstance().currentProject?.isCastProject == true) {
            CastManager.getInstance().setRemoteLayoutToPauseScreen()
        }
    }

    @JvmStatic
    fun stageResume(stageActivity: StageActivity) {
        if (stageActivity.dialogIsShowing() || !hasRuntimePermissions(stageActivity)) {
            return
        }
        val projectManager = ProjectManager.getInstance()
        val project = projectManager.currentProject ?: return
        val resourcesSet = project.requiredResources

        SensorHandler.startSensorListener(stageActivity)
        val playingSprites = projectManager.currentlyPlayingScene?.spriteList.orEmpty()
        if (playingSprites.any { sprite -> sprite.playSoundBricks.isNotEmpty() }) {
            stageActivity.stageAudioFocus?.requestAudioFocus()
        }
        spritesOnStage(stageActivity).forEach { sprite -> sprite.look.resumeParticleEffect() }
        resumeDevices(stageActivity, resourcesSet)
        if (project.isCastProject) {
            CastManager.getInstance().resumeRemoteLayoutFromPauseScreen()
        }
        SoundManager.getInstance().resume()
        MidiSoundManager.getInstance().resume()
        if (stageActivity.stageResourceHolder?.initFinished() == true) {
            StageActivity.stageListener?.menuResume()
        }
    }

    @JvmStatic
    fun stageDestroy(stageActivity: StageActivity) {
        TextToSpeechHolder.instance.shutDownTextToSpeech(stageActivity)
        if (isReplacedByNewerStage(stageActivity)) {
            // Android destroys this stage only after a newer stage has started. The shared stage
            // state, such as the stage listener and the sensors, belongs to the newer stage now.
            Log.d(TAG, "A newer stage is running, so only the resources of this stage are released")
            releaseOwnResources(stageActivity)
            if (stageActivity.isFinishing) {
                FaceNameTrainAction.onReplacedStageLeft()
            }
            releaseSharedDevicesUnlessNewerStageUsesThem(stageActivity)
            return
        }
        val projectManager = ProjectManager.getInstance()
        val project = projectManager.currentProject
        if (hasRuntimePermissions(stageActivity)) {
            releaseOwnResources(stageActivity)
            bluetoothDeviceService()?.destroy()
            SensorHandler.destroy()
            // The name of this run must not show in the formula editor afterwards.
            FaceNameDetector.reset()
            if (project?.isCastProject == true) {
                CastManager.getInstance().onStageDestroyed()
            }
            stageActivity.manageLoadAndFinish()
            StageActivity.stageListener = null
        }
        if (stageActivity.isFinishing) {
            // The user left the stage. A stage Android recreates keeps a picker result that is still waiting.
            FaceNameTrainAction.onStageLeft()
        }
        resetProjectDrawingState(project)
        projectManager.currentlyPlayingScene = projectManager.currentlyEditedScene
    }

    private fun resumeDevices(stageActivity: StageActivity, resourcesSet: Brick.ResourcesSet) {
        stageActivity.vibrationManager?.resume()
        if (resourcesSet.any { resource -> resource in bluetoothResources }) {
            startBluetoothDevices()
        }
        stageActivity.cameraManager?.resume()
        if (resourcesSet.contains(Brick.TEXT_TO_SPEECH)) {
            stageActivity.stageAudioFocus?.requestAudioFocus()
        }
        if (resourcesSet.contains(Brick.NFC_ADAPTER)) {
            stageActivity.nfcAdapter?.enableForegroundDispatch(
                stageActivity, stageActivity.pendingIntent, null, null
            )
        }
    }

    private fun startBluetoothDevices() {
        try {
            bluetoothDeviceService()?.start()
        } catch (mindstormsException: MindstormsException) {
            Log.e(TAG, "Starting the Bluetooth devices failed", mindstormsException)
        }
    }

    private fun disableNfcForegroundDispatch(stageActivity: StageActivity) {
        val nfcAdapter = stageActivity.nfcAdapter ?: return
        try {
            nfcAdapter.disableForegroundDispatch(stageActivity)
        } catch (illegalStateException: IllegalStateException) {
            Log.e(TAG, "Disabling NFC foreground dispatching went wrong!", illegalStateException)
        }
    }

    private fun isReplacedByNewerStage(stageActivity: StageActivity): Boolean {
        val activeStage = StageActivity.activeStageActivity?.get()
        return activeStage != null && activeStage !== stageActivity
    }

    /**
     * All stages share the connected Bluetooth devices and one Raspberry Pi connection, which a stage that a brick
     * finishes keeps open until it is destroyed. A newer stage takes over what its project uses: it starts all
     * connected Bluetooth devices and connects the Raspberry Pi for itself. It does neither before it has its
     * permissions, so until then everything still belongs to the replaced stage.
     */
    private fun releaseSharedDevicesUnlessNewerStageUsesThem(replacedStage: StageActivity) {
        val newerProjectResources = ProjectManager.getInstance()?.currentProject?.requiredResources
        val resourcesInUse: Set<Int> =
            newerProjectResources?.takeIf { hasRuntimePermissions(replacedStage) }.orEmpty()
        if (resourcesInUse.none { resource -> resource in bluetoothResources }) {
            bluetoothDeviceService()?.destroy()
        }
        if (Brick.SOCKET_RASPI !in resourcesInUse) {
            RaspberryPiService.getInstance().disconnect()
        }
    }

    private fun releaseOwnResources(stageActivity: StageActivity) {
        stageActivity.brickDialogManager?.dismissAllDialogs()
        stageActivity.vibrationManager = null
        stageActivity.cameraManager?.destroy()
        stageActivity.cameraManager = null
    }

    private fun resetProjectDrawingState(project: Project?) {
        project?.sceneList?.forEach { scene ->
            scene.spriteList.forEach { sprite -> sprite.resetDrawingState() }
        }
    }

    private fun spritesOnStage(stageActivity: StageActivity): List<Sprite> =
        (stageActivity.applicationListener as? StageListener)?.spritesFromStage.orEmpty()

    private fun bluetoothDeviceService(): BluetoothDeviceService? =
        ServiceProvider.getService(CatroidService.BLUETOOTH_DEVICE_SERVICE)

    private fun hasRuntimePermissions(stageActivity: StageActivity): Boolean =
        RequiresPermissionTask.checkPermission(stageActivity, runtimePermissions())

    private fun runtimePermissions(): List<String> =
        StageResourceHolder.getProjectsRuntimePermissionList(Build.VERSION.SDK_INT)
}
