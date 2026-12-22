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

import org.catrobat.catroid.web.WebLoginHandoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebLoginHandoffTest {

    // RFC 7636, appendix B
    private val handoff = WebLoginHandoff("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
    private val challenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"

    @Test
    fun `the challenge is the unpadded base64url SHA-256 of the verifier`() {
        assertEquals(challenge, handoff.codeChallenge)
    }

    @Test
    fun `every handoff has a fresh 43 character verifier`() {
        val first = WebLoginHandoff()
        assertEquals(43, first.codeVerifier.length)
        assertNotEquals(first.codeVerifier, WebLoginHandoff().codeVerifier)
    }

    @Test
    fun `login and registration pages get the challenge`() {
        assertEquals(
            "https://share.catrobat.org/app/login?app_handoff_challenge=$challenge",
            handoff.withChallenge("https://share.catrobat.org/app/login")
        )
        assertEquals(
            "https://share.catrobat.org/pocketcode/register/?a=1&app_handoff_challenge=$challenge#top",
            handoff.withChallenge("https://share.catrobat.org/pocketcode/register/?a=1#top")
        )
    }

    @Test
    fun `other pages and pages that have a challenge stay as they are`() {
        listOf(
            "https://share.catrobat.org/pocketcode/project/1",
            "https://share.catrobat.org/app/login?app_handoff_challenge=other",
            "https://share.catrobat.org/pocketcode/logout"
        ).forEach { assertEquals(it, handoff.withChallenge(it)) }
    }

    @Test
    fun `the code is read from the fragment only`() {
        assertEquals("a b", WebLoginHandoff.codeFrom("https://share.catrobat.org/app/#app_handoff_code=a%20b"))
        assertEquals("c", WebLoginHandoff.codeFrom("https://share.catrobat.org/app/#x=1&app_handoff_code=c"))
        assertNull(WebLoginHandoff.codeFrom("https://share.catrobat.org/app/?app_handoff_code=c"))
        assertNull(WebLoginHandoff.codeFrom("https://share.catrobat.org/app/#app_handoff_code="))
        assertNull(WebLoginHandoff.codeFrom(null))
    }
}
