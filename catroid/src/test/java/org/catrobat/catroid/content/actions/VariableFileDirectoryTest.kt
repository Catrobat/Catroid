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
package org.catrobat.catroid.content.actions

import org.catrobat.catroid.common.Constants
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class VariableFileDirectoryTest {

    private val testFileName = "catroid_1403_test_variable.txt"
    private val downloadFile = File(Constants.DOWNLOAD_DIRECTORY, testFileName)
    private val legacyExportFile = File(Constants.EXTERNAL_STORAGE_ROOT_EXPORT_DIRECTORY, testFileName)

    @After
    fun tearDown() {
        downloadFile.delete()
        legacyExportFile.delete()
    }

    @Test
    fun createFileUsesDownloadDirectory() {
        val action = WriteVariableToFileAction()
        val createdFile = action.createFile(testFileName)

        assertNotNull(createdFile)
        assertEquals(Constants.DOWNLOAD_DIRECTORY, createdFile?.parentFile)
        assertTrue(downloadFile.exists())
    }

    @Test
    fun getFilePrefersDownloadDirectoryAndFallsBackToLegacyDirectory() {
        Constants.EXTERNAL_STORAGE_ROOT_EXPORT_DIRECTORY.mkdirs()
        legacyExportFile.createNewFile()

        val action = ReadVariableFromFileAction()
        val fallbackFile = action.getFile(testFileName)
        assertNotNull(fallbackFile)
        assertEquals(Constants.EXTERNAL_STORAGE_ROOT_EXPORT_DIRECTORY, fallbackFile?.parentFile)

        Constants.DOWNLOAD_DIRECTORY.mkdirs()
        downloadFile.createNewFile()

        val foundFile = action.getFile(testFileName)
        assertNotNull(foundFile)
        assertEquals(Constants.DOWNLOAD_DIRECTORY, foundFile?.parentFile)
    }

    @Test
    fun retireLegacyFileDeletesSupersededExportFile() {
        Constants.EXTERNAL_STORAGE_ROOT_EXPORT_DIRECTORY.mkdirs()
        legacyExportFile.createNewFile()
        assertTrue(legacyExportFile.exists())

        WriteVariableToFileAction().retireLegacyFile(testFileName)

        assertFalse(legacyExportFile.exists())
    }
}
