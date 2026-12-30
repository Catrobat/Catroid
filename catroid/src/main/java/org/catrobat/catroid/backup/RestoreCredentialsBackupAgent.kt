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

package org.catrobat.catroid.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.catrobat.catroid.common.Constants.API_BASE_URL
import org.catrobat.catroid.retrofit.CatroidWebServer
import org.catrobat.catroid.retrofit.TokenRefresher
import org.catrobat.catroid.web.JwtTokenStore
import org.catrobat.catroid.web.RestoreCredentials

/**
 * Signs the user in right after Android restored the app's data on a new device, before the app
 * is first opened. If this can't finish, the first start tries again ([RestoreCredentials.onAppStart]).
 *
 * Android may run this without the app's [android.app.Application] set up (restricted backup
 * mode), so it builds what it needs itself instead of asking Koin. With android:fullBackupOnly
 * the files are still copied by Auto Backup; onBackup and onRestore are never called.
 */
class RestoreCredentialsBackupAgent : BackupAgent() {

    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) =
        Unit

    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit

    @Suppress("TooGenericExceptionCaught") // a failure here must never break the data restore
    override fun onRestoreFinished() {
        super.onRestoreFinished()
        try {
            val tokenStore = JwtTokenStore(this)
            val restoreCredentials = RestoreCredentials(
                this,
                CatroidWebServer.getAuthService(API_BASE_URL),
                tokenStore,
                TokenRefresher(tokenStore, API_BASE_URL)
            )
            // Android allows 30 seconds for this callback, the HTTP timeouts are 15 seconds each.
            val restored = runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(TIMEOUT_MS) { restoreCredentials.restore(afterDataRestore = true) }
            }
            Log.i(TAG, "Sign-in restored after the data restore: $restored")
        } catch (e: Exception) {
            Log.w(TAG, "Sign-in not restored after the data restore: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "RestoreCredentialsAgent"
        const val TIMEOUT_MS = 20_000L
    }
}
