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
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import androidx.test.core.app.ApplicationProvider
import com.badlogic.gdx.scenes.scene2d.Action
import io.mockk.every
import io.mockk.mockk
import org.catrobat.catroid.content.actions.ReadVariableFromFileAction
import org.catrobat.catroid.content.actions.WriteEmbroideryToFileAction
import org.catrobat.catroid.content.actions.WriteVariableToFileAction
import org.catrobat.catroid.embroidery.EmbroideryPatternManager
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageActivity.IntentListener
import org.catrobat.catroid.stage.StageListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.ref.WeakReference

/**
 * On Android 10 and later, the file bricks let the user pick the file in the system file picker.
 * The script has to wait until the picker has answered, as it waits for the answer of an ask
 * brick, or the next bricks still see the old value (CATROID-1703).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class FileBricksWaitForThePickerTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** The listeners that the actions registered with the stage, which answers them. */
    private val pickerRequests = mutableListOf<IntentListener>()
    private var savedHandler: Handler? = null
    private var savedStageListener: StageListener? = null
    private var savedStage: WeakReference<StageActivity>? = null

    @Before
    fun setUp() {
        savedHandler = StageActivity.messageHandler
        savedStageListener = StageActivity.stageListener
        savedStage = StageActivity.activeStageActivity
        StageActivity.messageHandler = object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(message: Message) {
                if (message.what == StageActivity.REGISTER_INTENT) {
                    (message.obj as List<*>).filterIsInstance<IntentListener>()
                        .forEach { pickerRequests.add(it) }
                }
            }
        }
        val patternManager = mockk<EmbroideryPatternManager> {
            every { validPatternExists() } returns true
        }
        StageActivity.stageListener = mockk<StageListener>(relaxed = true).also {
            it.embroideryPatternManager = patternManager
        }
        val stage = mockk<StageActivity> {
            every { contentResolver } returns
                ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
        }
        StageActivity.activeStageActivity = WeakReference(stage)
    }

    @After
    fun tearDown() {
        StageActivity.messageHandler = savedHandler
        StageActivity.stageListener = savedStageListener
        StageActivity.activeStageActivity = savedStage
    }

    @Test
    fun readVariableFromFileWaitsForThePickedFile() {
        val variable = UserVariable("value", "old")
        val action = ReadVariableFromFileAction().apply {
            formula = Formula("value.txt")
            userVariable = variable
        }
        val pickedFile = folder.newFile("value.txt").apply { writeText("new") }

        assertWaitsForOnePickerRequest(action)
        assertEquals("old", variable.value)

        pickerRequests.single().onIntentResult(
            Activity.RESULT_OK, Intent().setData(Uri.fromFile(pickedFile))
        )

        assertTrue(action.act(1f))
        assertEquals("new", variable.value)
    }

    @Test
    fun readVariableFromFileKeepsTheValueWhenThePickerIsCancelled() {
        val variable = UserVariable("value", "old")
        val action = ReadVariableFromFileAction().apply {
            formula = Formula("value.txt")
            userVariable = variable
        }

        assertWaitsForOnePickerRequest(action)
        pickerRequests.single().onIntentResult(Activity.RESULT_CANCELED, null)

        assertTrue(action.act(1f))
        assertEquals("old", variable.value)
    }

    @Test
    fun writeVariableToFileWaitsForThePicker() {
        val action = WriteVariableToFileAction().apply {
            formula = Formula("value.txt")
            userVariable = UserVariable("value", "written")
        }

        assertWaitsForOnePickerRequest(action)
        pickerRequests.single().onIntentResult(Activity.RESULT_CANCELED, null)

        assertTrue(action.act(1f))
    }

    @Test
    fun writeEmbroideryToFileWaitsForThePicker() {
        val action = WriteEmbroideryToFileAction().apply {
            formula = Formula("pattern.dst")
        }

        assertWaitsForOnePickerRequest(action)
        pickerRequests.single().onIntentResult(Activity.RESULT_CANCELED, null)

        assertTrue(action.act(1f))
    }

    @Test
    fun aFileBrickThatRunsAgainOpensThePickerAgain() {
        val action = ReadVariableFromFileAction().apply {
            formula = Formula("value.txt")
            userVariable = UserVariable("value", "old")
        }
        assertWaitsForOnePickerRequest(action)
        pickerRequests.single().onIntentResult(Activity.RESULT_CANCELED, null)
        assertTrue(action.act(1f))

        action.restart()

        assertFalse(action.act(1f))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, pickerRequests.size)
    }

    @Test
    fun aRestartedFileBrickIgnoresTheAnswerOfItsEarlierPicker() {
        val variable = UserVariable("value", "old")
        val action = ReadVariableFromFileAction().apply {
            formula = Formula("value.txt")
            userVariable = variable
        }
        val earlierFile = folder.newFile("earlier.txt").apply { writeText("earlier") }
        val laterFile = folder.newFile("later.txt").apply { writeText("later") }
        assertWaitsForOnePickerRequest(action)
        val earlierPicker = pickerRequests.single()

        action.restart()
        assertFalse(action.act(1f))
        shadowOf(Looper.getMainLooper()).idle()
        val laterPicker = pickerRequests.last()

        earlierPicker.onIntentResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(earlierFile)))
        assertFalse(action.act(1f))
        assertEquals("old", variable.value)

        laterPicker.onIntentResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(laterFile)))
        assertTrue(action.act(1f))
        assertEquals("later", variable.value)
    }

    private fun assertWaitsForOnePickerRequest(action: Action) {
        assertFalse(action.act(1f))
        assertFalse(action.act(1f))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, pickerRequests.size)
    }
}
