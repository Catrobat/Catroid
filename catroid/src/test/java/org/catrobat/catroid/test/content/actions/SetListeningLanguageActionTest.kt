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

import org.catrobat.catroid.content.ActionFactory
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.stage.SpeechRecognitionHolderFactory
import org.catrobat.catroid.stage.SpeechRecognitionHolderInterface
import org.catrobat.catroid.utils.MobileServiceAvailability
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Mockito.mock

@RunWith(JUnit4::class)
class SetListeningLanguageActionTest {

    private var previousListeningLanguage: String? = null

    @Before
    fun setUp() {
        previousListeningLanguage = SensorHandler.getListeningLanguageSensor()
        SensorHandler.setListeningLanguageSensor(GERMAN)

        val speechRecognitionHolderFactory = SpeechRecognitionHolderFactory(
            mock(SpeechRecognitionHolderInterface::class.java),
            mock(SpeechRecognitionHolderInterface::class.java),
            mock(MobileServiceAvailability::class.java)
        )
        startKoin { modules(module { single { speechRecognitionHolderFactory } }) }
    }

    @After
    fun tearDown() {
        stopKoin()
        SensorHandler.setListeningLanguageSensor(previousListeningLanguage)
    }

    @Test
    fun `action without a language finishes and keeps the listening language`() {
        val action = ActionFactory().createSetListeningLanguageAction(null)

        assertTrue(action.act(1f))
        assertEquals(GERMAN, SensorHandler.getListeningLanguageSensor())
    }

    @Test
    fun `action with a language changes the listening language`() {
        val action = ActionFactory().createSetListeningLanguageAction(FRENCH)

        assertTrue(action.act(1f))
        assertEquals(FRENCH, SensorHandler.getListeningLanguageSensor())
    }

    private companion object {
        const val GERMAN = "de-DE"
        const val FRENCH = "fr-FR"
    }
}
