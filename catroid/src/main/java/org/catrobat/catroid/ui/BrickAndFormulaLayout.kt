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

package org.catrobat.catroid.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isGone
import org.catrobat.catroid.R

/**
 * Shows a brick above its formula in the formula editor. If there is not enough room for both, the brick
 * has to scroll, so that even the tallest line of the formula can be seen completely.
 */
class BrickAndFormulaLayout(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {

    override fun measureChildWithMargins(
        child: View,
        parentWidthMeasureSpec: Int,
        widthUsed: Int,
        parentHeightMeasureSpec: Int,
        heightUsed: Int
    ) {
        val isBrick = child.id == R.id.formula_editor_brick_scroll_view
        val reservedHeight = if (isBrick) measureTallestFormulaLine(parentWidthMeasureSpec, widthUsed) else 0
        super.measureChildWithMargins(
            child, parentWidthMeasureSpec, widthUsed, parentHeightMeasureSpec, heightUsed + reservedHeight
        )
    }

    /** Lines differ in height, for example because of the squares that show colors or because of the script. */
    private fun measureTallestFormulaLine(parentWidthMeasureSpec: Int, widthUsed: Int): Int {
        val formula = findViewById<View>(R.id.formula_editor_formula_space)
        val field = findViewById<TextView>(R.id.formula_editor_edit_field)
        val anyHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        super.measureChildWithMargins(formula, parentWidthMeasureSpec, widthUsed, anyHeight, 0)

        val lines = field.layout
        if (field.isGone || lines.lineCount <= 1) {
            return formula.measuredHeight
        }
        val tallestLine = (0 until lines.lineCount).maxOf { lines.getLineBottom(it) - lines.getLineTop(it) }
        val margins = formula.measuredHeight - field.measuredHeight
        return margins + field.compoundPaddingTop + tallestLine + field.compoundPaddingBottom
    }
}
