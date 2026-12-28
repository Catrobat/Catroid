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

import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeech.OnInitListener
import androidx.appcompat.app.AlertDialog
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockConstructionWithAnswer
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`

class TextToSpeechHolderTest {

    @Test
    fun aRunningStageShowsThatTheSpeechEngineIsMissing() {
        assertEquals(1, countDialogsOfAMissingEngine(stageActivity(isFinishing = false)))
    }

    @Test
    fun aFinishingStageDoesNotShowThatTheSpeechEngineIsMissing() {
        // Android refuses a dialog of a stage it is about to destroy with a BadTokenException.
        assertEquals(0, countDialogsOfAMissingEngine(stageActivity(isFinishing = true)))
    }

    private fun countDialogsOfAMissingEngine(stageActivity: StageActivity): Int {
        val stageResourceHolder = mock(StageResourceHolder::class.java)
        lateinit var initListener: OnInitListener
        mockConstruction(TextToSpeech::class.java) { _, context ->
            initListener = context.arguments()[1] as OnInitListener
        }.use {
            mockConstructionWithAnswer(AlertDialog.Builder::class.java, RETURNS_SELF).use { dialogs ->
                TextToSpeechHolder.instance.initTextToSpeech(stageActivity, stageResourceHolder)
                try {
                    initListener.onInit(TextToSpeech.ERROR)
                } finally {
                    TextToSpeechHolder.instance.shutDownTextToSpeech(stageActivity)
                }
                verifyNoInteractions(stageResourceHolder)
                return dialogs.constructed().size
            }
        }
    }

    private fun stageActivity(isFinishing: Boolean): StageActivity {
        val stageActivity = mock(StageActivity::class.java)
        `when`(stageActivity.isFinishing).thenReturn(isFinishing)
        doAnswer { (it.arguments[0] as Runnable).run() }.`when`(stageActivity).runOnUiThread(any())
        return stageActivity
    }
}
