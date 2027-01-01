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
import android.os.Bundle
import android.os.Looper
import android.widget.ListView
import android.widget.RelativeLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastRemoteDisplayLocalService
import com.google.android.gms.common.api.Status
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.formulaeditor.Sensors
import org.catrobat.catroid.ui.dialogs.SelectCastDialog
import org.catrobat.catroid.utils.ToastUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.MockedStatic
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class CastConnectionTest {
    private lateinit var manager: CastManager
    private val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
    private val activity = controller.get()
    private lateinit var router: MediaRouter
    private lateinit var route: MediaRouter.RouteInfo
    private lateinit var callback: MediaRouter.Callback
    private lateinit var routerMock: MockedStatic<MediaRouter>
    private lateinit var deviceMock: MockedStatic<CastDevice>
    private lateinit var serviceMock: MockedStatic<CastRemoteDisplayLocalService>
    private lateinit var toastMock: MockedStatic<ToastUtil>
    private val sessions = mutableListOf<CastRemoteDisplayLocalService.Callbacks>()

    @Before
    fun setUp() {
        // An independent manager avoids retaining an activity or connection from another test.
        manager = CastManager::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        router = mock(MediaRouter::class.java)
        route = mock(MediaRouter.RouteInfo::class.java)
        `when`(router.selectedRoute).thenReturn(route)
        `when`(route.matchesSelector(any(MediaRouteSelector::class.java))).thenReturn(true)
        val extras = Bundle()
        `when`(route.extras).thenReturn(extras)
        routerMock = mockStatic(MediaRouter::class.java)
        routerMock.`when`<Any> { MediaRouter.getInstance(any(Context::class.java)) }.thenReturn(router)
        deviceMock = mockStatic(CastDevice::class.java)
        deviceMock.`when`<Any> { CastDevice.getFromBundle(extras) }.thenReturn(mock(CastDevice::class.java))
        serviceMock = mockStatic(CastRemoteDisplayLocalService::class.java)
        serviceMock.`when`<Any> {
            CastRemoteDisplayLocalService.startService(
                eq(activity), eq(CastService::class.java), eq(Constants.REMOTE_DISPLAY_APP_ID),
                any(CastDevice::class.java), any(CastRemoteDisplayLocalService.NotificationSettings::class.java),
                any(CastRemoteDisplayLocalService.Callbacks::class.java)
            )
        }.thenAnswer {
            sessions.add(it.getArgument(5))
            null
        }
        toastMock = mockStatic(ToastUtil::class.java)
        manager.initializeCast(activity)
        val captor = ArgumentCaptor.forClass(MediaRouter.Callback::class.java)
        verify(router).addCallback(any(MediaRouteSelector::class.java), captor.capture(), anyInt())
        callback = captor.value
    }

    @After
    fun tearDown() {
        manager.disconnect()
        toastMock.close()
        serviceMock.close()
        deviceMock.close()
        routerMock.close()
    }

    @Test
    fun tappingADiscoveredDeviceStartsOneSessionWithoutAMenuButton() {
        controller.setup()
        mockStatic(CastManager::class.java).use { cast ->
            cast.`when`<Any> { CastManager.getInstance() }.thenReturn(manager)
            `when`(route.name).thenReturn("Test TV")
            doAnswer {
                callback.onRouteSelected(router, route)
                null
            }.`when`(router).selectRoute(route)
            manager.setCastButton(null)
            manager.openDeviceSelectorOrDisconnectDialog(activity)
            val fragments = activity.supportFragmentManager
            fragments.executePendingTransactions()
            val dialog = fragments.findFragmentByTag(SelectCastDialog.TAG) as SelectCastDialog
            callback.onRouteAdded(router, route)
            val picker = dialog.requireDialog()
            val devices = checkNotNull(picker.findViewById<ListView>(R.id.cast_device_list_view))

            devices.performItemClick(devices.adapter.getView(0, null, devices), 0, 0)
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, sessions.size)
            assertTrue(manager.currentlyConnecting())
            assertFalse(picker.isShowing)
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun stalledConnectionTimesOutEvenBeforeTheServiceExists() {
        callback.onRouteSelected(router, route)
        assertTrue(manager.currentlyConnecting())

        advanceTimeout()

        assertFalse(manager.currentlyConnecting())
        assertFalse(manager.isConnected)
        assertNull(manager.selectedDevice)
        verify(router).unselect(MediaRouter.UNSELECT_REASON_STOPPED)
        serviceMock.verify { CastRemoteDisplayLocalService.stopService() }
        toastMock.verify { ToastUtil.showError(activity, R.string.cast_connection_timout_msg) }
        assertFalse(activity.isFinishing)
    }

    @Test
    fun successfulConnectionCancelsTimeoutWithoutRequiringAMenu() {
        callback.onRouteSelected(router, route)
        manager.setRemoteLayout(RelativeLayout(activity))

        advanceTimeout()

        assertTrue(manager.isConnected)
        serviceMock.verify({ CastRemoteDisplayLocalService.stopService() }, never())
        toastMock.verifyNoInteractions()
    }

    @Test
    fun sessionErrorResetsTheRouteAndKeepsTheEditorOpen() {
        callback.onRouteSelected(router, route)

        sessions.single().onRemoteDisplaySessionError(Status.RESULT_INTERNAL_ERROR)

        assertFalse(manager.currentlyConnecting())
        assertNull(manager.selectedDevice)
        assertFalse(activity.isFinishing)
        verify(router).unselect(MediaRouter.UNSELECT_REASON_STOPPED)
        toastMock.verify { ToastUtil.showError(activity, R.string.cast_error_not_connected_msg) }
    }

    @Test
    fun endedSessionClearsTheConnectionAndReleasesGamepadButtons() {
        callback.onRouteSelected(router, route)
        manager.setRemoteLayout(RelativeLayout(activity))
        manager.setButtonPress(Sensors.GAMEPAD_A_PRESSED, true)

        sessions.single().onRemoteDisplaySessionEnded(mock(CastRemoteDisplayLocalService::class.java))

        assertFalse(manager.isConnected)
        assertNull(manager.selectedDevice)
        assertFalse(manager.isButtonPressed(Sensors.GAMEPAD_A_PRESSED))
    }

    @Test
    fun previousSessionCallbacksCannotDisconnectARetry() {
        callback.onRouteSelected(router, route)
        val previousSession = sessions.single()
        manager.disconnect()
        callback.onRouteSelected(router, route)
        manager.setRemoteLayout(RelativeLayout(activity))

        previousSession.onRemoteDisplaySessionError(Status.RESULT_INTERNAL_ERROR)
        previousSession.onRemoteDisplaySessionEnded(mock(CastRemoteDisplayLocalService::class.java))
        advanceTimeout()

        assertTrue(manager.isConnected)
        toastMock.verifyNoInteractions()
    }

    @Test
    fun serviceStartupFailureResetsTheConnectionWithoutClosingTheEditor() {
        serviceMock.`when`<Any> {
            CastRemoteDisplayLocalService.startService(
                eq(activity), eq(CastService::class.java), eq(Constants.REMOTE_DISPLAY_APP_ID),
                any(CastDevice::class.java), any(CastRemoteDisplayLocalService.NotificationSettings::class.java),
                any(CastRemoteDisplayLocalService.Callbacks::class.java)
            )
        }.thenThrow(IllegalStateException("Service unavailable"))

        callback.onRouteSelected(router, route)
        advanceTimeout()

        assertFalse(manager.currentlyConnecting())
        assertNull(manager.selectedDevice)
        assertFalse(activity.isFinishing)
        verify(router).unselect(MediaRouter.UNSELECT_REASON_STOPPED)
        toastMock.verify { ToastUtil.showError(activity, R.string.cast_error_not_connected_msg) }
        toastMock.verify({ ToastUtil.showError(activity, R.string.cast_connection_timout_msg) }, never())
    }

    @Test
    fun defaultRouteDoesNotStartACastSession() {
        callback.onRouteSelected(router, mock(MediaRouter.RouteInfo::class.java))

        assertFalse(manager.currentlyConnecting())
        serviceMock.verifyNoInteractions()
    }

    private fun advanceTimeout() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Constants.CAST_CONNECTION_TIMEOUT.toLong()))
    }
}
