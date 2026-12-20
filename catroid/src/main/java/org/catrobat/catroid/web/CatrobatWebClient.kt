/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2025  The Catrobat Team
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

package org.catrobat.catroid.web

import okhttp3.ConnectionSpec
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import org.catrobat.catroid.BuildConfig
import org.catrobat.catroid.common.Constants
import java.io.IOException

object CatrobatWebClient {
    /**
     * The app's identity on the share server, the same for the WebView and every HTTP call.
     * Catroweb hides projects uploaded from a debug build unless the request says
     * "BuildType/debug", so without it a debug build cannot download its own uploads.
     */
    @JvmField
    val USER_AGENT = "Catrobat/${Constants.CURRENT_CATROBAT_LANGUAGE_VERSION} " +
        "${Constants.FLAVOR_DEFAULT}/${BuildConfig.VERSION_NAME} " +
        "Platform/${Constants.PLATFORM_DEFAULT} " +
        "BuildType/${if (BuildConfig.FLAVOR == "pocketCodeBeta") "debug" else BuildConfig.BUILD_TYPE}"

    @JvmField
    val userAgentInterceptor = Interceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
    }

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
        .addInterceptor(userAgentInterceptor)
        .build()
}

@Throws(WebConnectionException::class)
fun OkHttpClient.performCallWith(request: Request): String {
    var message = "Bad Connection"
    var statusCode = WebConnectionException.ERROR_NETWORK
    try {
        val response = this.newCall(request).execute()
        response.body()?.let {
            return it.string()
        }
        statusCode = response.code()
        message = response.message()
    } catch (e: IOException) {
        e.message?.let {
            message = it
        }
    }

    throw WebConnectionException(statusCode, message)
}

fun Map<String, String>.createFormEncodedRequest(url: String): Request {
    val formEncodingBuilder = FormBody.Builder()
    for ((key, value) in this) {
        formEncodingBuilder.add(key, value)
    }
    return Request.Builder()
        .url(url)
        .post(formEncodingBuilder.build())
        .build()
}
