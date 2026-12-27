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
package org.catrobat.catroid.web

import android.util.Log
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.stage.StageActivity
import java.io.IOException
import java.lang.ref.WeakReference

class WebConnection @JvmOverloads constructor(
    private val okHttpClient: OkHttpClient,
    listener: WebRequestListener,
    private val url: String,
    private val headerLines: String = ""
) {
    private var weakListenerReference: WeakReference<WebRequestListener>? = WeakReference(listener)
    private var call: Call? = null

    constructor(listener: WebRequestListener, url: String, headerLines: String = "") :
        this(StageActivity.stageListener.webConnectionHolder.okHttpClient, listener, url, headerLines)

    companion object {
        private const val EXCEPTION_MESSAGE_TIMEOUT = "timeout"
        private const val EXCEPTION_MESSAGE_CANCELED = "Canceled"
        private const val USER_AGENT_HEADER = "User-Agent"

        /**
         * Reads one "Name:Value" header per line. Empty lines are skipped.
         * @throws IllegalArgumentException if a line is not a valid header.
         */
        fun parseHeaderLines(headerLines: String): Headers {
            val builder = Headers.Builder()
            headerLines.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { builder.add(it) }
            return builder.build()
        }
    }

    @Synchronized
    private fun popListener(): WebRequestListener? {
        val listener = weakListenerReference?.get()
        weakListenerReference = null
        return listener
    }

    @Synchronized
    fun sendWebRequest() {
        try {
            val headers = parseHeaderLines(headerLines)
            val requestBuilder = Request.Builder()
                .url(url)
                .header(USER_AGENT_HEADER, Constants.USER_AGENT)
            headers.names().forEach { requestBuilder.removeHeader(it) }
            for (index in 0 until headers.size()) {
                requestBuilder.addHeader(headers.name(index), headers.value(index))
            }
            val request = requestBuilder.build()
            val client = if (headers.size() == 0) {
                okHttpClient
            } else {
                okHttpClient.newBuilder()
                    .addNetworkInterceptor(CrossOriginHeaderFilter(request.url(), headers.names()))
                    .build()
            }
            call = client.newCall(request)
            call?.enqueue(createCallback())
        } catch (exception: IllegalArgumentException) {
            weakListenerReference?.get()?.onRequestError(Constants.ERROR_BAD_REQUEST.toString())
            Log.e(javaClass.simpleName, "Invalid URL or header", exception)
        }
    }

    private fun createCallback(): Callback {
        return object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                popListener()?.apply {
                    when (e.message) {
                        EXCEPTION_MESSAGE_TIMEOUT -> onRequestError(Constants.ERROR_TIMEOUT.toString())
                        EXCEPTION_MESSAGE_CANCELED -> onCancelledCall()
                        else -> onRequestError(Constants.ERROR_SERVER_ERROR.toString())
                    }
                }
            }

            override fun onResponse(call: Call, response: Response) {
                popListener()?.apply {
                    if (response.isSuccessful) {
                        onRequestSuccess(response)
                    } else {
                        onRequestError(response.code().toString())
                    }
                }
            }
        }
    }

    fun cancelCall() {
        okHttpClient.dispatcher()?.executorService()?.execute {
            call?.cancel()
        }
    }

    /**
     * Removes the headers of the user from requests that a redirect sends to another origin,
     * so a key for a trusted server is not passed on to a server the user did not approve.
     */
    private class CrossOriginHeaderFilter(
        private val origin: HttpUrl,
        private val headerNames: Set<String>
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val url = request.url()
            val isSameOrigin = url.scheme() == origin.scheme() && url.host() == origin.host() &&
                url.port() == origin.port()
            if (isSameOrigin) {
                return chain.proceed(request)
            }
            val requestBuilder = request.newBuilder()
            headerNames.forEach { requestBuilder.removeHeader(it) }
            requestBuilder.header(USER_AGENT_HEADER, Constants.USER_AGENT)
            return chain.proceed(requestBuilder.build())
        }
    }

    interface WebRequestListener {
        fun onRequestSuccess(httpResponse: Response)
        fun onRequestError(httpError: String)
        fun onCancelledCall()
    }
}
