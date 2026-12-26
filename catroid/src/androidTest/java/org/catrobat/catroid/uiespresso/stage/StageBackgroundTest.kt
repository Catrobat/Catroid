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
import org.catrobat.catroid.common.ScreenValues
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.matchers.StageMatchers
import org.catrobat.catroid.uiespresso.util.rules.BaseActivityTestRule
import org.catrobat.catroid.utils.Resolution
import org.catrobat.catroid.utils.ScreenValueHandler
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StageBackgroundTest {

    @get:Rule
    val baseActivityTestRule = BaseActivityTestRule(StageActivity::class.java, true, false)

    @Before
    fun setUp() {
        ScreenValues.currentScreenResolution = Resolution(PROJECT_WIDTH, PROJECT_HEIGHT)
        val project = UiTestUtils.createDefaultTestProject(PROJECT_NAME)
        XstreamSerializer.getInstance().saveProject(project)
        ScreenValueHandler.updateScreenWidthAndHeight(InstrumentationRegistry.getInstrumentation().context)
    }

    @Test
    fun backgroundWithoutLookIsOpaqueWhite() {
        baseActivityTestRule.launchActivity(null)

        onView(isFocusable()).check(matches(StageMatchers.isColorAtPx(OPAQUE_WHITE, 1, 1)))
    }

    companion object {
        private const val PROJECT_NAME = "StageBackgroundTest"
        private const val PROJECT_WIDTH = 480
        private const val PROJECT_HEIGHT = 800
        private const val FULL = 255.toByte()
        private val OPAQUE_WHITE = byteArrayOf(FULL, FULL, FULL, FULL)
    }
}
