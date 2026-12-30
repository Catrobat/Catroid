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
package org.catrobat.catroid.ui.dialogs

import android.app.Dialog
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.WindowManager.LayoutParams
import android.widget.Button
import com.badlogic.gdx.graphics.Color
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.mlkitdetectors.FaceNameDetector
import org.catrobat.catroid.cast.CastManager
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.content.actions.FaceNameTrainAction
import org.catrobat.catroid.embroidery.DSTFileGenerator
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.stage.ScreenshotSaverCallback
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageLifeCycleController
import org.catrobat.catroid.stage.StageListener
import org.catrobat.catroid.ui.ExportEmbroideryFileLauncher
import org.catrobat.catroid.utils.FileMetaDataExtractor
import org.catrobat.catroid.utils.ToastUtil
import java.io.File
import java.io.IOException

open class StageDialog(
    private val stageActivity: StageActivity,
    private val stageListener: StageListener,
    theme: Int
) : Dialog(stageActivity, theme), View.OnClickListener {
    private companion object {
        val TAG = StageDialog::class.java.simpleName
    }

    @Suppress("DEPRECATION")
    private val projectManager get() = ProjectManager.getInstance()

    private var restartPending = false
    open val isRestartPending get() = restartPending

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_stage)
        window?.apply {
            setLayout(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setBackgroundDrawableResource(R.color.transparent)
        }

        requireViewById<View>(R.id.stage_dialog_button_back).setOnClickListener(this)
        requireViewById<View>(R.id.stage_dialog_button_continue).setOnClickListener(this)
        requireViewById<View>(R.id.stage_dialog_button_restart).setOnClickListener(this)
        requireViewById<View>(R.id.stage_dialog_button_toggle_axes).setOnClickListener(this)
        requireViewById<View>(R.id.stage_dialog_button_screenshot).setOnClickListener(this)
        val maximize = requireViewById<View>(R.id.stage_dialog_button_maximize)
        if (stageActivity.isResizePossible) {
            maximize.setOnClickListener(this)
        } else {
            maximize.visibility = View.GONE
        }
    }

    override fun show() {
        super.show()
        val shareLayout = requireViewById<View>(R.id.stage_layout_linear_share)
        if (stageListener.embroideryPatternManager?.validPatternExists() == true) {
            shareLayout.visibility = View.VISIBLE
            requireViewById<View>(R.id.stage_dialog_button_share).setOnClickListener(this)
        } else {
            shareLayout.visibility = View.GONE
        }
    }

    override fun onClick(view: View) {
        if (restartPending) return
        when (view.id) {
            R.id.stage_dialog_button_back -> onBackPressed()
            R.id.stage_dialog_button_continue -> onContinuePressed()
            R.id.stage_dialog_button_restart -> onRestartPressed()
            R.id.stage_dialog_button_toggle_axes -> toggleAxes()
            R.id.stage_dialog_button_maximize -> stageListener.toggleScreenMode()
            R.id.stage_dialog_button_screenshot -> makeScreenshot()
            R.id.stage_dialog_button_share -> shareEmbroideryFile()
            else -> Log.w(TAG, "Unimplemented button clicked! This shouldn't happen!")
        }
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() {
        if (restartPending) return
        resetSprites()
        dismiss()
        stageActivity.exit()
        android.os.AsyncTask.execute { stageActivity.manageLoadAndFinish() }
    }

    private fun shareEmbroideryFile() {
        val pattern = stageListener.embroideryPatternManager
        if (pattern?.validPatternExists() == true) {
            val filename = FileMetaDataExtractor.encodeSpecialCharsForFileSystem(projectManager.currentProject.name)
            val generator = DSTFileGenerator(pattern.embroideryStream)
            val file = File(Constants.CACHE_DIRECTORY, filename + Constants.EMBROIDERY_FILE_EXTENSION)
            if (file.exists()) file.delete()

            try {
                if (file.createNewFile()) {
                    generator.writeToDSTFile(file)
                    ExportEmbroideryFileLauncher(stageActivity, file).startActivity()
                }
            } catch (exception: IOException) {
                ToastUtil.showError(stageActivity, R.string.error_embroidery_file_export)
                Log.e(TAG, "Writing to dst file failed", exception)
            }
        }
        dismiss()
    }

    private fun isCastReady(): Boolean {
        if (projectManager.currentProject.isCastProject && !CastManager.getInstance().isConnected) {
            ToastUtil.showError(context, stageActivity.getString(R.string.cast_error_not_connected_msg))
            return false
        }
        return true
    }

    open fun onContinuePressed() {
        if (!isCastReady()) return
        dismiss()
        SensorHandler.timerReferenceValue += SystemClock.uptimeMillis() - SensorHandler.timerPauseValue
        StageLifeCycleController.stageResume(stageActivity)
    }

    open fun onRestartPressed() {
        if (restartPending || StageActivity.stageListener !== stageListener || !isCastReady()) return

        // Keep the menu open so an intervening activity resume cannot start the old scene.
        restartPending = true
        SensorHandler.timerReferenceValue = SystemClock.uptimeMillis().toDouble()
        FaceNameDetector.reset()
        FaceNameTrainAction.onProgramStart()
        stageActivity.postRunnable {
            // Paused scripts still draw. Replace actors only between frames.
            if (StageActivity.stageListener === stageListener) {
                resetSprites()
                stageListener.reloadProject(this)
            }
        }
    }

    private fun makeScreenshot() {
        if (!isCastReady()) return
        val callback = object : ScreenshotSaverCallback {
            override fun screenshotSaved(success: Boolean) {
                if (success) {
                    ToastUtil.showSuccess(stageActivity, R.string.notification_screenshot_ok)
                    projectManager.changedProject(projectManager.currentProject.name)
                } else {
                    ToastUtil.showError(stageActivity, R.string.error_screenshot_failed)
                }
            }
        }
        stageListener.requestTakingScreenshot(Constants.SCREENSHOT_MANUAL_FILE_NAME, callback)
    }

    open fun onProjectReloaded() {
        stageActivity.runOnUiThread {
            restartPending = false
            if (StageActivity.stageListener !== stageListener ||
                stageActivity.isFinishing || stageActivity.isDestroyed
            ) {
                return@runOnUiThread
            }
            dismiss()
            if (stageActivity.isActivityResumed) {
                StageLifeCycleController.stageResume(stageActivity)
            }
        }
    }

    private fun toggleAxes() {
        val button = requireViewById<Button>(R.id.stage_dialog_button_toggle_axes)
        stageListener.axesOn = !stageListener.axesOn
        button.setText(if (stageListener.axesOn) R.string.stage_dialog_axes_off else R.string.stage_dialog_axes_on)
    }

    private fun resetSprites() {
        for (scene in projectManager.currentProject.sceneList) {
            for (sprite in scene.spriteList) {
                sprite.idToEventThreadMap.clear()
            }
        }
        for (scene in projectManager.currentProject.sceneList) {
            for (sprite in scene.spriteList) {
                sprite.embroideryThreadColor = Color.BLACK
            }
        }
    }
}
