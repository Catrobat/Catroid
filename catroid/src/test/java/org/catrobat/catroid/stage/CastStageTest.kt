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

import android.os.Build
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.cast.CastManager
import org.catrobat.catroid.common.ScreenValues
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.XmlHeader
import org.catrobat.catroid.utils.Resolution
import org.catrobat.catroid.utils.ScreenValueHandler
import org.catrobat.catroid.utils.ToastUtil
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doCallRealMethod
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class CastStageTest {
    @Test
    fun castViewportUsesTheRenderingBufferSizeInsteadOfThePhoneSize() {
        val project = mock(Project::class.java)
        val header = XmlHeader()
        header.virtualScreenWidth = 1280
        header.virtualScreenHeight = 720
        `when`(project.xmlHeader).thenReturn(header)
        `when`(project.isCastProject).thenReturn(true)
        val manager = mock(ProjectManager::class.java)
        `when`(manager.currentProject).thenReturn(project)
        val activity = mock(StageActivity::class.java)
        doCallRealMethod().`when`(activity).calculateScreenSizes()
        val previousResolution = ScreenValues.currentScreenResolution
        val previousListener = StageActivity.stageListener
        try {
            ScreenValues.currentScreenResolution = Resolution(2400, 1080)
            StageActivity.stageListener = mock(StageListener::class.java)
            mockStatic(ProjectManager::class.java).use { projects ->
                projects.`when`<Any> { ProjectManager.getInstance() }.thenReturn(manager)
                mockStatic(ScreenValueHandler::class.java).use {
                    activity.calculateScreenSizes()
                }
            }

            assertEquals(1280, ScreenValues.currentScreenResolution.width)
            assertEquals(720, ScreenValues.currentScreenResolution.height)
            verify(StageActivity.stageListener).setMaxViewPort(ScreenValues.currentScreenResolution)
        } finally {
            ScreenValues.currentScreenResolution = previousResolution
            StageActivity.stageListener = previousListener
        }
    }

    @Test
    fun castProjectCannotStartAfterTheReceiverDisconnects() {
        val project = mock(Project::class.java)
        `when`(project.isCastProject).thenReturn(true)
        val manager = mock(ProjectManager::class.java)
        `when`(manager.currentProject).thenReturn(project)
        val activity = mock(StageActivity::class.java)
        mockStatic(ProjectManager::class.java).use { projects ->
            projects.`when`<Any> { ProjectManager.getInstance() }.thenReturn(manager)
            mockStatic(CastManager::class.java).use { cast ->
                cast.`when`<Any> { CastManager.getInstance() }.thenReturn(mock(CastManager::class.java))
                mockStatic(ToastUtil::class.java).use { toast ->
                    StageLifeCycleController.stageCreate(activity)

                    verify(activity).finish()
                    toast.verify { ToastUtil.showError(activity, R.string.cast_error_not_connected_msg) }
                }
            }
        }
    }
}
