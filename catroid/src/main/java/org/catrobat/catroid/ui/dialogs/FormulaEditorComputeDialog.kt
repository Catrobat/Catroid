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

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.input.InputManager
import android.os.Bundle
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.bluetooth.base.BluetoothDevice
import org.catrobat.catroid.bluetooth.base.BluetoothDeviceService
import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.camera.ComputeCamera
import org.catrobat.catroid.camera.VisualDetectionHandler
import org.catrobat.catroid.camera.mlkitdetectors.FaceNameDetector
import org.catrobat.catroid.camera.mlkitdetectors.ObjectDetectorResults
import org.catrobat.catroid.common.CatroidService
import org.catrobat.catroid.common.ServiceProvider
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement.ElementType
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.formulaeditor.SensorLoudness
import org.catrobat.catroid.formulaeditor.SensorCustomEvent
import org.catrobat.catroid.formulaeditor.SensorCustomEventListener
import org.catrobat.catroid.stage.gamepad.GamepadUsage
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment
import org.catrobat.catroid.utils.NumberFormats
import org.catrobat.catroid.utils.ShowTextUtils.AndroidStringProvider

open class FormulaEditorComputeDialog(
    private val context: Context,
    private val scope: Scope
) : AlertDialog(context), SensorEventListener, SensorCustomEventListener {
    private var needsCamera = false
    private var camera: ComputeCamera? = null
    private var cameraManager: CameraManager? = null
    private var formulaToCompute: Formula? = null
    private var computeTextView: TextView? = null
    private var gamepadInput: FormulaEditorGamepadInput? = null

    private val objectDetectionListener: () -> Unit = {
        if (cameraManager != null) {
            computeTextView?.post {
                showFormulaResult(scope, AndroidStringProvider(context))
            }
        }
    }
    private val faceNameListener: () -> Unit = {
        if (cameraManager != null) {
            computeTextView?.post {
                showFormulaResult(scope, AndroidStringProvider(context))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val projectManager = ProjectManager.getInstance()
        if (needsCamera) {
            // The camera surface also shows through transparent window insets when center-cropped.
            window?.setBackgroundDrawableResource(R.color.app_background)
            setContentView(R.layout.dialog_formulaeditor_distance)
            val header = scope.project?.xmlHeader
            if (header != null && header.virtualScreenWidth > header.virtualScreenHeight) {
                findViewById<ComputeCameraControls>(R.id.compute_camera_controls)?.turnForLandscape()
            }
            computeTextView = findViewById(R.id.formula_editor_compute_dialog_textview)
            camera = ComputeCamera(
                context, scope.project, checkNotNull(findViewById(R.id.compute_camera_preview)),
                checkNotNull(findViewById(R.id.compute_camera_switch))
            ) { showFormulaResult(scope, AndroidStringProvider(context)) }
        } else if (projectManager.isCurrentProjectLandscapeMode) {
            setContentView(R.layout.dialog_formulaeditor_compute_landscape)
            computeTextView = findViewById(R.id.formula_editor_compute_dialog_textview_landscape_mode)
        } else {
            setContentView(R.layout.dialog_formulaeditor_compute)
            computeTextView = findViewById(R.id.formula_editor_compute_dialog_textview)
        }
        showFormulaResult(scope, AndroidStringProvider(context))
    }

    fun setFormula(formula: Formula) {
        formulaToCompute = formula

        val resourcesSet = Brick.ResourcesSet()
        formula.addRequiredResources(resourcesSet)
        needsCamera = resourcesSet.contains(Brick.CAMERA_DISTANCE)

        if (resourcesSet.contains(Brick.MICROPHONE)) {
            SensorHandler.getInstance(context).setSensorLoudness(SensorLoudness())
        }

        if (resourcesSet.contains(Brick.BLUETOOTH_LEGO_NXT)) {
            val btService = ServiceProvider.getService<BluetoothDeviceService>(CatroidService.BLUETOOTH_DEVICE_SERVICE)
            btService.connectDevice(BluetoothDevice.LEGO_NXT, context)
        }

        if (resourcesSet.contains(Brick.BLUETOOTH_LEGO_EV3)) {
            val btService = ServiceProvider.getService<BluetoothDeviceService>(CatroidService.BLUETOOTH_DEVICE_SERVICE)
            btService.connectDevice(BluetoothDevice.LEGO_EV3, context)
        }

        if (resourcesSet.contains(Brick.BLUETOOTH_SENSORS_ARDUINO)) {
            val btService = ServiceProvider.getService<BluetoothDeviceService>(CatroidService.BLUETOOTH_DEVICE_SERVICE)
            btService.connectDevice(BluetoothDevice.ARDUINO, context)
        }

        if (resourcesSet.contains(Brick.BLUETOOTH_PHIRO)) {
            val btService = ServiceProvider.getService<BluetoothDeviceService>(CatroidService.BLUETOOTH_DEVICE_SERVICE)
            btService.connectDevice(BluetoothDevice.PHIRO, context)
        }

        if (formula.containsElement(ElementType.SENSOR)) {
            SensorHandler.startSensorListener(context)
            SensorHandler.registerListener(this)
        }

        if (requiresVisualDetection(resourcesSet)) {
            cameraManager = CameraManager(context.findHostActivity())
            cameraManager?.startDetection()
            VisualDetectionHandler.addListener(this)
            ObjectDetectorResults.addListener(objectDetectionListener)
            if (resourcesSet.contains(Brick.FACE_NAME_DETECTION)) {
                FaceNameDetector.addListener(faceNameListener)
            }
        }

        val usedGamepadButtons =
            GamepadUsage.buttonsForCompute(formula, ProjectManager.getInstance().currentProject)
        val usedGamepadSticks = GamepadUsage.sticksUsedBy(formula)
        gamepadInput = if (usedGamepadButtons.isEmpty() && usedGamepadSticks.isEmpty()) {
            null
        } else {
            FormulaEditorGamepadInput(
                usedButtons = usedGamepadButtons,
                usedSticks = usedGamepadSticks,
                swapsFaceButtons = SettingsFragment.isGamepadFaceButtonSwapEnabled(context),
                pressBack = ::cancel
            ) { showFormulaResult(scope, AndroidStringProvider(context)) }
        }
    }

    override fun onStart() {
        super.onStart()
        camera?.start()
        gamepadInput?.start(context.getSystemService(InputManager::class.java))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            gamepadInput?.releaseAll()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        gamepadInput?.dispatchKeyEvent(event) == true || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        gamepadInput?.dispatchGenericMotionEvent(event) == true || super.dispatchGenericMotionEvent(event)

    override fun onStop() {
        camera?.stop()
        VisualDetectionHandler.removeListener(this)
        gamepadInput?.stop()
        ObjectDetectorResults.removeListener(objectDetectionListener)
        FaceNameDetector.removeListener(faceNameListener)
        SensorHandler.unregisterListener(this)
        SensorHandler.stopSensorListeners()
        ServiceProvider.getService<BluetoothDeviceService>(CatroidService.BLUETOOTH_DEVICE_SERVICE).pause()
        cameraManager?.run {
            destroy()
            (previewView.parent as? ViewGroup)?.removeView(previewView)
        }
        cameraManager = null
        super.onStop()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        dismiss()
        return true
    }

    private fun requiresVisualDetection(resourcesSet: Brick.ResourcesSet): Boolean {
        return resourcesSet.contains(Brick.FACE_DETECTION) ||
            resourcesSet.contains(Brick.FACE_NAME_DETECTION) ||
            resourcesSet.contains(Brick.OBJECT_DETECTION) ||
            resourcesSet.contains(Brick.POSE_DETECTION) ||
            resourcesSet.contains(Brick.TEXT_DETECTION)
    }

    private fun Context.findHostActivity(): Activity {
        var currentContext: Context = this
        while (currentContext is ContextWrapper) {
            if (currentContext is Activity) return currentContext
            currentContext = currentContext.baseContext
        }
        return currentContext as? Activity
            ?: throw IllegalArgumentException("Formula editor context is not attached to an Activity")
    }

    private fun showFormulaResult(scope: Scope, stringProvider: Formula.StringProvider) {
        val textView = computeTextView ?: return
        val formula = formulaToCompute ?: return
        val evaluation = camera?.let { scope.copy(cameraDistance = it) } ?: scope
        val result = formula.getUserFriendlyString(stringProvider, evaluation)
        val text = NumberFormats.trimTrailingCharacters(result)
        if (camera == null) {
            setDialogTextView(textView, text)
        } else if (textView.text.toString() != text) {
            textView.text = text
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent?) {
        showFormulaResult(scope, AndroidStringProvider(context))
    }

    override fun onCustomSensorChanged(event: SensorCustomEvent?) {
        showFormulaResult(scope, AndroidStringProvider(context))
    }

    private fun setDialogTextView(textView: TextView, newString: String) {
        textView.post {
            textView.text = newString

            val params = textView.layoutParams
            val height = textView.lineCount * textView.lineHeight
            val heightMargin = (height * TEXT_HEIGHT_MARGIN_FACTOR).toInt()
            params.width = ViewGroup.LayoutParams.MATCH_PARENT
            params.height = height + heightMargin
            textView.layoutParams = params
        }
    }

    companion object {
        private const val TEXT_HEIGHT_MARGIN_FACTOR = 0.5
    }
}

/** Rotate the result and camera switch together, leaving the camera surface upright. */
class ComputeCameraControls(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    fun turnForLandscape() {
        getChildAt(0).rotation = CLOCKWISE
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val controls = getChildAt(0)
        if (controls.rotation == CLOCKWISE) {
            controls.measure(heightMeasureSpec, widthMeasureSpec)
            setMeasuredDimension(controls.measuredHeight, controls.measuredWidth)
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    private companion object {
        const val CLOCKWISE = 90f
    }
}
