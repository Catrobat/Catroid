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
package org.catrobat.catroid.camera

import android.os.Build
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class PreviewViewTest {
    private val holder = mockk<SurfaceHolder>()
    private val surface = mockk<Surface>()
    private lateinit var view: PreviewView
    private lateinit var provider: Preview.SurfaceProvider

    @Before
    fun setUp() {
        view = PreviewView(ApplicationProvider.getApplicationContext())
        provider = view.createSurfaceProvider()
        every { holder.surface } returns surface
        every { surface.isValid } returns true
    }

    @Test
    fun waitsForTheRequestedSurfaceSizeAndProvidesItOnlyOnce() {
        val request = request()
        provider.onSurfaceRequested(request)
        verify(exactly = 0) { request.provideSurface(any(), any(), any()) }

        changeSurface(320, 240)
        verify(exactly = 0) { request.provideSurface(any(), any(), any()) }

        changeSurface(640, 480)
        changeSurface(640, 480)
        verify(exactly = 1) { request.provideSurface(surface, any(), any()) }
    }

    @Test
    fun replacingAWaitingRequestOnlySuppliesTheNewCamera() {
        val old = request()
        val current = request()
        provider.onSurfaceRequested(old)
        provider.onSurfaceRequested(current)
        changeSurface(640, 480)

        verify(exactly = 1) { old.willNotProvideSurface() }
        verify(exactly = 0) { old.provideSurface(any(), any(), any()) }
        verify(exactly = 1) { current.provideSurface(surface, any(), any()) }
    }

    @Test
    fun acceptsAnAlreadySizedSurfaceAndInvalidatesItWhenDestroyed() {
        changeSurface(640, 480)
        val request = request()
        provider.onSurfaceRequested(request)
        verify(exactly = 1) { request.provideSurface(surface, any(), any()) }

        callbacks().forEach { it.surfaceDestroyed(holder) }
        verify(exactly = 1) { request.invalidate() }
    }

    @Test
    fun cancelledRequestCannotReceiveALateSurface() {
        val request = request()
        provider.onSurfaceRequested(request)
        val cancellation = slot<Runnable>()
        verify(exactly = 1) { request.addRequestCancellationListener(any(), capture(cancellation)) }

        cancellation.captured.run()
        changeSurface(640, 480)

        verify(exactly = 0) { request.provideSurface(any(), any(), any()) }
    }

    @Test
    fun invalidSurfaceDoesNotCompleteTheRequest() {
        val request = request()
        provider.onSurfaceRequested(request)
        every { surface.isValid } returns false
        changeSurface(640, 480)
        verify(exactly = 0) { request.provideSurface(any(), any(), any()) }

        every { surface.isValid } returns true
        changeSurface(640, 480)
        verify(exactly = 1) { request.provideSurface(surface, any(), any()) }
    }

    @Test
    fun lateRequestFromPreviousProviderCannotReplaceTheCurrentPreview() {
        val previous = provider
        provider = view.createSurfaceProvider()
        val current = request()
        val stale = request()
        provider.onSurfaceRequested(current)
        previous.onSurfaceRequested(stale)
        changeSurface(640, 480)

        verify(exactly = 1) { stale.willNotProvideSurface() }
        verify(exactly = 1) { current.provideSurface(surface, any(), any()) }
    }

    private fun request() = mockk<SurfaceRequest>(relaxed = true) {
        every { resolution } returns Size(640, 480)
    }

    private fun callbacks() = shadowOf(view.surfaceView).fakeSurfaceHolder.callbacks

    private fun changeSurface(width: Int, height: Int) {
        callbacks().forEach { it.surfaceChanged(holder, 0, width, height) }
    }
}
