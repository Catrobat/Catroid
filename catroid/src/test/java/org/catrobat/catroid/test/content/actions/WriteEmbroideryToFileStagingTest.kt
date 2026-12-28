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
package org.catrobat.catroid.test.content.actions

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import io.mockk.every
import io.mockk.mockk
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.content.actions.WriteEmbroideryToFileAction
import org.catrobat.catroid.embroidery.DSTHeader
import org.catrobat.catroid.embroidery.DSTStream
import org.catrobat.catroid.embroidery.EmbroideryPatternManager
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageListener
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * On Android 10 and later, Write embroidery to file writes the pattern to a file of its own and
 * copies it to the document picked in the file picker. The document provider names that
 * document, so the name must not decide where the app writes its own file (CATROID-1703).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class WriteEmbroideryToFileStagingTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var savedHandler: Handler? = null
    private var savedStageListener: StageListener? = null
    private val escapedFile = File(Constants.CACHE_DIRECTORY, "../escaped.dst").canonicalFile

    @Before
    fun setUp() {
        savedHandler = StageActivity.messageHandler
        savedStageListener = StageActivity.stageListener
        StageActivity.messageHandler = Handler(Looper.getMainLooper())
        val patternManager = mockk<EmbroideryPatternManager> {
            every { validPatternExists() } returns true
            every { embroideryStream } returns DSTStream(DSTHeader())
        }
        StageActivity.stageListener = mockk<StageListener>(relaxed = true).also {
            it.embroideryPatternManager = patternManager
        }
        Constants.CACHE_DIRECTORY.mkdirs()
        PickedDocumentProvider.document = folder.newFile("picked.dst")
        PickedDocumentProvider.displayName = "../escaped.dst"
        Robolectric.setupContentProvider(PickedDocumentProvider::class.java, AUTHORITY)
    }

    @After
    fun tearDown() {
        StageActivity.messageHandler = savedHandler
        StageActivity.stageListener = savedStageListener
        escapedFile.delete()
    }

    @Test
    fun theProvidersNameForTheDocumentDoesNotLeadOutOfTheCacheDirectory() {
        val action = WriteEmbroideryToFileAction().apply { formula = Formula("pattern") }

        action.onIntentResult(Activity.RESULT_OK, Intent().setData(DOCUMENT))

        assertTrue(PickedDocumentProvider.document.length() > 0)
        assertFalse(escapedFile.exists())
    }

    /** The document provider of the file picker, which names the picked document. */
    class PickedDocumentProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor = MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply {
            addRow(arrayOf(displayName))
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(
                document,
                ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE
            )

        override fun getType(uri: Uri): String? = null

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?
        ) = 0

        companion object {
            lateinit var document: File
            var displayName = ""
        }
    }

    private companion object {
        const val AUTHORITY = "org.catrobat.catroid.test.pickeddocuments"
        val DOCUMENT: Uri = Uri.parse("content://$AUTHORITY/document")
    }
}
