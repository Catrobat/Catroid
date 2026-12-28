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

package org.catrobat.catroid.test.content.actions

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationBase
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import com.badlogic.gdx.backends.android.AndroidGraphics
import com.badlogic.gdx.backends.android.AndroidInput
import com.badlogic.gdx.backends.android.keyboardheight.KeyboardHeightProvider
import com.badlogic.gdx.backends.android.surfaceview.GLSurfaceView20
import com.badlogic.gdx.backends.android.surfaceview.ResolutionStrategy
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.ActionFactory
import org.catrobat.catroid.content.EventWrapper
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.WhenStageExitedScript
import org.catrobat.catroid.content.actions.ScriptSequenceAction
import org.catrobat.catroid.content.actions.ShowToastAction
import org.catrobat.catroid.content.bricks.ShowToastBrick
import org.catrobat.catroid.content.bricks.WaitBrick
import org.catrobat.catroid.content.eventids.EventId
import org.catrobat.catroid.content.eventids.StageExitedEventId
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.FormulaElement.ElementType
import org.catrobat.catroid.formulaeditor.Functions
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageLifeCycleController
import org.catrobat.catroid.stage.gamepad.AndroidGamepadInputAdapter
import org.catrobat.catroid.test.utils.Reflection
import org.catrobat.catroid.ui.runtimepermissions.RequiresPermissionTask
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import java.lang.ref.WeakReference

@RunWith(RobolectricTestRunner::class)
class ShowToastActionTest {

    private lateinit var sprite: Sprite

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val project = Project(context, "ShowToastActionTest")
        sprite = Sprite("sprite")
        project.defaultScene.addSprite(sprite)
        ProjectManager.getInstance().currentProject = project
        ProjectManager.getInstance().currentSprite = sprite
    }

    @After
    fun tearDown() {
        ShowToastAction.cancelToasts()
        StageActivity.activeStageActivity = null
        ProjectManager.getInstance().resetProjectManager()
    }

    @Test
    fun `act shows the message and finishes at once`() {
        val finished = actionFor(Formula("Hello")).act(0f)
        idleMainLooper()

        assertTrue("The brick does not wait for the toast", finished)
        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals("Hello", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `the message formula is interpreted as text`() {
        val join = FormulaElement(
            ElementType.FUNCTION, Functions.JOIN.name, null,
            FormulaElement(ElementType.STRING, "Score: ", null),
            FormulaElement(ElementType.NUMBER, "3", null)
        )

        actionFor(Formula(join)).act(0f)
        idleMainLooper()

        assertEquals("Score: 3", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a formula that cannot be interpreted shows an empty message`() {
        val squareRootOfMinusOne = FormulaElement(
            ElementType.FUNCTION, Functions.SQRT.name, null,
            FormulaElement(ElementType.NUMBER, "-1", null), null
        )

        val finished = actionFor(Formula(squareRootOfMinusOne)).act(0f)
        idleMainLooper()

        assertTrue(finished)
        assertEquals("", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a new message replaces the toast that is still shown`() {
        actionFor(Formula("first")).act(0f)
        idleMainLooper()
        val firstToast = ShadowToast.getLatestToast()

        actionFor(Formula("second")).act(0f)
        idleMainLooper()

        assertTrue("No backlog of toasts builds up", shadowOf(firstToast).isCancelled)
        assertEquals("second", ShadowToast.getTextOfLatestToast())
        assertFalse(shadowOf(ShadowToast.getLatestToast()).isCancelled)
    }

    @Test
    fun `only the newest message of a burst gets a toast`() {
        repeat(MESSAGES_IN_A_BURST) { number -> actionFor(Formula("message $number")).act(0f) }
        idleMainLooper()

        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals("message ${MESSAGES_IN_A_BURST - 1}", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `an exit script that a scene change stopped shows its own message when it runs again`() {
        val exitScript = addExitScript(sprite, "first scene")
        runExitScript(sprite)
        sprite.look.removeThreadsWithScript(exitScript)

        addExitScript(Sprite("sprite of the next scene"), "next scene")
        runExitScript(sprite)

        assertEquals(2, ShadowToast.shownToastCount())
        assertEquals("first scene", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `pausing the stage cancels the toast that is still shown`() {
        actionFor(Formula("Hello")).act(0f)
        idleMainLooper()
        val toast = ShadowToast.getLatestToast()

        pauseStage()

        assertTrue(shadowOf(toast).isCancelled)
    }

    @Test
    fun `a message that waits to be shown is dropped when the stage pauses`() {
        actionFor(Formula("Hello")).act(0f)

        pauseStage()
        idleMainLooper()

        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test
    fun `a message of the last frame before the pause is dropped`() {
        pauseStage(lastFrame = { actionFor(Formula("Hello")).act(0f) })
        idleMainLooper()

        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test
    fun `a message after a pause is shown`() {
        actionFor(Formula("before")).act(0f)
        pauseStage()

        actionFor(Formula("after")).act(0f)
        idleMainLooper()

        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals("after", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `destroying a replaced stage keeps the message of the newer stage`() {
        val newerStage = mock(StageActivity::class.java)
        StageActivity.activeStageActivity = WeakReference(newerStage)
        actionFor(Formula("newer stage")).act(0f)
        idleMainLooper()

        destroyStage()

        assertFalse(shadowOf(ShadowToast.getLatestToast()).isCancelled)
    }

    /** Pauses a stage as Android does. The render thread may still run its [lastFrame] meanwhile. */
    private fun pauseStage(lastFrame: () -> Unit = {}) {
        val stage = Robolectric.buildActivity(StageActivity::class.java).get()
        setGameEngineField(stage, "graphics", GraphicsWithoutView(stage, lastFrame))
        setGameEngineField(stage, "input", mock(AndroidInput::class.java))
        setGameEngineField(stage, "keyboardHeightProvider", mock(KeyboardHeightProvider::class.java))
        Reflection.setPrivateField(stage, "gamepadInputAdapter", mock(AndroidGamepadInputAdapter::class.java))

        withoutDevices { stage.onPause() }
    }

    private fun setGameEngineField(stage: StageActivity, name: String, value: Any) =
        Reflection.setPrivateField(AndroidApplication::class.java, stage, name, value)

    /** Destroys a stage that the user left. */
    private fun destroyStage() {
        val stage = mock(StageActivity::class.java)
        `when`(stage.isFinishing).thenReturn(true)
        withoutDevices { StageLifeCycleController.stageDestroy(stage) }
    }

    /** Without runtime permissions, the stage leaves its devices and sensors alone. */
    private fun withoutDevices(block: () -> Unit) =
        mockStatic(RequiresPermissionTask::class.java).use { permissions ->
            permissions.`when`<Any> { RequiresPermissionTask.checkPermission(any(), any()) }.thenReturn(false)
            block()
        }

    private fun actionFor(message: Formula): ShowToastAction {
        val sequence = ActionFactory.createScriptSequenceAction(StartScript()) as ScriptSequenceAction
        return sprite.actionFactory.createShowToastAction(sprite, sequence, message) as ShowToastAction
    }

    /** Adds a "When stage is exited" script that is still running after its message. */
    private fun addExitScript(sprite: Sprite, message: String): WhenStageExitedScript =
        WhenStageExitedScript().also { script ->
            script.addBrick(ShowToastBrick(Formula(message)))
            script.addBrick(WaitBrick(LONG_WAIT_MILLIS))
            sprite.addScript(script)
            sprite.initializeEventThreads(EventId.START)
        }

    private fun runExitScript(sprite: Sprite) {
        sprite.look.fire(EventWrapper(StageExitedEventId, true))
        sprite.look.act(FRAME_SECONDS)
        idleMainLooper()
    }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()

    /** The graphics of libGDX without OpenGL. libGDX pauses them before its onPause() returns. */
    private class GraphicsWithoutView(
        stage: StageActivity,
        private val lastFrame: () -> Unit
    ) : AndroidGraphics(stage, AndroidApplicationConfiguration(), null, false) {

        override fun createGLSurfaceView(
            application: AndroidApplicationBase?,
            resolutionStrategy: ResolutionStrategy?
        ): GLSurfaceView20? = null

        override fun preserveEGLContextOnPause() = Unit

        override fun onPauseGLSurfaceView() = lastFrame()
    }

    private companion object {
        const val MESSAGES_IN_A_BURST = 100
        const val LONG_WAIT_MILLIS = 1_000_000
        const val FRAME_SECONDS = 0.1f
    }
}
