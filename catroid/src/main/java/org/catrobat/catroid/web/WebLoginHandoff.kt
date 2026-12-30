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

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Hands a login on the share site in the WebView over to the app (PKCE, like OAuth's S256).
 *
 * The login and registration pages read [CHALLENGE_PARAMETER] from their URL and, once signed in,
 * navigate on with the code in the fragment ([codeFrom]). Only the app knows [codeVerifier], so
 * a code that leaks is worthless, and the fragment never reaches the server.
 */
class WebLoginHandoff(val codeVerifier: String = newVerifier()) {

    val codeChallenge: String = base64Url(
        MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray(StandardCharsets.US_ASCII))
    )

    /** [url] with the challenge, if it is a login or registration page that doesn't have one yet. */
    fun withChallenge(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val path = uri.path.orEmpty().trimEnd('/')
        if (!(path.endsWith("/login") || path.endsWith("/register")) ||
            uri.rawQuery.orEmpty().contains("$CHALLENGE_PARAMETER=")
        ) {
            return url
        }
        val base = url.substringBefore('#')
        val fragment = url.substring(base.length)
        val separator = if (uri.rawQuery.isNullOrEmpty()) "?" else "&"
        return base.trimEnd('?') + separator + CHALLENGE_PARAMETER + "=" + codeChallenge + fragment
    }

    companion object {
        const val CHALLENGE_PARAMETER = "app_handoff_challenge"
        private const val CODE_PARAMETER = "app_handoff_code"
        private const val VERIFIER_BYTES = 32

        /** The handoff code in [url]'s fragment, or null. */
        @JvmStatic
        fun codeFrom(url: String?): String? {
            val fragment = url?.substringAfter('#', "") ?: return null
            return fragment.split('&')
                .firstOrNull { it.startsWith("$CODE_PARAMETER=") }
                ?.substringAfter('=')
                ?.let { URLDecoder.decode(it, StandardCharsets.UTF_8.name()) }
                ?.ifEmpty { null }
        }

        private fun newVerifier(): String =
            base64Url(ByteArray(VERIFIER_BYTES).also { SecureRandom().nextBytes(it) })

        private fun base64Url(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
