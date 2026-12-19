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
package org.catrobat.catroid.stage

import android.app.Activity
import android.os.Handler
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.catrobat.catroid.content.actions.AskSpeechAction
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A picker or recognizer that is cancelled answers without data. The stage must still tell the
 * waiting brick about it, or the brick waits forever (CATROID-1703).
 */
@RunWith(RobolectricTestRunner::class)
class StageActivityIntentResultTest {

    private val stage = mockk<StageActivity>(relaxed = true)
    private var savedHandler: Handler? = null

    @Before
    fun setUp() {
        every { stage.onActivityResult(any(), any(), any()) } answers { callOriginal() }
        savedHandler = StageActivity.messageHandler
        StageActivity.messageHandler = null
        StageActivity.intentListeners.clear()
    }

    @After
    fun tearDown() {
        StageActivity.intentListeners.clear()
        StageActivity.messageHandler = savedHandler
    }

    @Test
    fun aCancelledPickerReachesTheWaitingBrick() {
        val listener = mockk<StageActivity.IntentListener>(relaxed = true)
        StageActivity.intentListeners.put(REQUEST_CODE, listener)

        stage.onActivityResult(REQUEST_CODE, Activity.RESULT_CANCELED, null)

        verify(exactly = 1) { listener.onIntentResult(Activity.RESULT_CANCELED, null) }
        assertTrue(StageActivity.intentListeners.indexOfKey(REQUEST_CODE) < 0)
    }

    @Test
    fun aCancelledSpeechRecognitionEndsTheAskBrick() {
        val action = AskSpeechAction()
        assertFalse(action.act(1f))
        StageActivity.intentListeners.put(REQUEST_CODE, action)

        stage.onActivityResult(REQUEST_CODE, Activity.RESULT_CANCELED, null)

        assertTrue(action.act(1f))
    }

    private companion object {
        const val REQUEST_CODE = 4711
    }
}
