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

import android.content.Intent
import android.os.SystemClock
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.catrobat.catroid.R
import org.catrobat.catroid.ui.WebViewActivity
import org.catrobat.catroid.web.JwtTokenStore
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject

/**
 * Logs out on the real share site, the way its logout button does: a script navigation to
 * /app/logout, which the server answers with a redirect. Needs network.
 */
@RunWith(AndroidJUnit4::class)
class WebViewLogoutTest {
    private val tokenStore: JwtTokenStore by inject(JwtTokenStore::class.java)

    @After
    fun tearDown() = tokenStore.clearTokens()

    @Test
    fun loggingOutOnTheShareSiteLogsTheAppOut() {
        tokenStore.clearTokens()
        val intent = Intent(ApplicationProvider.getApplicationContext(), WebViewActivity::class.java)
            .putExtra(WebViewActivity.INTENT_PARAMETER_URL, "https://share.catrobat.org/app/")

        ActivityScenario.launch<WebViewActivity>(intent).use { scenario ->
            assertTrue("share page did not load", waitFor { pageLoaded(scenario) })
            // Signed in from here on. Set after the page load, so the session check before it
            // cannot touch these (made-up) tokens.
            tokenStore.setTokens("access-token", "refresh-token")

            scenario.onActivity {
                it.findViewById<WebView>(R.id.webView)
                    .evaluateJavascript("window.location.href = '/app/logout'", null)
            }

            waitFor { tokenStore.getAccessToken() == null }
            assertNull("the app is still logged in", tokenStore.getAccessToken())
        }
    }

    private fun pageLoaded(scenario: ActivityScenario<WebViewActivity>): Boolean {
        var loaded = false
        scenario.onActivity {
            val webView = it.findViewById<WebView>(R.id.webView)
            loaded = webView.progress == 100 && webView.url?.startsWith("https://share.catrobat.org/app") == true
        }
        return loaded
    }

    private fun waitFor(condition: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < end) {
            if (condition()) return true
            SystemClock.sleep(200)
        }
        return false
    }
}
