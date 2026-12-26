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
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import org.catrobat.catroid.content.actions.FilePickerRequest
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageActivity.IntentListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The stage answers a picker on the main thread, while the brick can run again on the stage's
 * thread. An answer that is still being handled when the brick runs again must not end the wait
 * of the restarted brick, which waits for its own picker (CATROID-1703).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class FilePickerRequestTest {

    /** The listeners that the request registered with the stage, which answers them. */
    private val pickerRequests = mutableListOf<IntentListener>()
    private var savedHandler: Handler? = null

    @Before
    fun setUp() {
        savedHandler = StageActivity.messageHandler
        StageActivity.messageHandler = object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(message: Message) {
                if (message.what == StageActivity.REGISTER_INTENT) {
                    (message.obj as List<*>).filterIsInstance<IntentListener>()
                        .forEach { pickerRequests.add(it) }
                }
            }
        }
    }

    @After
    fun tearDown() {
        StageActivity.messageHandler = savedHandler
    }

    @Test
    fun anAnswerHandledWhileTheBrickRunsAgainDoesNotEndTheNewWait() {
        lateinit var filePicker: FilePickerRequest
        val action = object : IntentListener {
            override fun getTargetIntent(): Intent = Intent()

            override fun onIntentResult(resultCode: Int, data: Intent?) {
                filePicker.reset()
                filePicker.isAnswered()
            }
        }
        filePicker = FilePickerRequest(action)
        assertFalse(filePicker.isAnswered())
        shadowOf(Looper.getMainLooper()).idle()

        pickerRequests.single().onIntentResult(Activity.RESULT_OK, Intent())

        assertFalse(filePicker.isAnswered())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, pickerRequests.size)
    }
}
