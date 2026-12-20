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

import android.content.Intent
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeech.OnInitListener
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.ContextThemeWrapper
import androidx.appcompat.app.AlertDialog
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.content.bricks.Brick
import java.io.File
import java.util.HashMap

class TextToSpeechHolder private constructor() {

    private var owner: StageActivity? = null
    private var textToSpeech: TextToSpeech? = null
    private var utteranceProgressListenerContainer: UtteranceProgressListenerContainer? = null

    fun initTextToSpeech(stageActivity: StageActivity, stageResourceHolder: StageResourceHolder) {
        releaseEngine()
        owner = stageActivity
        textToSpeech = TextToSpeech(stageActivity, OnInitListener { status ->
            stageActivity.runOnUiThread {
                // A stage that is finishing does not start any more, and Android may refuse to show its dialog.
                if (owner === stageActivity && !stageActivity.isFinishing) {
                    onInitialized(status, stageActivity, stageResourceHolder)
                }
            }
        })
    }

    private fun onInitialized(status: Int, stageActivity: StageActivity, stageResourceHolder: StageResourceHolder) {
        if (status == TextToSpeech.SUCCESS) {
            utteranceProgressListenerContainer = UtteranceProgressListenerContainer()
            textToSpeech?.setOnUtteranceProgressListener(utteranceProgressListenerContainer)
            stageResourceHolder.resourceInitialized()
        } else {
            AlertDialog.Builder(ContextThemeWrapper(stageActivity, R.style.Theme_AppCompat_Dialog))
                .setMessage(R.string.prestage_text_to_speech_engine_not_installed)
                .setCancelable(false)
                .setPositiveButton(R.string.yes) { _, _ ->
                    stageActivity.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA))
                    stageResourceHolder.resourceFailed(Brick.TEXT_TO_SPEECH)
                }
                .setNegativeButton(R.string.no) { _, _ -> stageResourceHolder.resourceFailed(Brick.TEXT_TO_SPEECH) }
                .show()
        }
    }

    fun shutDownTextToSpeech(stageActivity: StageActivity) {
        if (owner === stageActivity) releaseEngine()
    }

    private fun releaseEngine() {
        owner = null
        utteranceProgressListenerContainer = null
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
    }

    fun textToSpeech(text: String?, speechFile: File, listener: UtteranceProgressListener, speakParameter: HashMap<String, String?>) {
        val utteranceId = speakParameter[TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID]
        if (utteranceProgressListenerContainer?.addUtteranceProgressListener(speechFile, listener, utteranceId) == true) {
            val status = textToSpeech?.synthesizeToFile(text ?: "", speakParameter, speechFile.absolutePath)
            if (status == TextToSpeech.ERROR) {
                Log.e(TAG, "File synthesizing failed")
            }
        }
    }

    fun deleteSpeechFiles() {
        val pathToSpeechFiles = File(Constants.TEXT_TO_SPEECH_TMP_PATH)
        if (pathToSpeechFiles.isDirectory) {
            pathToSpeechFiles.walk().forEach {
                it.delete()
            }
        }
    }

    companion object {
        private val TAG = TextToSpeechHolder::class.java.simpleName
        @JvmStatic
        var instance = TextToSpeechHolder()
    }
}
