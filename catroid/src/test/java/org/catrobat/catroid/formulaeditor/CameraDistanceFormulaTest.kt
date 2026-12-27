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
package org.catrobat.catroid.formulaeditor

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import androidx.appcompat.app.AppCompatActivity
import org.catrobat.catroid.ui.dialogs.FormulaEditorComputeDialog
import org.robolectric.shadows.ShadowLooper
import android.os.Build
import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.camera.CameraManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.SayBubbleBrick
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.ui.recyclerview.fragment.CategoryListItems
import org.catrobat.catroid.ui.runtimepermissions.BrickResourcesToRuntimePermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent
import org.mockito.Mockito
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], qualifiers = "de")
class CameraDistanceFormulaTest {
    @Test
    fun computeDistanceHasItsOwnVisiblePreviewAndNeverReadsFromTheStage() {
        checkComputePreview(1080, 1920)
    }

    @Test
    fun landscapeComputeKeepsTheCameraUprightInThePortraitEditor() {
        checkComputePreview(1920, 1080)
    }

    @Test
    fun squareComputeKeepsTheCroppedSurfaceInsideTheDialog() {
        checkComputePreview(1080, 1080)
    }

    private fun checkComputePreview(width: Int, height: Int) {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.Catroid)
        val project = Project(activity, "Camera compute")
        project.xmlHeader.virtualScreenWidth = width
        project.xmlHeader.virtualScreenHeight = height
        val sprite = Sprite("Robot")
        project.defaultScene.addSprite(sprite)
        val manager = ProjectManager.getInstance()
        manager.currentProject = project
        manager.currentSprite = sprite
        manager.currentlyEditedScene = project.defaultScene
        val scope = Scope(project, sprite, SequenceAction())
        val dialog = FormulaEditorComputeDialog(activity, scope)
        val element = FormulaElement(FormulaElement.ElementType.FUNCTION, Functions.CAMERA_DISTANCE_AT_XY.name, null)
        element.setLeftChild(FormulaElement(FormulaElement.ElementType.NUMBER, "0", null))
        element.setRightChild(FormulaElement(FormulaElement.ElementType.NUMBER, "0", null))
        val stageCamera = Mockito.mock(CameraManager::class.java)
        try {
            Mockito.mockStatic(StageActivity::class.java).use { stage ->
                stage.`when`<CameraManager> { StageActivity.getActiveCameraManager() }.thenReturn(stageCamera)
                dialog.setFormula(Formula(element))
                dialog.show()
                ShadowLooper.shadowMainLooper().idle()
                val preview = dialog.findViewById<android.view.View>(R.id.compute_camera_preview)
                assertTrue(checkNotNull(preview).isShown)
                val params = preview.layoutParams
                // The video fills the screen on stage, including when a shared project has another shape.
                val display = activity.resources.displayMetrics
                val ratio = display.widthPixels.toDouble() / display.heightPixels
                assertEquals(ratio, params.width.toDouble() / params.height, 0.01)
                // A scaled SurfaceView is visible through transparent dialog background insets.
                val background = checkNotNull(dialog.window?.decorView?.background)
                assertTrue(background is ColorDrawable)
                assertEquals(255, background.alpha)
                assertEquals(false, background.getPadding(android.graphics.Rect()))
                val controls = checkNotNull(dialog.findViewById<android.view.ViewGroup>(R.id.compute_camera_controls))
                assertEquals(if (width > height) 90f else 0f, controls.getChildAt(0).rotation, 0f)
                Mockito.verifyNoInteractions(stageCamera)
            }
        } finally {
            dialog.dismiss()
            manager.resetProjectManager()
            activity.finish()
        }
    }

    @Test
    fun forwardsBothCoordinatesAndSkipsTheCameraForInvalidInput() {
        val camera = Mockito.mock(CameraManager::class.java)
        Mockito.`when`(camera.distanceAt(-12.5, 37.0)).thenReturn(25.0)
        val element = FormulaElement(FormulaElement.ElementType.FUNCTION, Functions.CAMERA_DISTANCE_AT_XY.name, null)
        element.setLeftChild(FormulaElement(FormulaElement.ElementType.NUMBER, "-12.5", null))
        val scope = Scope(null, Sprite("Robot"), SequenceAction())
        Mockito.mockStatic(StageActivity::class.java).use { stage ->
            stage.`when`<CameraManager> { StageActivity.getActiveCameraManager() }.thenReturn(camera)
            assertEquals(-1.0, element.interpretRecursive(scope))
            element.setRightChild(FormulaElement(FormulaElement.ElementType.STRING, "invalid", null))
            assertEquals(-1.0, element.interpretRecursive(scope))
            element.setRightChild(FormulaElement(FormulaElement.ElementType.NUMBER, "37", null))
            assertEquals(25.0, element.interpretRecursive(scope))
            element.addAdditionalChild(FormulaElement(FormulaElement.ElementType.NUMBER, "1", null))
            assertEquals(-1.0, element.interpretRecursive(scope))
            Mockito.verify(camera).distanceAt(-12.5, 37.0)
            Mockito.verifyNoMoreInteractions(camera)
        }
    }

    @Test
    fun sensorCanBeInsertedEditedAndReloadedWithoutRequiringAVideoStream() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val manager = KoinJavaComponent.get(ProjectManager::class.java)
        val project = Project(activity, "Distance")
        val sprite = Sprite("Robot")
        project.defaultScene.addSprite(sprite)
        val scope = Scope(project, sprite, SequenceAction())
        try {
            for (instance in listOf(manager, ProjectManager.getInstance())) {
                instance.currentProject = project
                instance.currentSprite = sprite
            }
            val id = R.string.formula_editor_sensor_camera_distance_at_x_y
            assertTrue(activity.resources.getStringArray(R.array.formulas_with_params).contains(activity.getString(id)))
            val entry = CategoryListItems().getSensorItems(activity).single { it.nameResId == id }
            assertEquals("Kameraabstandbeixy(0,0)", entry.text.filterNot { it.isWhitespace() })
            val tokens = InternFormulaKeyboardAdapter().createInternTokenListByResourceId(id, "")
            val formula = Formula(InternFormulaParser(tokens).parseFormula(scope))
            assertEquals("0", formula.root.internTokenList[2].tokenStringValue)
            assertEquals("0", formula.root.internTokenList[4].tokenStringValue)
            formula.root.setLeftChild(FormulaElement(FormulaElement.ElementType.NUMBER, "12", null))
            formula.root.setRightChild(FormulaElement(FormulaElement.ElementType.NUMBER, "34", null))

            val brick = SayBubbleBrick().apply { setFormulaWithBrickField(Brick.BrickField.STRING, formula) }
            val xstream = XstreamSerializer.getInstance().xstream
            val loaded = xstream.fromXML(xstream.toXML(brick)) as SayBubbleBrick
            val result = loaded.getFormulaWithBrickField(Brick.BrickField.STRING)
            assertEquals("CAMERA_DISTANCE_AT_XY", result.root.value)
            assertEquals("12", result.root.internTokenList[2].tokenStringValue)
            assertEquals("34", result.root.internTokenList[4].tokenStringValue)
            assertTrue(result.getTrimmedFormulaString(activity).contains("Kameraabstand bei x y"))
            val computeScope = scope.copy(cameraDistance = { x, y -> x + y })
            assertEquals(46.0, result.root.interpretRecursive(computeScope))
            val resources = Brick.ResourcesSet()
            result.addRequiredResources(resources)
            assertEquals(setOf(Brick.CAMERA_DISTANCE), resources)
            assertTrue(BrickResourcesToRuntimePermissions.translate(resources, Build.VERSION.SDK_INT).isEmpty())
            val permissions = BrickResourcesToRuntimePermissions.forComputeDialog(resources, Build.VERSION.SDK_INT)
            assertEquals(listOf(android.Manifest.permission.CAMERA), permissions)
        } finally {
            manager.resetProjectManager()
            ProjectManager.getInstance().resetProjectManager()
            activity.finish()
        }
    }
}
