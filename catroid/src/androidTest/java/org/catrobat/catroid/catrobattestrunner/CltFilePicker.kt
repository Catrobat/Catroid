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
package org.catrobat.catroid.catrobattestrunner

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

/**
 * Plays the user in the system file picker that the file bricks open on Android 10 and later,
 * so that CLTs with these bricks run without anyone at the device. The bricks name their file
 * in [Intent.EXTRA_TITLE]; the picker answers with that file in a folder of the app's cache
 * directory, which the runner empties before and deletes after every CLT:
 * - "Write variable to file" and "Write embroidery to file" create the file and get it,
 * - "Read variable from file" gets the file if the CLT has written it, or a cancel if not.
 */
class CltFilePicker(private val context: Context) : Instrumentation.ActivityMonitor() {

    private val directory: File
        get() = File(context.cacheDir, DIRECTORY_NAME)

    /** Forgets the files of earlier CLTs, also of one whose clean-up failed. */
    fun clear() {
        if (directory.exists() && !directory.deleteRecursively()) {
            Log.e(TAG, "Could not delete the files of earlier CLTs in $directory")
        }
    }

    override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
        val picker = filePickerIn(intent) ?: return null
        val fileName = picker.getStringExtra(Intent.EXTRA_TITLE)?.let { File(it).name }
        if (fileName.isNullOrEmpty()) {
            Log.i(TAG, "The file picker names no file, so it is cancelled")
            return cancelled()
        }
        val file = File(directory, fileName)
        return if (picker.action == Intent.ACTION_CREATE_DOCUMENT) {
            created(file)
        } else {
            opened(file)
        }
    }

    private fun filePickerIn(intent: Intent): Intent? {
        if (intent.action != Intent.ACTION_CHOOSER) {
            return null
        }
        val target: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        return target?.takeIf {
            it.action == Intent.ACTION_CREATE_DOCUMENT || it.action == Intent.ACTION_OPEN_DOCUMENT
        }
    }

    private fun created(file: File): Instrumentation.ActivityResult {
        return try {
            file.parentFile?.mkdirs()
            file.createNewFile()
            Log.i(TAG, "The file picker creates ${file.name}")
            picked(file)
        } catch (exception: IOException) {
            Log.e(TAG, "The file picker could not create ${file.name}", exception)
            cancelled()
        }
    }

    private fun opened(file: File): Instrumentation.ActivityResult {
        if (!file.exists()) {
            Log.i(TAG, "The file picker has no ${file.name}, so it is cancelled")
            return cancelled()
        }
        Log.i(TAG, "The file picker opens ${file.name}")
        return picked(file)
    }

    private fun picked(file: File): Instrumentation.ActivityResult {
        val uri = FileProvider.getUriForFile(context, context.packageName + FILE_PROVIDER, file)
        val data = Intent()
            .setData(uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        return Instrumentation.ActivityResult(Activity.RESULT_OK, data)
    }

    private fun cancelled() = Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)

    private companion object {
        const val TAG = "CltFilePicker"
        const val DIRECTORY_NAME = "cltFilePicker"
        const val FILE_PROVIDER = ".fileProvider"
    }
}
