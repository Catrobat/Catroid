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

package org.catrobat.catroid.test.web

import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.web.WebConnection
import org.catrobat.catroid.web.WebConnection.WebRequestListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(JUnit4::class)
class WebConnectionHeadersTest {
    private lateinit var server: MockWebServer
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var listener: RecordingListener

    companion object {
        private const val TIMEOUT_SECONDS = 5L
        private const val HTTP_FOUND = 302
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.enqueue(MockResponse().setBody("answer"))
        server.start()
        okHttpClient = OkHttpClient()
        listener = RecordingListener()
    }

    @After
    fun tearDown() {
        server.shutdown()
        okHttpClient.dispatcher().executorService().shutdown()
    }

    @Test
    fun withoutHeadersOnlyTheDefaultUserAgentIsSent() {
        val request = send("")

        assertEquals(Constants.USER_AGENT, request.getHeader("User-Agent"))
        assertNull(request.getHeader("Accept"))
    }

    @Test
    fun everyHeaderLineIsSent() {
        val request = send("Accept:application/json\nX-Catrobat-Test: one two")

        assertEquals("application/json", request.getHeader("Accept"))
        assertEquals("one two", request.getHeader("X-Catrobat-Test"))
        assertEquals(Constants.USER_AGENT, request.getHeader("User-Agent"))
    }

    @Test
    fun aUserAgentLineReplacesTheDefaultUserAgent() {
        val request = send("User-Agent:TestBot/2.0")

        assertEquals(listOf("TestBot/2.0"), request.headers.values("User-Agent"))
    }

    @Test
    fun twoLinesWithTheSameNameAreBothSent() {
        val request = send("Accept:text/plain\nAccept:application/json")

        assertEquals(listOf("text/plain", "application/json"), request.headers.values("Accept"))
    }

    @Test
    fun emptyLinesAndWindowsLineEndingsAreIgnored() {
        val request = send("\r\nAccept:text/plain\r\n\r\n  \n")

        assertEquals(listOf("text/plain"), request.headers.values("Accept"))
    }

    @Test
    fun aLineWithoutColonIsABadRequestAndNothingIsSent() {
        WebConnection(okHttpClient, listener, server.url("/").toString(), "Accept application/json")
            .sendWebRequest()

        assertEquals(Constants.ERROR_BAD_REQUEST.toString(), listener.error)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun aRedirectToAnotherOriginGetsNoneOfTheHeaders() {
        val otherOrigin = MockWebServer()
        otherOrigin.enqueue(MockResponse().setBody("answer"))
        otherOrigin.start()
        val redirectingServer = startServerRedirectingTo(otherOrigin.url("/").toString())

        try {
            sendTo(redirectingServer, "X-Api-Key:secret\nUser-Agent:TestBot/2.0")

            val firstRequest = redirectingServer.takeRequest(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val redirectedRequest = otherOrigin.takeRequest(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            assertEquals("secret", firstRequest.getHeader("X-Api-Key"))
            assertFalse(redirectedRequest.headers.names().contains("X-Api-Key"))
            assertEquals(listOf(Constants.USER_AGENT), redirectedRequest.headers.values("User-Agent"))
        } finally {
            redirectingServer.shutdown()
            otherOrigin.shutdown()
        }
    }

    @Test
    fun aRedirectWithinTheSameOriginKeepsTheHeaders() {
        val redirectingServer = MockWebServer()
        redirectingServer.enqueue(MockResponse().setResponseCode(HTTP_FOUND).setHeader("Location", "/next"))
        redirectingServer.enqueue(MockResponse().setBody("answer"))
        redirectingServer.start()

        try {
            sendTo(redirectingServer, "X-Api-Key:secret")

            redirectingServer.takeRequest(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val redirectedRequest = redirectingServer.takeRequest(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            assertEquals("/next", redirectedRequest.path)
            assertEquals("secret", redirectedRequest.getHeader("X-Api-Key"))
        } finally {
            redirectingServer.shutdown()
        }
    }

    private fun startServerRedirectingTo(location: String): MockWebServer {
        val redirectingServer = MockWebServer()
        redirectingServer.enqueue(MockResponse().setResponseCode(HTTP_FOUND).setHeader("Location", location))
        redirectingServer.start()
        return redirectingServer
    }

    private fun sendTo(target: MockWebServer, headerLines: String) {
        WebConnection(okHttpClient, listener, target.url("/").toString(), headerLines).sendWebRequest()
        assertTrue(listener.finished.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        assertNull(listener.error)
    }

    private fun send(headerLines: String): RecordedRequest {
        WebConnection(okHttpClient, listener, server.url("/").toString(), headerLines).sendWebRequest()
        assertTrue(listener.finished.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        assertNull(listener.error)
        return server.takeRequest(TIMEOUT_SECONDS, TimeUnit.SECONDS)
    }

    private class RecordingListener : WebRequestListener {
        val finished = CountDownLatch(1)
        var error: String? = null

        override fun onRequestSuccess(httpResponse: Response) {
            httpResponse.close()
            finished.countDown()
        }

        override fun onRequestError(httpError: String) {
            error = httpError
            finished.countDown()
        }

        override fun onCancelledCall() {
            finished.countDown()
        }
    }
}
