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

import android.os.Build
import com.badlogic.gdx.scenes.scene2d.Actor
import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.catrobat.catroid.content.ActionFactory
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.actions.RepeatAction
import org.catrobat.catroid.content.actions.ScriptSequenceAction
import org.catrobat.catroid.content.bricks.SetListeningLanguageBrick
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.stage.SpeechRecognitionHolderFactory
import org.catrobat.catroid.stage.SpeechRecognitionHolderInterface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class SetListeningLanguageActionTest {

    private val speechRecognition = mockk<SpeechRecognitionHolderInterface>(relaxed = true)
    private var previousLanguage: String? = null

    @Before
    fun setUp() {
        previousLanguage = SensorHandler.getListeningLanguageSensor()
        val speechRecognitionFactory = mockk<SpeechRecognitionHolderFactory> {
            every { instance } returns speechRecognition
        }
        stopKoin()
        startKoin { modules(module { single { speechRecognitionFactory } }) }
    }

    @After
    fun tearDown() {
        SensorHandler.setListeningLanguageSensor(previousLanguage)
        stopKoin()
    }

    @Test
    fun `changes the language of the sensor and of the speech recognition`() {
        SensorHandler.setListeningLanguageSensor(ENGLISH)

        assertTrue(ActionFactory().createSetListeningLanguageAction(GERMAN).act(DELTA))

        assertEquals(GERMAN, SensorHandler.getListeningLanguageSensor())
        verify(exactly = 1) { speechRecognition.forceSetLanguage() }
    }

    @Test
    fun `brick without a selected language keeps the current language`() {
        SensorHandler.setListeningLanguageSensor(ENGLISH)
        val sequence = ScriptSequenceAction(StartScript())
        SetListeningLanguageBrick().addActionToSequence(Sprite("sprite"), sequence)

        assertTrue(sequence.act(DELTA))

        assertEquals(ENGLISH, SensorHandler.getListeningLanguageSensor())
        verify(exactly = 0) { speechRecognition.forceSetLanguage() }
    }

    @Test
    fun `blank language keeps the current language`() {
        SensorHandler.setListeningLanguageSensor(ENGLISH)

        assertTrue(ActionFactory().createSetListeningLanguageAction(" ").act(DELTA))

        assertEquals(ENGLISH, SensorHandler.getListeningLanguageSensor())
        verify(exactly = 0) { speechRecognition.forceSetLanguage() }
    }

    @Test
    fun `changes the language in every round of a loop`() {
        val languages = mutableListOf<String?>()
        every { speechRecognition.forceSetLanguage() } answers {
            languages.add(SensorHandler.getListeningLanguageSensor())
        }
        val loop = RepeatAction().apply {
            isForeverRepeat = true
            isLoopDelay = false
            action = SequenceAction(
                ActionFactory().createSetListeningLanguageAction(ENGLISH),
                ActionFactory().createSetListeningLanguageAction(GERMAN)
            )
            actor = Actor()
        }

        repeat(4) { loop.act(DELTA) }

        assertEquals(listOf(ENGLISH, GERMAN, ENGLISH, GERMAN), languages)
    }

    private companion object {
        const val DELTA = 1f
        const val ENGLISH = "en-US"
        const val GERMAN = "de-DE"
    }
}
