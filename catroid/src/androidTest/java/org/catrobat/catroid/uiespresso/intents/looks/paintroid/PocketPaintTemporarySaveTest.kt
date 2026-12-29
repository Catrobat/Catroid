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
package org.catrobat.catroid.uiespresso.intents.looks.paintroid

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.catrobat.catroid.common.Constants
import org.catrobat.paintroid.MainActivity
import org.catrobat.paintroid.common.TEMP_IMAGE_PATH
import org.catrobat.paintroid.common.TEMP_IMAGE_TEMP_PATH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PocketPaintTemporarySaveTest {
    @Test
    fun editingALookDoesNotWriteRecoveryFilesOnFocusLossOrDestruction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val look = File.createTempFile("look", ".png", context.cacheDir)
        val preferences = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
        val firstLaunch = "firstLaunchAfterInstall"
        val previous = preferences.all[firstLaunch] as Boolean?
        val drafts = listOf(TEMP_IMAGE_PATH, TEMP_IMAGE_TEMP_PATH).map { File(context.filesDir, it) }
        fun draftState() = drafts.map { it.lastModified() to it.length() }
        val original = draftState()

        try {
            // The release AAR opens the tutorial on a fresh install.
            preferences.edit().putBoolean(firstLaunch, false).apply()
            val bitmap = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.BLUE)
            look.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            val intent = Intent(Intent.ACTION_MAIN)
                .setClassName(context, Constants.POCKET_PAINT_INTENT_ACTIVITY_NAME)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(Constants.EXTRA_PICTURE_PATH_POCKET_PAINT, look.absolutePath)

            ActivityScenario.launch<MainActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    assertTrue(activity.model.isOpenedFromCatroid)
                    activity.onWindowFocusChanged(false)
                    activity.onWindowFocusChanged(true)
                    activity.onWindowFocusChanged(false)
                }
                assertEquals(original, draftState())
                scenario.recreate()
                scenario.onActivity { assertTrue(it.model.isOpenedFromCatroid) }
            }
            assertEquals(original, draftState())
        } finally {
            look.delete()
            val editor = preferences.edit()
            if (previous == null) editor.remove(firstLaunch) else editor.putBoolean(firstLaunch, previous)
            editor.apply()
        }
    }
}
