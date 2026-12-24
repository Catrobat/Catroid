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
package org.catrobat.catroid.test.web;

import android.webkit.WebResourceResponse;

import org.catrobat.catroid.web.WebViewProjectDownload;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class WebViewProjectDownloadTest {

	private static final String FILENAME = "attachment; filename=\"Game.catrobat\"";

	@Rule
	public final MockWebServer server = new MockWebServer();

	private final OkHttpClient client = new OkHttpClient();
	private final List<String> downloads = new ArrayList<>();
	private final List<Exception> errors = new ArrayList<>();

	@Test
	public void testOnlyTheNativeDownloadFetchesTheArchive() throws Exception {
		server.enqueue(new MockResponse().setHeader("Content-Disposition", FILENAME));
		server.enqueue(new MockResponse().setBody("archive"));
		String url = server.url("/api/projects/123/catrobat").toString();

		WebResourceResponse response = WebViewProjectDownload.intercept(client, url, downloads::add, errors::add);

		assertNotNull("A null response would let the WebView fetch the archive too", response);
		assertEquals(204, response.getStatusCode());
		assertEquals(-1, response.getData().read());
		assertEquals(List.of(FILENAME), downloads);
		assertTrue(errors.isEmpty());
		// Simulate the native service accepting the single handoff.
		try (Response archive = client.newCall(new Request.Builder().url(url).build()).execute()) {
			assertNotNull(archive.body());
			assertEquals("archive", archive.body().string());
		}
		assertEquals(2, server.getRequestCount());
		assertEquals("HEAD", server.takeRequest().getMethod());
		assertEquals("GET", server.takeRequest().getMethod());
	}

	@Test
	public void testCancellingReplacementDoesNotFetchTheArchive() throws Exception {
		server.enqueue(new MockResponse().setHeader("Content-Disposition", FILENAME));
		String url = server.url("/api/projects/123/catrobat").toString();

		WebResourceResponse response = WebViewProjectDownload.intercept(client, url, downloads::add, errors::add);

		assertNotNull(response);
		assertEquals(List.of(FILENAME), downloads);
		assertEquals(1, server.getRequestCount());
		assertEquals("HEAD", server.takeRequest().getMethod());
	}

	@Test
	public void testFailedMetadataRequestDoesNotFallThroughToWebView() throws IOException {
		server.enqueue(new MockResponse().setResponseCode(404));
		String url = server.url("/api/projects/123/catrobat").toString();

		WebResourceResponse response = WebViewProjectDownload.intercept(client, url, downloads::add, errors::add);

		assertNotNull(response);
		assertEquals(502, response.getStatusCode());
		assertTrue(downloads.isEmpty());
		assertEquals(1, errors.size());
		assertEquals(1, server.getRequestCount());
	}
}
