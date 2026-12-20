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

import okhttp3.ConnectionSpec
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.catrobat.catroid.web.CatrobatWebClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatrobatUserAgentTest {
    private val server = MockWebServer()

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `every call of the shared client tells the server which build it comes from`() {
        server.enqueue(MockResponse())
        // The same client, with its interceptors, only allowed to talk to the plain-HTTP test server.
        val client = CatrobatWebClient.client.newBuilder()
            .connectionSpecs(listOf(ConnectionSpec.CLEARTEXT))
            .build()

        client.newCall(Request.Builder().url(server.url("/api/projects/x/catrobat")).head().build())
            .execute().close()

        val userAgent = server.takeRequest().getHeader("User-Agent")
        assertEquals(CatrobatWebClient.USER_AGENT, userAgent)
        // Unit tests run the debug build: Catroweb shows its debug uploads only to this marker.
        assertTrue(userAgent, userAgent.contains(" BuildType/debug"))
    }
}
