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

package org.catrobat.catroid.test.formulaeditor

import android.content.Context
import com.badlogic.gdx.scenes.scene2d.actions.SequenceAction
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.SensorHandler
import org.catrobat.catroid.formulaeditor.Sensors
import org.catrobat.catroid.test.MockUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@RunWith(JUnit4::class)
class ListeningLanguageSensorTest {

    private var previousListeningLanguage: String? = null
    private lateinit var scope: Scope

    @Before
    fun setUp() {
        previousListeningLanguage = SensorHandler.getListeningLanguageSensor()

        val context = mock(Context::class.java)
        `when`(context.getSystemService(Context.SENSOR_SERVICE))
            .thenReturn(mock(android.hardware.SensorManager::class.java))
        SensorHandler.getInstance(context)

        val project = Project(MockUtil.mockContextForProject(), "Project")
        val sprite = Sprite("sprite")
        project.defaultScene.addSprite(sprite)
        ProjectManager.getInstance().currentProject = project
        ProjectManager.getInstance().currentlyEditedScene = project.defaultScene
        scope = Scope(project, sprite, SequenceAction())
    }

    @After
    fun tearDown() {
        SensorHandler.setListeningLanguageSensor(previousListeningLanguage)
        SensorHandler.destroy()
    }

    @Test
    fun `sensor is empty before a listening language is known`() {
        SensorHandler.setListeningLanguageSensor(null)

        assertEquals("", SensorHandler.getSensorValue(Sensors.SPEECH_RECOGNITION_LANGUAGE))
    }

    @Test
    fun `formula with the sensor computes before a listening language is known`() {
        SensorHandler.setListeningLanguageSensor(null)

        assertEquals("", listeningLanguageFormula().interpretString(scope))
    }

    @Test
    fun `sensor reports the listening language once it is set`() {
        SensorHandler.setListeningLanguageSensor(GERMAN)

        assertEquals(GERMAN, SensorHandler.getSensorValue(Sensors.SPEECH_RECOGNITION_LANGUAGE))
        assertEquals(GERMAN, listeningLanguageFormula().interpretString(scope))
    }

    private fun listeningLanguageFormula() = Formula(
        FormulaElement(
            FormulaElement.ElementType.SENSOR,
            Sensors.SPEECH_RECOGNITION_LANGUAGE.name,
            null
        )
    )

    private companion object {
        const val GERMAN = "de-DE"
    }
}
