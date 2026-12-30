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
import android.os.Bundle
import android.os.ResultReceiver
import androidx.test.core.app.ApplicationProvider
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.test.utils.Reflection
import org.catrobat.catroid.transfers.project.ProjectDownloadService
import org.catrobat.catroid.utils.notifications.StatusBarNotificationManager
import org.catrobat.catroid.web.DownloadClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class ProjectDownloadServiceTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val progressValues = ArrayList<Int>()
    private val notificationsDuringDownload = ArrayList<Notification>()
    private val resultCodes = ArrayList<Int>()
    private val server = MockWebServer()

    private val receiver = object : ResultReceiver(null) {
        override fun onReceiveResult(resultCode: Int, resultData: Bundle) {
            if (resultCode == ProjectDownloadService.UPDATE_PROGRESS_CODE) {
                progressValues.add(resultData.getInt(ProjectDownloadService.UPDATE_PROGRESS_EXTRA))
                notificationsDuringDownload.addAll(shadowOf(notificationManager).allNotifications)
            } else {
                resultCodes.add(resultCode)
            }
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, PROJECT_NAME).deleteRecursively()
    }

    @Test
    fun notificationShowsARunningDownloadUntilTheProjectIsUnpacked() {
        download(projectFile())

        assertEquals(Constants.MAX_PERCENT, progressValues.last())
        notificationsDuringDownload.forEach {
            assertEquals(title(R.string.notification_download_title_pending), it.title())
            assertEquals(context.getString(R.string.notification_download_pending), it.text())
            assertTrue(it.flags and Notification.FLAG_ONGOING_EVENT != 0)
        }
    }

    @Test
    fun notificationOfAnUnpackedProjectOpensIt() {
        download(projectFile())

        assertEquals(listOf(ProjectDownloadService.SUCCESS_CODE), resultCodes)
        val notification = shadowOf(notificationManager).allNotifications.single()
        assertEquals(title(R.string.notification_title_open), notification.title())
        assertEquals(context.getString(R.string.notification_download_finished), notification.text())
        assertNotNull(notification.contentIntent)
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(PROJECT_NAME, intent.getStringExtra(Constants.EXTRA_PROJECT_NAME))
    }

    @Test
    fun brokenProjectIsNeverShownAsSuccessful() {
        download(ByteArray(BROKEN_FILE_SIZE))

        assertEquals(listOf(ProjectDownloadService.ERROR_CODE), resultCodes)
        val successText = context.getString(R.string.notification_download_finished)
        assertFalse(notificationsDuringDownload.any { it.text() == successText })
        val notification = shadowOf(notificationManager).allNotifications.single()
        assertEquals(context.getString(R.string.error_project_download), notification.text())
    }

    private fun title(prefix: Int) = context.getString(prefix) + " " + PROJECT_NAME

    private fun Notification.title() = extras.getString(Notification.EXTRA_TITLE)

    private fun Notification.text() = extras.getString(Notification.EXTRA_TEXT)

    private fun projectFile(): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry(Constants.CODE_XML_FILE_NAME))
            it.write("<program><header><programName>Old</programName></header></program>".toByteArray())
            it.closeEntry()
        }
        return bytes.toByteArray()
    }

    private fun download(content: ByteArray) {
        server.enqueue(MockResponse().setBody(Buffer().write(content)))
        val notificationData = StatusBarNotificationManager(context)
            .createProjectDownloadNotification(context, PROJECT_NAME)
        val intent = Intent(context, ProjectDownloadService::class.java)
            .putExtra(ProjectDownloadService.EXTRA_DOWNLOAD_NAME, PROJECT_NAME)
            .putExtra(ProjectDownloadService.EXTRA_URL, server.url("/project").toString())
            .putExtra(ProjectDownloadService.EXTRA_RESULT_RECEIVER, receiver)
            .putExtra(ProjectDownloadService.EXTRA_NOTIFICATION_DATA, notificationData)
        val service = Robolectric.buildService(ProjectDownloadService::class.java).create().get()
        Reflection.setPrivateField(service, "downloadClient\$delegate", lazyOf(DownloadClient(OkHttpClient())))
        ProjectDownloadService::class.java.getDeclaredMethod("onHandleIntent", Intent::class.java)
            .apply { isAccessible = true }
            .invoke(service, intent)
    }

    companion object {
        private const val PROJECT_NAME = "Pet Simulator"
        private const val BROKEN_FILE_SIZE = 50_000
    }
}
