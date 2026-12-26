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

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CreateRestoreCredentialRequest
import androidx.credentials.CreateRestoreCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetRestoreCredentialOption
import androidx.credentials.RestoreCredential
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException
import androidx.credentials.exceptions.CreateCredentialUnsupportedException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import androidx.credentials.exceptions.restorecredential.E2eeUnavailableException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType
import okhttp3.RequestBody
import org.catrobat.catroid.retrofit.AuthService
import org.catrobat.catroid.retrofit.TokenRefresher
import retrofit2.HttpException
import java.io.File
import java.io.IOException

/**
 * Signs the user back in after Pocket Code moved to a new device (Android's Restore Credentials).
 *
 * Each signed-in installation keeps a restore key in Google Play services, registered with the
 * share server. The key travels with a device transfer or an encrypted cloud backup; on the new
 * device it signs a server challenge and gets a session of its own. Tokens never travel.
 *
 * The state lives in `noBackupFilesDir`, so it never moves to another device: `enrolled` holds
 * the server's credential id (empty: this device can't hold a restore key), and `restore_checked`
 * says this installation had its one restore attempt, or a session that ended.
 */
class RestoreCredentials(
    private val context: Context,
    private val authService: AuthService,
    private val tokenStore: JwtTokenStore,
    private val refresher: TokenRefresher,
    private val credentialManager: CredentialManager = CredentialManager.create(context)
) {
    private val stateDir = File(context.noBackupFilesDir, STATE_DIR)
    // Anything unexpected (a captive portal's HTML as options, a body Moshi can't read) only costs
    // this attempt: an uncaught exception here would crash the app on every start.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            Log.w(TAG, "Restore credentials step failed: ${e.javaClass.simpleName}")
        }
    )
    // Serializes enrollment, restore and cleanup: a logout waits for an enrollment on the way.
    private val mutex = Mutex()
    private val enrolledFile get() = File(stateDir, "enrolled")
    private val restoreCheckedFile get() = File(stateDir, "restore_checked")

    /** On every app start: restore on a new device, or enroll a session that has no key yet. */
    fun onAppStart(): Job = scope.launch {
        restore(afterDataRestore = false)
        // A restored session gets a key of its own, so the next move works from this device.
        enroll(replace = false)
    }

    /** After a login: a new key for the new session, replacing one a previous account may have left. */
    fun enrollAfterLogin(): Job = scope.launch { enroll(replace = true) }

    /** The id the server knows this installation's key by, to revoke it on logout. */
    fun credentialId(): String? = enrolledFile.takeIf { it.exists() }?.readText()?.ifEmpty { null }

    /**
     * The session ended on this device: drop the restore key so it can't sign the user back in.
     * The server side is revoked by the logout ([LoginRepository.revoke]) while a session exists.
     */
    fun forget(): Job = scope.launch {
        mutex.withLock {
            enrolledFile.delete()
            markRestoreChecked()
            clearRestoreKey()
        }
    }

    /**
     * Signs in with the restore key, if this device has one. On first launch only, unless Android
     * just restored the app's data ([afterDataRestore]): a guest must not cost a server call on
     * every start. Never replaces a session, not even one that appears while this runs.
     */
    suspend fun restore(afterDataRestore: Boolean): Boolean = mutex.withLock {
        if (tokenStore.isLoggedIn() || (!afterDataRestore && restoreCheckedFile.exists())) {
            return false
        }
        try {
            val options = authService.restoreSignInOptions().string()
            val request = GetCredentialRequest(listOf(GetRestoreCredentialOption(options)))
            val credential = credentialManager.getCredential(context, request).credential as? RestoreCredential
            if (credential == null) {
                markRestoreChecked()
                return false
            }
            val session = authService.restoreSignInVerify(json(credential.authenticationResponseJson))
            markRestoreChecked()
            if (!tokenStore.setTokensIfLoggedOut(session.token, session.refreshToken)) {
                // Someone signed in meanwhile: theirs wins, the restored session is dropped.
                runCatching { authService.logout(bearer(session.token), session.refreshToken) }
                return false
            }
            Log.i(TAG, "Signed in with the restore key")
            true
        } catch (_: NoCredentialException) {
            markRestoreChecked()
            false
        } catch (e: GetCredentialProviderConfigurationException) {
            restoreUnsupported(e)
        } catch (e: GetCredentialUnsupportedException) {
            restoreUnsupported(e)
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Restore key unavailable: ${e.type}")
            false
        } catch (e: HttpException) {
            // 401: the key is unknown, revoked, or its account is gone. Anything else (429, 5xx)
            // may pass on the next start.
            Log.w(TAG, "Restore sign-in refused with ${e.code()}")
            if (e.code() == HTTP_UNAUTHORIZED) {
                markRestoreChecked()
                clearRestoreKey()
            }
            false
        } catch (e: IOException) {
            Log.w(TAG, "Restore sign-in failed: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun restoreUnsupported(e: GetCredentialException): Boolean {
        Log.i(TAG, "No restore keys on this device: ${e.type}")
        markRestoreChecked()
        return false
    }

    private suspend fun enroll(replace: Boolean) = mutex.withLock {
        if (!tokenStore.isLoggedIn() || (!replace && enrolledFile.exists())) {
            return@withLock
        }
        enrolledFile.delete()
        try {
            val options = authorized { authService.restoreRegistrationOptions(it).string() }
            val response = createRestoreKey(options)
            val credentialId = authorized {
                authService.restoreRegistrationVerify(it, json(response.responseJson))
            }.credentialId
            // Recorded only once the server stored the key; until then every start tries again.
            writeState(enrolledFile, credentialId)
        } catch (e: CreateCredentialProviderConfigurationException) {
            enrollUnsupported(e)
        } catch (e: CreateCredentialUnsupportedException) {
            enrollUnsupported(e)
        } catch (e: CreateCredentialException) {
            Log.w(TAG, "Restore key not created: ${e.type}")
        } catch (e: HttpException) {
            Log.w(TAG, "Restore key registration refused with ${e.code()}")
        } catch (e: IOException) {
            Log.w(TAG, "Restore key registration failed: ${e.javaClass.simpleName}")
        }
    }

    // No Play services, or one too old for restore keys: don't ask the server again on every start.
    private fun enrollUnsupported(e: CreateCredentialException) {
        Log.i(TAG, "No restore keys on this device: ${e.type}")
        writeState(enrolledFile, "")
    }

    private suspend fun createRestoreKey(options: String): CreateRestoreCredentialResponse =
        try {
            create(CreateRestoreCredentialRequest(options))
        } catch (_: E2eeUnavailableException) {
            // No screen lock or no cloud backup: the key can still move with a direct transfer.
            create(CreateRestoreCredentialRequest(options, isCloudBackupEnabled = false))
        }

    private suspend fun create(request: CreateRestoreCredentialRequest) =
        credentialManager.createCredential(context, request) as CreateRestoreCredentialResponse

    /** Calls with the access token; an expired one is refreshed once, like [AuthInterceptor] does. */
    private suspend fun <T> authorized(call: suspend (String) -> T): T {
        val token = tokenStore.getAccessToken() ?: throw IOException("Signed out meanwhile")
        return try {
            call(bearer(token))
        } catch (e: HttpException) {
            val renewed = e.code() == HTTP_UNAUTHORIZED &&
                refresher.refresh(token) == TokenRefresher.Outcome.REFRESHED
            call(bearer(tokenStore.getAccessToken()?.takeIf { renewed } ?: throw e))
        }
    }

    // The plain request clears provider sign-in state, the typed one the restore key: one never covers the other.
    private suspend fun clearRestoreKey() {
        listOf(
            ClearCredentialStateRequest(),
            ClearCredentialStateRequest(ClearCredentialStateRequest.TYPE_CLEAR_RESTORE_CREDENTIAL)
        ).forEach { request ->
            try {
                credentialManager.clearCredentialState(request)
            } catch (e: ClearCredentialException) {
                Log.w(TAG, "Credential state not cleared: ${e.type}")
            }
        }
    }

    private fun markRestoreChecked() = writeState(restoreCheckedFile, "")

    private fun writeState(file: File, content: String) {
        stateDir.mkdirs()
        file.writeText(content)
    }

    private fun json(body: String): RequestBody = RequestBody.create(JSON, body)

    private fun bearer(token: String) = "Bearer $token"

    companion object {
        private const val TAG = "RestoreCredentials"
        private const val STATE_DIR = "restore_credentials"
        private const val HTTP_UNAUTHORIZED = 401
        private val JSON = MediaType.parse("application/json")
    }
}
