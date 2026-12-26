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
package org.catrobat.catroid.web;

import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.function.Consumer;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;

public final class WebViewProjectDownload {

	private WebViewProjectDownload() {
	}

	/** Hand the archive to the native downloader and finish the WebView request without a second GET. */
	public static WebResourceResponse intercept(Call.Factory client, String url, Consumer<String> startDownload,
			Consumer<Exception> onError) {
		Request request = new Request.Builder().url(url).head().build();
		try (Response response = client.newCall(request).execute()) {
			if (!response.isSuccessful()) {
				throw new IOException("Project download check returned HTTP " + response.code());
			}
			startDownload.accept(response.header("Content-Disposition"));
			return emptyResponse(204, "No Content");
		} catch (Exception exception) {
			onError.accept(exception);
			return emptyResponse(502, "Bad Gateway");
		}
	}

	private static WebResourceResponse emptyResponse(int status, String reason) {
		return new WebResourceResponse("application/octet-stream", null, status, reason,
				Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
	}
}
