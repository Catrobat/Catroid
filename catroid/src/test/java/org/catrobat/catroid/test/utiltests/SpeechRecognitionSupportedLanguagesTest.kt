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

package org.catrobat.catroid.test.utiltests

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.utils.MobileServiceAvailability
import org.catrobat.catroid.utils.Utils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class SpeechRecognitionSupportedLanguagesTest {

    private var previousListeningLanguage: String? = null

    @Before
    fun setUp() {
        previousListeningLanguage = SensorHandler.getListeningLanguageSensor()
        Utils.SPEECH_RECOGNITION_SUPPORTED_LANGUAGES.clear()
    }

    @After
    fun tearDown() {
        Utils.SPEECH_RECOGNITION_SUPPORTED_LANGUAGES.clear()
        SensorHandler.setListeningLanguageSensor(previousListeningLanguage)
    }

    @Test
    fun `supported languages are kept as reported without a preferred language`() {
        fetchLanguages(preferredLanguage = null)

        assertEquals(listOf("de-DE", "fr-FR"), Utils.SPEECH_RECOGNITION_SUPPORTED_LANGUAGES)
    }

    @Test
    fun `preferred language comes first in the supported languages`() {
        fetchLanguages(preferredLanguage = "fr-FR")

        assertEquals(listOf("fr-FR", "de-DE"), Utils.SPEECH_RECOGNITION_SUPPORTED_LANGUAGES)
    }

    private fun fetchLanguages(preferredLanguage: String?) {
        val languageDetails = Bundle().apply {
            putString(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, preferredLanguage)
            putStringArrayList(
                RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES, arrayListOf("de-DE", "fr-FR")
            )
        }
        val context = GoogleAppContext(ApplicationProvider.getApplicationContext(), languageDetails)
        val mobileServiceAvailability = mock(MobileServiceAvailability::class.java)
        `when`(mobileServiceAvailability.isGmsAvailable(context)).thenReturn(true)
        loadKoinModules(module(override = true) { factory { mobileServiceAvailability } })

        Utils.fetchSpeechRecognitionSupportedLanguages(context)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Answers the ordered broadcast with [languageDetails], like the Google app does. */
    private class GoogleAppContext(
        base: Context,
        private val languageDetails: Bundle
    ) : ContextWrapper(base) {
        override fun sendOrderedBroadcast(
            intent: Intent,
            receiverPermission: String?,
            resultReceiver: BroadcastReceiver?,
            scheduler: Handler?,
            initialCode: Int,
            initialData: String?,
            initialExtras: Bundle?
        ) = super.sendOrderedBroadcast(
            intent, receiverPermission, resultReceiver, scheduler, initialCode, initialData,
            languageDetails
        )
    }
}
