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
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.badlogic.gdx.backends.android.surfaceview.FillResolutionStrategy
import com.badlogic.gdx.backends.android.surfaceview.GLSurfaceView20
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.XmlHeader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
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
    private lateinit var contextCompatMock: MockedStatic<ContextCompat>

    @Before
    fun setUp() {
        val project = mock(Project::class.java)
        `when`(project.xmlHeader).thenReturn(mock(XmlHeader::class.java))
        val projectManager = mock(ProjectManager::class.java)
        `when`(projectManager.currentProject).thenReturn(project)
        projectManagerMock = mockStatic(ProjectManager::class.java)
        projectManagerMock.`when`<Any> { ProjectManager.getInstance() }.thenReturn(projectManager)
        // The stage view takes a color of the activity that started casting, which does not exist here.
        contextCompatMock = mockStatic(ContextCompat::class.java)

        remoteLayout = RelativeLayout(context)
        castManager.setRemoteLayout(remoteLayout)
    }

    @After
    fun tearDown() {
        castManager.onStageDestroyed()
        castManager.setRemoteLayout(null)
        contextCompatMock.close()
        projectManagerMock.close()
    }

    @Test
    fun testANewerStageShowsItsOwnPauseScreen() {
        // The older stage is left. Android may destroy it only after the newer stage has started.
        castManager.setRemoteLayoutToPauseScreen(context)
        // The newer stage replaces all views of the Cast display, the pause screen too.
        val newerStageView = StageView(context)
        castManager.addStageViewToLayout(newerStageView)
        castManager.resumeRemoteLayoutFromPauseScreen()

        castManager.setRemoteLayoutToPauseScreen(context)

        assertEquals(2, remoteLayout.childCount)
        assertSame(newerStageView, remoteLayout.getChildAt(0))
        assertEquals(View.VISIBLE, remoteLayout.getChildAt(1).visibility)
    }

    /** A stage view without a renderer, so it ignores the size that the Cast display sets. */
    private class StageView(context: Context) : GLSurfaceView20(context, FillResolutionStrategy()) {
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
    }
}
