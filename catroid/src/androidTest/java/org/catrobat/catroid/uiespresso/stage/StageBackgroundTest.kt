/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2026  The Catrobat Team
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
package org.catrobat.catroid.uiespresso.stage

import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isFocusable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.catrobat.catroid.common.Constants.IMAGE_DIRECTORY_NAME
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.common.ScreenValues
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.ClearBackgroundBrick
import org.catrobat.catroid.content.bricks.PlaceAtBrick
import org.catrobat.catroid.content.bricks.SetSizeToBrick
import org.catrobat.catroid.io.ResourceImporter
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.test.R
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.matchers.StageMatchers
import org.catrobat.catroid.uiespresso.util.rules.BaseActivityTestRule
import org.catrobat.catroid.utils.Resolution
import org.catrobat.catroid.utils.ScreenValueHandler
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class StageBackgroundTest {

    @get:Rule
    val baseActivityTestRule = BaseActivityTestRule(StageActivity::class.java, true, false)

    private lateinit var project: Project

    @Before
    fun setUp() {
        ScreenValues.currentScreenResolution = Resolution(PROJECT_WIDTH, PROJECT_HEIGHT)
        project = UiTestUtils.createDefaultTestProject(PROJECT_NAME)
        XstreamSerializer.getInstance().saveProject(project)
        ScreenValueHandler.updateScreenWidthAndHeight(InstrumentationRegistry.getInstrumentation().context)
    }

    @Test
    fun backgroundWithoutLookIsOpaqueWhite() {
        baseActivityTestRule.launchActivity(null)

        onView(isFocusable()).check(matches(StageMatchers.isColorAtPx(OPAQUE_WHITE, 1, 1)))
    }

    @Test
    fun clearedPenLayerDoesNotCoverTheBackground() {
        val background = project.defaultScene.backgroundSprite
        val blueLook = LookData()
        blueLook.name = BLUE_IMAGE_NAME
        background.lookList.add(blueLook)
        val script = StartScript()
        script.addBrick(PlaceAtBrick(0, 0))
        script.addBrick(SetSizeToBrick(BACKGROUND_SIZE))
        script.addBrick(ClearBackgroundBrick())
        background.addScript(script)
        blueLook.file = ResourceImporter.createImageFileFromResourcesInDirectory(
            InstrumentationRegistry.getInstrumentation().context.resources,
            R.raw.blue_image,
            File(project.defaultScene.directory, IMAGE_DIRECTORY_NAME),
            BLUE_IMAGE_NAME,
            1.0
        )
        XstreamSerializer.getInstance().saveProject(project)

        baseActivityTestRule.launchActivity(null)

        onView(isFocusable()).check(matches(StageMatchers.isColorAtPx(BLUE, 1, 1)))
    }

    companion object {
        private const val PROJECT_NAME = "StageBackgroundTest"
        private const val PROJECT_WIDTH = 480
        private const val PROJECT_HEIGHT = 800
        private const val BLUE_IMAGE_NAME = "blue_image.bmp"
        private const val BACKGROUND_SIZE = 5000.0
        private const val FULL = 255.toByte()
        private val OPAQUE_WHITE = byteArrayOf(FULL, FULL, FULL, FULL)
        private val BLUE = byteArrayOf(0, 162.toByte(), 232.toByte(), FULL)
    }
}
