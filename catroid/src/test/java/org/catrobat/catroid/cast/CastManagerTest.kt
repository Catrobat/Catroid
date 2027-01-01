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
package org.catrobat.catroid.cast

import android.content.Context
import android.os.Build
import android.view.SurfaceHolder
import android.view.View
import android.widget.RelativeLayout
import androidx.test.core.app.ApplicationProvider
import com.badlogic.gdx.backends.android.surfaceview.FillResolutionStrategy
import com.badlogic.gdx.backends.android.surfaceview.GLSurfaceView20
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.XmlHeader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class CastManagerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val castManager = CastManager.getInstance()
    private lateinit var remoteLayout: RelativeLayout
    private lateinit var projectManagerMock: MockedStatic<ProjectManager>

    @Before
    fun setUp() {
        val project = mock(Project::class.java)
        `when`(project.xmlHeader).thenReturn(XmlHeader().apply {
            virtualScreenWidth = 1280
            virtualScreenHeight = 720
        })
        val projectManager = mock(ProjectManager::class.java)
        `when`(projectManager.currentProject).thenReturn(project)
        projectManagerMock = mockStatic(ProjectManager::class.java)
        projectManagerMock.`when`<Any> { ProjectManager.getInstance() }.thenReturn(projectManager)

        remoteLayout = RelativeLayout(context)
        castManager.setRemoteLayout(remoteLayout)
    }

    @After
    fun tearDown() {
        castManager.onStageDestroyed()
        castManager.setRemoteLayout(null)
        projectManagerMock.close()
    }

    @Test
    fun testStageUsesARealFixedSizeSurfaceAndFillsTheReceiver() {
        val surfaceHolder = mock(SurfaceHolder::class.java)
        val stageView = StageView(context, surfaceHolder)

        castManager.addStageViewToLayout(stageView)

        verify(surfaceHolder).setFixedSize(1280, 720)
        assertEquals(RelativeLayout.LayoutParams.MATCH_PARENT, stageView.layoutParams.width)
        assertEquals(RelativeLayout.LayoutParams.MATCH_PARENT, stageView.layoutParams.height)
        assertFalse("Android must deliver surfaceChanged after creating the surface", stageView.surfaceChangedCalled)
    }

    @Test
    fun testANewerStageShowsItsOwnPauseScreen() {
        // The older stage is left. Android may destroy it only after the newer stage has started.
        castManager.setRemoteLayoutToPauseScreen()
        // The newer stage replaces all views of the Cast display, the pause screen too.
        val newerStageView = StageView(context)
        castManager.addStageViewToLayout(newerStageView)
        castManager.resumeRemoteLayoutFromPauseScreen()

        castManager.setRemoteLayoutToPauseScreen()

        assertEquals(2, remoteLayout.childCount)
        assertSame(newerStageView, remoteLayout.getChildAt(0))
        assertEquals(View.VISIBLE, remoteLayout.getChildAt(1).visibility)
    }

    /** No GL renderer is needed to verify how the view is attached to the receiver. */
    private class StageView(context: Context, private val testHolder: SurfaceHolder? = null) :
        GLSurfaceView20(context, FillResolutionStrategy()) {
        var surfaceChangedCalled = false

        override fun getHolder(): SurfaceHolder = testHolder ?: super.getHolder()

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            surfaceChangedCalled = true
        }
    }
}
