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

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreateRestoreCredentialRequest
import androidx.credentials.CreateRestoreCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialResponse
import androidx.credentials.RestoreCredential
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.restorecredential.E2eeUnavailableException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.catrobat.catroid.retrofit.AuthService
import org.catrobat.catroid.retrofit.CatroidWebServer
import org.catrobat.catroid.retrofit.TokenRefresher
import org.catrobat.catroid.web.JwtTokenStore
import org.catrobat.catroid.web.LoginRepository
import org.catrobat.catroid.web.RestoreCredentials
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/** The session lifecycle around restore keys: enroll, restore, logout, account switch, failures. */
@RunWith(RobolectricTestRunner::class)
class RestoreCredentialsTest {

    private val server = MockWebServer()
    private val routes = mutableMapOf<String, ArrayDeque<MockResponse>>()
    private val requests = mutableListOf<RecordedRequest>()
    private lateinit var tokenStore: JwtTokenStore
    private lateinit var authService: AuthService
    private lateinit var refresher: TokenRefresher
    private lateinit var credentialManager: CredentialManager
    private lateinit var restoreCredentials: RestoreCredentials

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                onRequest(request)
                return routes[request.path]?.removeFirstOrNull() ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("jwt-restore-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        tokenStore = JwtTokenStore { prefs }
        authService = Retrofit.Builder()
            .baseUrl(server.url("/api/"))
            .addConverterFactory(MoshiConverterFactory.create(CatroidWebServer.moshi))
            .build()
            .create(AuthService::class.java)
        refresher = mockk()
        credentialManager = mockk(relaxed = true)
        context.noBackupFilesDir.deleteRecursively()
        restoreCredentials = RestoreCredentials(context, authService, tokenStore, refresher, credentialManager)
        tokenStore.onCleared = { runBlocking { restoreCredentials.forget().join() } }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private var onRequest: (RecordedRequest) -> Unit = {}

    private fun route(path: String, vararg responses: MockResponse) {
        routes.getOrPut("/api/restore-credentials/$path") { ArrayDeque() }.addAll(responses)
    }

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)

    private fun requestsTo(path: String) = requests.filter { it.path == "/api/restore-credentials/$path" }

    private fun serverAcceptsEnrollment(credentialId: String = "cred-1") {
        route("registration/options", json(CREATION_OPTIONS))
        route("registration/verify", json("""{"credential_id":"$credentialId"}""", 201))
    }

    private fun deviceCreatesKeys() {
        coEvery { credentialManager.createCredential(any(), any<CreateRestoreCredentialRequest>()) } returns
            CreateRestoreCredentialResponse(ATTESTATION)
    }

    private fun deviceHasKey() {
        val credential = mockk<RestoreCredential> { every { authenticationResponseJson } returns ASSERTION }
        coEvery { credentialManager.getCredential(any(), any<androidx.credentials.GetCredentialRequest>()) } returns
            GetCredentialResponse(credential)
    }

    private fun restoreKeyCleared() = coVerify {
        credentialManager.clearCredentialState(
            match { it.requestType == ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL }
        )
    }

    @Test
    fun `a login enrolls a key and records it only after the server stored it`() = runBlocking {
        tokenStore.setTokens("access", "refresh")
        serverAcceptsEnrollment()
        deviceCreatesKeys()

        restoreCredentials.enrollAfterLogin().join()

        assertEquals("cred-1", restoreCredentials.credentialId())
        val verify = requestsTo("registration/verify").single()
        assertEquals("Bearer access", verify.getHeader("Authorization"))
        // Android's JSON goes over as the object itself, not as a JSON string
        assertEquals(ATTESTATION, verify.body.readUtf8())
        assertEquals("application/json; charset=utf-8", verify.getHeader("Content-Type"))
    }

    @Test
    fun `without end-to-end encryption the key is kept for direct transfers`() = runBlocking {
        tokenStore.setTokens("access", "refresh")
        serverAcceptsEnrollment()
        val requestsMade = mutableListOf<CreateRestoreCredentialRequest>()
        val request = slot<CreateRestoreCredentialRequest>()
        coEvery { credentialManager.createCredential(any(), capture(request)) } answers {
            requestsMade += request.captured
            if (request.captured.isCloudBackupEnabled) {
                throw E2eeUnavailableException("no screen lock")
            }
            CreateRestoreCredentialResponse(ATTESTATION)
        }

        restoreCredentials.enrollAfterLogin().join()

        assertEquals(listOf(true, false), requestsMade.map { it.isCloudBackupEnabled })
        assertEquals("cred-1", restoreCredentials.credentialId())
    }

    @Test
    fun `an existing session is enrolled once on app start`() = runBlocking {
        tokenStore.setTokens("access", "refresh")
        serverAcceptsEnrollment()
        deviceCreatesKeys()

        restoreCredentials.onAppStart().join()
        restoreCredentials.onAppStart().join()

        assertEquals(1, requestsTo("registration/options").size)
        assertTrue(requestsTo("sign-in/options").isEmpty())
        assertEquals("cred-1", restoreCredentials.credentialId())
    }

    @Test
    fun `a failed registration is retried on the next start`() = runBlocking {
        tokenStore.setTokens("access", "refresh")
        route("registration/options", json(CREATION_OPTIONS))
        route("registration/verify", json("", 503))
        deviceCreatesKeys()

        restoreCredentials.onAppStart().join()
        assertNull(restoreCredentials.credentialId())

        serverAcceptsEnrollment()
        restoreCredentials.onAppStart().join()
        assertEquals("cred-1", restoreCredentials.credentialId())
    }

    @Test
    fun `an expired access token is refreshed for the enrollment`() = runBlocking {
        tokenStore.setTokens("expired", "refresh")
        route("registration/options", json("", 401))
        serverAcceptsEnrollment()
        deviceCreatesKeys()
        every { refresher.refresh("expired") } answers {
            tokenStore.setTokens("fresh", "fresh-refresh")
            TokenRefresher.Outcome.REFRESHED
        }

        restoreCredentials.enrollAfterLogin().join()

        assertEquals("Bearer fresh", requestsTo("registration/verify").single().getHeader("Authorization"))
        assertEquals("cred-1", restoreCredentials.credentialId())
    }

    @Test
    fun `a device without restore keys is not asked again on every start`() = runBlocking {
        tokenStore.setTokens("access", "refresh")
        route("registration/options", json(CREATION_OPTIONS), json(CREATION_OPTIONS))
        coEvery { credentialManager.createCredential(any(), any()) } throws
            CreateCredentialProviderConfigurationException("no Play services")

        restoreCredentials.onAppStart().join()
        restoreCredentials.onAppStart().join()

        assertEquals(1, requestsTo("registration/options").size)
        assertNull(restoreCredentials.credentialId())
    }

    @Test
    fun `the first start on a new device signs in with the restore key`() = runBlocking {
        route("sign-in/options", json(REQUEST_OPTIONS))
        route("sign-in/verify", json("""{"token":"restored","refresh_token":"restored-refresh"}"""))
        deviceHasKey()

        assertTrue(restoreCredentials.restore(afterDataRestore = false))

        assertEquals("restored", tokenStore.getAccessToken())
        assertEquals("restored-refresh", tokenStore.getRefreshToken())
        assertEquals(ASSERTION, requestsTo("sign-in/verify").single().body.readUtf8())
    }

    @Test
    fun `a restored session enrolls a key of its own`() = runBlocking {
        route("sign-in/options", json(REQUEST_OPTIONS))
        route("sign-in/verify", json("""{"token":"restored","refresh_token":"restored-refresh"}"""))
        serverAcceptsEnrollment("cred-new-device")
        deviceHasKey()
        deviceCreatesKeys()

        restoreCredentials.onAppStart().join()

        assertEquals("Bearer restored", requestsTo("registration/verify").single().getHeader("Authorization"))
        assertEquals("cred-new-device", restoreCredentials.credentialId())
    }

    @Test
    fun `a late restore never replaces a newer login`() = runBlocking {
        route("sign-in/options", json(REQUEST_OPTIONS))
        route("sign-in/verify", json("""{"token":"restored","refresh_token":"restored-refresh"}"""))
        routes["/api/authentication"] = ArrayDeque(listOf(MockResponse().setResponseCode(200)))
        deviceHasKey()
        onRequest = {
            if (it.path == "/api/restore-credentials/sign-in/verify") {
                tokenStore.setTokens("newer", "newer-refresh")
            }
        }

        assertFalse(restoreCredentials.restore(afterDataRestore = true))

        assertEquals("newer", tokenStore.getAccessToken())
        // the restored session is not left behind on the server
        val logout = requests.single { it.method == "DELETE" }
        assertEquals("Bearer restored", logout.getHeader("Authorization"))
        assertEquals("restored-refresh", logout.getHeader("X-Refresh"))
    }

    @Test
    fun `a signed-in device never restores`() = runBlocking {
        tokenStore.setTokens("access", "refresh")

        assertFalse(restoreCredentials.restore(afterDataRestore = true))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `a guest without a key costs one server call, not one per start`() = runBlocking {
        route("sign-in/options", json(REQUEST_OPTIONS), json(REQUEST_OPTIONS))
        coEvery { credentialManager.getCredential(any(), any<androidx.credentials.GetCredentialRequest>()) } throws
            NoCredentialException()

        assertFalse(restoreCredentials.restore(afterDataRestore = false))
        assertFalse(restoreCredentials.restore(afterDataRestore = false))

        assertEquals(1, requestsTo("sign-in/options").size)
        assertNull(tokenStore.getAccessToken())
    }

    @Test
    fun `a data restore tries again even after the first start found nothing`() = runBlocking {
        route("sign-in/options", json(REQUEST_OPTIONS), json(REQUEST_OPTIONS))
        route("sign-in/verify", json("""{"token":"restored","refresh_token":"restored-refresh"}"""))
        coEvery { credentialManager.getCredential(any(), any<androidx.credentials.GetCredentialRequest>()) } throws
            NoCredentialException()
        restoreCredentials.restore(afterDataRestore = false)
        deviceHasKey()

        assertTrue(restoreCredentials.restore(afterDataRestore = true))
    }

    @Test
    fun `offline or a server error during setup leaves the restore for the next start`() = runBlocking {
        route("sign-in/options", json("", 503), json(REQUEST_OPTIONS))
        route("sign-in/verify", json("""{"token":"restored","refresh_token":"restored-refresh"}"""))
        deviceHasKey()

        assertFalse(restoreCredentials.restore(afterDataRestore = true))
        assertNull(tokenStore.getAccessToken())

        assertTrue(restoreCredentials.restore(afterDataRestore = false))
        assertEquals("restored", tokenStore.getAccessToken())
    }

    @Test
    fun `an unreachable server keeps the app usable`() = runBlocking {
        server.shutdown()

        assertFalse(restoreCredentials.restore(afterDataRestore = false))
        assertNull(tokenStore.getAccessToken())
    }

    @Test
    fun `a revoked key is deleted and not tried again`() = runBlocking {
        route("sign-in/options", json(REQUEST_OPTIONS), json(REQUEST_OPTIONS))
        route("sign-in/verify", json("""{"error":{"code":401}}""", 401))
        deviceHasKey()

        assertFalse(restoreCredentials.restore(afterDataRestore = false))
        assertFalse(restoreCredentials.restore(afterDataRestore = false))

        assertNull(tokenStore.getAccessToken())
        restoreKeyCleared()
        assertEquals(1, requestsTo("sign-in/options").size)
    }

    @Test
    fun `logout deletes the key, and a signed-out device stays signed out`() = runBlocking {
        tokenStore.setTokens("access", "refresh")
        serverAcceptsEnrollment()
        deviceCreatesKeys()
        restoreCredentials.enrollAfterLogin().join()

        tokenStore.clearTokens()

        assertNull(restoreCredentials.credentialId())
        restoreKeyCleared()
        deviceHasKey()
        restoreCredentials.onAppStart().join()
        assertNull(tokenStore.getAccessToken())
        assertTrue(requestsTo("sign-in/options").isEmpty())
    }

    @Test
    fun `a session the server refused takes its key along`() = runBlocking {
        tokenStore.setTokens("access", "refresh")

        tokenStore.clearTokensIfCurrent("refresh")

        restoreKeyCleared()
    }

    @Test
    fun `a clear without a session keeps a restore key that was not used yet`() = runBlocking {
        tokenStore.clearTokens()

        coVerify(exactly = 0) { credentialManager.clearCredentialState(any()) }
        route("sign-in/options", json(REQUEST_OPTIONS))
        route("sign-in/verify", json("""{"token":"restored","refresh_token":"restored-refresh"}"""))
        deviceHasKey()
        assertTrue(restoreCredentials.restore(afterDataRestore = false))
    }

    @Test
    fun `an answer that is not JSON does not crash the app start`() = runBlocking {
        val uncaught = mutableListOf<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            // a captive portal answers 200 with its own page
            route("sign-in/options", json("<html>Sign in to the Wi-Fi</html>"), json(REQUEST_OPTIONS))
            route("sign-in/verify", json("""{"token":"restored","refresh_token":"restored-refresh"}"""))
            deviceHasKey()

            restoreCredentials.onAppStart().join()

            assertTrue(uncaught.isEmpty())
            assertNull(tokenStore.getAccessToken())
            // and the next start tries again
            assertTrue(restoreCredentials.restore(afterDataRestore = false))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
    }

    @Test
    fun `an account switch revokes the old key and enrolls the new account`() = runBlocking {
        tokenStore.setTokens("access-a", "refresh-a")
        serverAcceptsEnrollment("cred-a")
        deviceCreatesKeys()
        restoreCredentials.enrollAfterLogin().join()
        val loginRepository = LoginRepository(authService, tokenStore, refresher, restoreCredentials)
        route("revoke", MockResponse().setResponseCode(204))
        routes["/api/authentication"] = ArrayDeque(listOf(MockResponse().setResponseCode(200)))

        val idToRevoke = loginRepository.restoreCredentialId()
        tokenStore.clearTokens()
        loginRepository.revoke("access-a", "refresh-a", idToRevoke)
        tokenStore.setTokens("access-b", "refresh-b")
        serverAcceptsEnrollment("cred-b")
        restoreCredentials.enrollAfterLogin().join()

        val revoke = requestsTo("revoke").single()
        assertEquals("Bearer access-a", revoke.getHeader("Authorization"))
        assertEquals("""{"credential_id":"cred-a"}""", revoke.body.readUtf8())
        assertEquals("Bearer access-b", requestsTo("registration/verify").last().getHeader("Authorization"))
        assertEquals("cred-b", restoreCredentials.credentialId())
    }

    @Test
    fun `a failing credential provider never breaks the logout`() = runBlocking {
        tokenStore.setTokens("access", "refresh")
        coEvery { credentialManager.clearCredentialState(any()) } throws
            androidx.credentials.exceptions.ClearCredentialUnknownException("broken")

        tokenStore.clearTokens()

        assertNull(tokenStore.getAccessToken())
        restoreKeyCleared()
    }

    @Test
    fun `enrolling offline keeps the session`() = runBlocking {
        tokenStore.setTokens("access", "refresh")
        server.shutdown()

        restoreCredentials.enrollAfterLogin().join()

        assertEquals("access", tokenStore.getAccessToken())
        assertNull(restoreCredentials.credentialId())
    }

    private companion object {
        const val CREATION_OPTIONS = """{"challenge":"c2","rp":{"id":"share.catrobat.org","name":"Catrobat"},""" +
            """"user":{"id":"dQ","name":"u","displayName":"u"},"pubKeyCredParams":[{"type":"public-key","alg":-7}]}"""
        const val REQUEST_OPTIONS = """{"challenge":"c1","rpId":"share.catrobat.org","allowCredentials":[]}"""
        const val ATTESTATION = """{"id":"k1","rawId":"k1","type":"public-key","response":{"attestationObject":"o"}}"""
        const val ASSERTION = """{"id":"k1","rawId":"k1","type":"public-key","response":{"signature":"s"}}"""
    }
}
