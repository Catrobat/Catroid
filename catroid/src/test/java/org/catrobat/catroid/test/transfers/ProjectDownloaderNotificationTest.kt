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

package org.catrobat.catroid.test.transfers

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import okhttp3.OkHttpClient
import org.catrobat.catroid.R
import org.catrobat.catroid.test.utils.Reflection
import org.catrobat.catroid.transfers.project.ProjectDownloadService
import org.catrobat.catroid.web.DownloadClient
import org.catrobat.catroid.web.ProjectDownloader
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class ProjectDownloaderNotificationTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private lateinit var serviceIntent: Intent

    @Before
    fun setUp() {
        ProjectDownloader(mock(ProjectDownloader.ProjectDownloadQueue::class.java), URL, null)
            .startService(PROJECT_NAME, context)
        serviceIntent = shadowOf(context).nextStartedService
    }

    @Test
    fun notificationOfAWaitingDownloadCanBeDismissed() {
        val notification = shadowOf(notificationManager).allNotifications.single()

        assertEquals(0, notification.flags and Notification.FLAG_ONGOING_EVENT)
    }

    @Test
    fun notificationOfAWaitingDownloadShowsTheProject() {
        val notification = shadowOf(notificationManager).allNotifications.single()

        val expectedTitle = context.getString(R.string.notification_download_title_pending) + " " + PROJECT_NAME
        assertEquals(expectedTitle, notification.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun runningDownloadReplacesTheWaitingNotificationWithAnOngoingOne() {
        val notificationsDuringDownload = ArrayList<Notification>()
        val httpClient = OkHttpClient.Builder().addInterceptor {
            notificationsDuringDownload.addAll(shadowOf(notificationManager).allNotifications)
            throw IOException("The test only needs the start of the download")
        }.build()

        runService(DownloadClient(httpClient))

        val notification = notificationsDuringDownload.single()
        assertEquals(Notification.FLAG_ONGOING_EVENT, notification.flags and Notification.FLAG_ONGOING_EVENT)
    }

    private fun runService(downloadClient: DownloadClient) {
        val service = Robolectric.buildService(ProjectDownloadService::class.java).create().get()
        Reflection.setPrivateField(service, "downloadClient\$delegate", lazyOf(downloadClient))
        ProjectDownloadService::class.java.getDeclaredMethod("onHandleIntent", Intent::class.java)
            .apply { isAccessible = true }
            .invoke(service, serviceIntent)
    }

    companion object {
        private const val PROJECT_NAME = "Pet Simulator"
        private const val URL = "https://share.catrobat.org/api/projects/63768cf1-5f07-11ea-a2ae-000c292a0f49/catrobat"
    }
}
