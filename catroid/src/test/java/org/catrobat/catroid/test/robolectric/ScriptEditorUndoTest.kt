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

package org.catrobat.catroid.test.robolectric

import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.SetXBrick
import org.catrobat.catroid.content.bricks.UserDefinedBrick
import org.catrobat.catroid.content.bricks.UserDefinedReceiverBrick
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.ui.dragndrop.BrickListView
import org.catrobat.catroid.ui.recyclerview.fragment.ProjectUndoManager
import org.catrobat.catroid.ui.recyclerview.fragment.ScriptFragment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class ScriptEditorUndoTest {

    private lateinit var controller: ActivityController<SpriteActivity>
    private lateinit var initialXml: String

    private val sprite: Sprite get() = ProjectManager.getInstance().currentSprite
    private val fragment: ScriptFragment get() = controller.get().currentFragment as ScriptFragment
    private val listView: BrickListView get() = fragment.requireView().findViewById(android.R.id.list)
    private val undoManager: ProjectUndoManager get() = controller.get().undoManager!!

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(SpriteActivity::class.java)
        createProject(controller.get())
        controller.create().start().resume().visible()
        idleMainLooper()
        initialXml = projectXml()
    }

    @After
    fun tearDown() {
        waitForRestore()
        projectManagers().forEach { projectManager ->
            projectManager.resetProjectManager()
            projectManager.currentProject = null
        }
    }

    @Test
    fun cancelledTouchKeepsScriptAndRedo() {
        makeRedoAvailable()
        fragment.onBrickLongClick(sprite.scriptList[0].brickList[0], 1)
        assertTrue(fragment.isCurrentlyMoving)

        touch(MotionEvent.ACTION_DOWN, 0f)
        touch(MotionEvent.ACTION_MOVE, listView.height.toFloat())
        touch(MotionEvent.ACTION_CANCEL, 0f)

        assertFalse(fragment.isCurrentlyMoving)
        assertEquals(initialXml, projectXml())
        assertTrue(undoManager.canRedo())
        assertFalse(undoManager.canUndo())
    }

    @Test
    fun undoRemovesNewCustomBrickCompletely() {
        fragment.addBrick(UserDefinedReceiverBrick(newCustomBrick()))
        listView.stopMoving()
        assertEquals(1, sprite.userDefinedBrickList.size)
        assertEquals(2, sprite.scriptList.size)

        fragment.loadProjectAfterUndoOption()
        waitForRestore()

        assertEquals(0, sprite.userDefinedBrickList.size)
        assertEquals(1, sprite.scriptList.size)

        fragment.loadProjectAfterRedoOption()
        waitForRestore()

        assertEquals(1, sprite.userDefinedBrickList.size)
        assertEquals(2, sprite.scriptList.size)
    }

    @Test
    fun cancelledCustomBrickLeavesNoDefinition() {
        fragment.addBrick(UserDefinedReceiverBrick(newCustomBrick()))
        fragment.cancelMove()

        assertEquals(initialXml, projectXml())
        assertFalse(undoManager.canUndo())
    }

    @Test
    fun undoAfterUnpackingKeepsEarlierEdit() {
        fragment.copyProjectForUndoOption()
        sprite.scriptList[0].addBrick(SetXBrick())
        val editedXml = projectXml()

        ScriptFragment.runAsUndoStep { sprite.addScript(StartScript()) }
        fragment.loadProjectAfterUndoOption()
        waitForRestore()

        assertEquals(editedXml, projectXml())
        assertTrue(undoManager.canUndo())
        assertTrue(undoManager.canRedo())
    }

    @Test
    fun unpackingNothingKeepsRedo() {
        makeRedoAvailable()

        ScriptFragment.runAsUndoStep { }

        assertTrue(undoManager.canRedo())
        assertFalse(undoManager.canUndo())
    }

    @Test
    fun editorStaysOpenWhileRestoring() {
        makeUndoAvailable()
        fragment.loadProjectAfterUndoOption()
        assertTrue(ScriptFragment.isRestoreLoading())

        controller.get().onBackPressed()
        assertFalse(controller.get().isFinishing)

        waitForRestore()
        controller.get().onBackPressed()
        assertTrue(controller.get().isFinishing)
    }

    @Test
    fun editorRecreatedWhileRestoringShowsTheResult() {
        makeUndoAvailable()
        val replacedProject = ProjectManager.getInstance().currentProject
        fragment.loadProjectAfterUndoOption()
        assertTrue(ScriptFragment.isRestoreLoading())

        // The loader clears the current sprite before its result arrives on the main thread.
        waitUntil { ProjectManager.getInstance().currentSprite == null }
        controller.recreate()
        assertFalse(controller.get().isFinishing)
        waitForRestore()

        assertNotSame(replacedProject, ProjectManager.getInstance().currentProject)
        assertEquals(initialXml, projectXml())
        assertSame(sprite.scriptList[0].scriptBrick, listView.adapter.getItem(0))
        assertTrue(undoManager.canRedo())
    }

    private fun makeUndoAvailable() {
        fragment.copyProjectForUndoOption()
        sprite.scriptList[0].addBrick(SetXBrick())
        assertTrue(undoManager.canUndo())
    }

    private fun makeRedoAvailable() {
        makeUndoAvailable()
        fragment.loadProjectAfterUndoOption()
        waitForRestore()
        assertTrue(undoManager.canRedo())
    }

    private fun newCustomBrick() = UserDefinedBrick().apply { addLabel("label") }

    private fun touch(action: Int, y: Float) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, 0f, y, 0)
        listView.onTouchEvent(event)
        event.recycle()
    }

    private fun waitForRestore() {
        waitUntil {
            idleMainLooper()
            !ScriptFragment.isRestoreLoading()
        }
        idleMainLooper()
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + RESTORE_TIMEOUT_NANOS
        while (!condition()) {
            assertTrue("Timed out", System.nanoTime() < deadline)
            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()

    private fun projectXml(): String =
        XstreamSerializer.getInstance().getXmlAsStringFromProject(ProjectManager.getInstance().currentProject)

    private fun createProject(activity: SpriteActivity) {
        val project = Project(activity, javaClass.simpleName)
        val newSprite = Sprite("testSprite")
        val script = StartScript()
        script.addBrick(SetXBrick())
        script.addBrick(SetXBrick())
        newSprite.addScript(script)
        project.defaultScene.addSprite(newSprite)
        projectManagers().forEach { projectManager ->
            projectManager.currentProject = project
            projectManager.currentSprite = newSprite
            projectManager.currentlyEditedScene = project.defaultScene
        }
        XstreamSerializer.getInstance().saveProject(project)
    }

    private fun projectManagers(): List<ProjectManager> = listOfNotNull(
        ProjectManager.getInstance(),
        KoinJavaComponent.get(ProjectManager::class.java)
    ).distinct()

    companion object {
        private const val RESTORE_TIMEOUT_NANOS = 20_000_000_000L
        private const val POLL_MILLIS = 10L
    }
}
