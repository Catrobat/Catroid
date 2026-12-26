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

package org.catrobat.catroid.utils

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.BroadcastReceiver.PendingResult
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.core.os.bundleOf
import com.huawei.hms.mlsdk.asr.MLAsrConstants
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.utils.Utils.SPEECH_RECOGNITION_SUPPORTED_LANGUAGES
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBroadcastPendingResult
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class SpeechRecognitionLanguagesTest {

    private var previousLanguage: String? = null
    private var previousPreferredLanguage: String? = null
    private lateinit var previousLanguages: List<String>

    @Before
    fun setUp() {
        previousLanguage = SensorHandler.getListeningLanguageSensor()
        previousPreferredLanguage = Utils.getSpeechRecognitionPreferredLanguage()
        previousLanguages = SPEECH_RECOGNITION_SUPPORTED_LANGUAGES.toList()
        setPreferredLanguage(null)
        SPEECH_RECOGNITION_SUPPORTED_LANGUAGES.clear()

        val googleServices = mockk<MobileServiceAvailability> { every { isGmsAvailable(any()) } returns true }
        stopKoin()
        startKoin { modules(module { single { googleServices } }) }
    }

    @After
    fun tearDown() {
        SensorHandler.setListeningLanguageSensor(previousLanguage)
        setPreferredLanguage(previousPreferredLanguage)
        SPEECH_RECOGNITION_SUPPORTED_LANGUAGES.clear()
        SPEECH_RECOGNITION_SUPPORTED_LANGUAGES.addAll(previousLanguages)
        stopKoin()
    }

    @Test
    fun `preferred language comes first`() {
        fetchLanguages(
            bundleOf(
                RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES to arrayListOf(ENGLISH, GERMAN),
                RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE to GERMAN
            )
        )

        assertEquals(listOf(GERMAN, ENGLISH), SPEECH_RECOGNITION_SUPPORTED_LANGUAGES)
        assertEquals(GERMAN, SensorHandler.getListeningLanguageSensor())
    }

    @Test
    fun `languages stay usable without a preferred one`() {
        fetchLanguages(bundleOf(RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES to arrayListOf(ENGLISH, GERMAN)))

        assertEquals(listOf(ENGLISH, GERMAN), SPEECH_RECOGNITION_SUPPORTED_LANGUAGES)
        assertNull(SensorHandler.getListeningLanguageSensor())
    }

    @Test
    fun `blank preferred language counts as none`() {
        fetchLanguages(
            bundleOf(
                RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES to arrayListOf(ENGLISH, GERMAN),
                RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE to ""
            )
        )

        assertEquals(listOf(ENGLISH, GERMAN), SPEECH_RECOGNITION_SUPPORTED_LANGUAGES)
        assertNull(Utils.getSpeechRecognitionPreferredLanguage())
        assertNull(SensorHandler.getListeningLanguageSensor())
    }

    @Test
    fun `uploaded project gets the preferred listening language`() {
        fetchLanguages(
            bundleOf(
                RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES to arrayListOf(ENGLISH, GERMAN),
                RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE to GERMAN
            )
        )
        val project = Project()

        project.setListeningLanguageTag()

        assertEquals(GERMAN, project.xmlHeader.listeningLanguageTag)
    }

    @Test
    fun `uploaded project gets no listening language without a preferred one`() {
        fetchLanguages(bundleOf(RecognizerIntent.EXTRA_SUPPORTED_LANGUAGES to arrayListOf(ENGLISH, GERMAN)))
        val project = Project()

        project.setListeningLanguageTag()

        assertEquals("", project.xmlHeader.listeningLanguageTag)
    }

    @Test
    fun `uploaded project gets the preferred listening language without a list of languages`() {
        fetchLanguages(bundleOf(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE to GERMAN))
        val project = Project()

        project.setListeningLanguageTag()

        assertEquals(GERMAN, project.xmlHeader.listeningLanguageTag)
    }

    @Test
    fun `uploaded project gets English as the listening language with Huawei's services`() {
        val huaweiServices = mockk<MobileServiceAvailability> {
            every { isGmsAvailable(any()) } returns false
            every { isHmsAvailable(any()) } returns true
        }
        stopKoin()
        startKoin { modules(module { single { huaweiServices } }) }
        Utils.fetchSpeechRecognitionSupportedLanguages(mockk(relaxed = true))
        val project = Project()

        project.setListeningLanguageTag()

        assertEquals(MLAsrConstants.LAN_EN_US, project.xmlHeader.listeningLanguageTag)
    }

    private fun setPreferredLanguage(language: String?) =
        ReflectionHelpers.setStaticField(Utils::class.java, "speechRecognitionPreferredLanguage", language)

    /** Asks for the languages and lets the Google app answer with [answer]. */
    private fun fetchLanguages(answer: Bundle) {
        val receiver = slot<BroadcastReceiver>()
        val context = mockk<Context>(relaxed = true)
        every {
            context.sendOrderedBroadcast(any(), isNull(), capture(receiver), isNull(), any(), isNull(), isNull())
        } returns Unit

        Utils.fetchSpeechRecognitionSupportedLanguages(context)

        receiver.captured.setResult(answer)
        receiver.captured.onReceive(context, Intent())
    }

    private fun BroadcastReceiver.setResult(extras: Bundle) {
        val result = ReflectionHelpers.callStaticMethod<PendingResult>(
            ShadowBroadcastPendingResult::class.java,
            "create",
            ClassParameter.from(Int::class.java, Activity.RESULT_OK),
            ClassParameter.from(String::class.java, null),
            ClassParameter.from(Bundle::class.java, extras),
            ClassParameter.from(Boolean::class.java, true)
        )
        ReflectionHelpers.callInstanceMethod<Unit>(
            this,
            "setPendingResult",
            ClassParameter.from(PendingResult::class.java, result)
        )
    }

    private companion object {
        const val ENGLISH = "en-US"
        const val GERMAN = "de-DE"
    }
}
