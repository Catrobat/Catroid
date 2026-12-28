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

package org.catrobat.catroid.test.content.bricks

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.DisplayMetrics
import android.view.LayoutInflater
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** Measures the brick with real fonts on a small screen, 320 dp wide. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShowToastBrickLayoutTest {

    @Test
    fun `the message field fits into the brick when the user enlarges the text`() {
        val clipped = LANGUAGES_WITH_LONG_LABELS.mapNotNull { language ->
            val brick = layOutBrick(language, ENLARGED_TEXT)
            val field = brick.messageField()
            "$language: field from ${field.left} to ${field.right} of ${brick.width}"
                .takeIf { field.left < 0 || field.right > brick.width }
        }

        assertEquals(emptyList<String>(), clipped)
    }

    @Test
    fun `a short label and the message share one line`() {
        listOf(NORMAL_TEXT, ENLARGED_TEXT).forEach { fontScale ->
            val brick = layOutBrick("en", fontScale)
            val label = brick.label()
            val field = brick.messageField()

            assertTrue("Font scale $fontScale", field.top < label.bottom && label.top < field.bottom)
        }
    }

    private fun layOutBrick(language: String, fontScale: Float): View {
        val context = smallScreen(language, fontScale)
        val view = LayoutInflater.from(context).inflate(R.layout.brick_show_toast, null)
        view.findViewById<TextView>(R.id.brick_show_toast_edit_text)
            .setText(R.string.brick_show_toast_default_value)
        view.measure(
            MeasureSpec.makeMeasureSpec(SCREEN_WIDTH, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view.findViewById(R.id.brick_show_toast_layout)
    }

    private fun smallScreen(language: String, fontScale: Float): Context {
        val application = ApplicationProvider.getApplicationContext<Context>()
        val configuration = Configuration(application.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(language))
            this.fontScale = fontScale
            densityDpi = DisplayMetrics.DENSITY_MEDIUM
            screenWidthDp = SCREEN_WIDTH
        }
        return ContextThemeWrapper(application.createConfigurationContext(configuration), R.style.Catroid)
    }

    private fun View.messageField(): View = findViewById(R.id.brick_show_toast_edit_text)

    private fun View.label(): View {
        val text = context.getString(R.string.brick_show_toast)
        return ArrayList<View>()
            .also { found -> findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT) }
            .single()
    }

    private companion object {
        /** On a medium density screen, 1 dp is 1 pixel. */
        const val SCREEN_WIDTH = 320
        const val NORMAL_TEXT = 1f
        const val ENLARGED_TEXT = 1.3f
        val LANGUAGES_WITH_LONG_LABELS = listOf("ta", "ml", "bg", "el", "de", "ar")
    }
}
