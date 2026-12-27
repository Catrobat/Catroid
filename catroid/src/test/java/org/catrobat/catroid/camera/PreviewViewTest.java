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
package org.catrobat.catroid.camera;

import android.os.Build;
import android.util.Size;
import android.view.Surface;
import android.view.SurfaceHolder;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSurfaceView;

import androidx.camera.core.Preview;
import androidx.camera.core.SurfaceRequest;
import androidx.test.core.app.ApplicationProvider;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.P)
public class PreviewViewTest {
	private final SurfaceHolder holder = mock(SurfaceHolder.class);
	private final Surface surface = mock(Surface.class);
	private ShadowSurfaceView.FakeSurfaceHolder callbacks;
	private PreviewView view;
	private Preview.SurfaceProvider provider;

	@Before
	public void setUp() {
		view = new PreviewView(ApplicationProvider.getApplicationContext());
		callbacks = shadowOf(view.getSurfaceView()).getFakeSurfaceHolder();
		provider = view.createSurfaceProvider();
		when(holder.getSurface()).thenReturn(surface);
		when(surface.isValid()).thenReturn(true);
	}

	@Test
	public void waitsForTheRequestedSurfaceSizeAndProvidesItOnlyOnce() {
		SurfaceRequest request = request();
		provider.onSurfaceRequested(request);
		verify(request, never()).provideSurface(any(), any(), any());

		changeSurface(320, 240);
		verify(request, never()).provideSurface(any(), any(), any());

		changeSurface(640, 480);
		changeSurface(640, 480);
		verify(request).provideSurface(same(surface), any(), any());
	}

	@Test
	public void replacingAWaitingRequestOnlySuppliesTheNewCamera() {
		SurfaceRequest old = request();
		SurfaceRequest current = request();
		provider.onSurfaceRequested(old);
		provider.onSurfaceRequested(current);
		changeSurface(640, 480);

		verify(old).willNotProvideSurface();
		verify(old, never()).provideSurface(any(), any(), any());
		verify(current).provideSurface(same(surface), any(), any());
	}

	@Test
	public void acceptsAnAlreadySizedSurfaceAndInvalidatesItWhenDestroyed() {
		changeSurface(640, 480);
		SurfaceRequest request = request();
		provider.onSurfaceRequested(request);
		verify(request).provideSurface(same(surface), any(), any());

		for (SurfaceHolder.Callback callback : callbacks.getCallbacks()) {
			callback.surfaceDestroyed(holder);
		}
		verify(request).invalidate();
	}

	@Test
	public void cancelledRequestCannotReceiveALateSurface() {
		SurfaceRequest request = request();
		provider.onSurfaceRequested(request);
		ArgumentCaptor<Runnable> cancellation = ArgumentCaptor.forClass(Runnable.class);
		verify(request).addRequestCancellationListener(any(), cancellation.capture());

		cancellation.getValue().run();
		changeSurface(640, 480);

		verify(request, never()).provideSurface(any(), any(), any());
	}

	@Test
	public void invalidSurfaceDoesNotCompleteTheRequest() {
		SurfaceRequest request = request();
		provider.onSurfaceRequested(request);
		when(surface.isValid()).thenReturn(false);
		changeSurface(640, 480);
		verify(request, never()).provideSurface(any(), any(), any());

		when(surface.isValid()).thenReturn(true);
		changeSurface(640, 480);
		verify(request).provideSurface(same(surface), any(), any());
	}

	@Test
	public void lateRequestFromPreviousProviderCannotReplaceTheCurrentPreview() {
		Preview.SurfaceProvider previous = provider;
		provider = view.createSurfaceProvider();
		SurfaceRequest current = request();
		SurfaceRequest stale = request();
		provider.onSurfaceRequested(current);
		previous.onSurfaceRequested(stale);
		changeSurface(640, 480);

		verify(stale).willNotProvideSurface();
		verify(current).provideSurface(same(surface), any(), any());
	}

	private SurfaceRequest request() {
		SurfaceRequest request = mock(SurfaceRequest.class);
		when(request.getResolution()).thenReturn(new Size(640, 480));
		return request;
	}

	private void changeSurface(int width, int height) {
		for (SurfaceHolder.Callback callback : callbacks.getCallbacks()) {
			callback.surfaceChanged(holder, 0, width, height);
		}
	}
}
