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
package org.catrobat.catroid.formulaeditor.function

import org.catrobat.catroid.formulaeditor.Functions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.util.EnumMap

/**
 * Regression tests for MOD edge cases not covered by testModuloFunction.catrobat.
 */
@RunWith(JUnit4::class)
class MathFunctionProviderTest {

    private lateinit var modFunction: FormulaFunction

    @Before
    fun setUp() {
        val functions = EnumMap<Functions, FormulaFunction>(Functions::class.java)
        MathFunctionProvider().addFunctionsToMap(functions)
        modFunction = requireNotNull(functions[Functions.MOD])
    }

    @Test
    fun testPositiveExactMultipleOfNegativeDivisorReturnsZero() {
        assertEquals(0.0, mod(6.0, -3.0), 0.0)
        assertEquals(0, java.lang.Double.compare(0.0, mod(6.0, -3.0)))
    }

    @Test
    fun testNegativeExactMultipleOfNegativeDivisorReturnsPositiveZero() {
        assertEquals(0, java.lang.Double.compare(0.0, mod(-6.0, -3.0)))
    }

    @Test
    fun testNegativeDividendAndNegativeDivisor() {
        assertEquals(-1.0, mod(-10.0, -3.0), 0.0)
    }

    @Test(timeout = 1000)
    fun testLargeNegativeDividendWithPositiveDivisorDoesNotHang() {
        assertEquals(0.0, mod(-1e20, 1.0), 0.0)
        assertEquals(0, java.lang.Double.compare(0.0, mod(-1e20, 1.0)))
    }

    @Test(timeout = 1000)
    fun testNegativeInfinityDividendWithPositiveDivisorDoesNotHang() {
        assertTrue(mod(Double.NEGATIVE_INFINITY, 1.0).isNaN())
    }

    @Test
    fun testPositiveDividendWithNegativeInfinityDivisorPreservesSignAdjustedResult() {
        assertEquals(Double.NEGATIVE_INFINITY, mod(1.0, Double.NEGATIVE_INFINITY), 0.0)
    }

    @Test
    fun testTinyNegativeDividendWithPositiveDivisorReturnsZero() {
        assertEquals(0.0, mod(-1e-20, 1.0), 0.0)
    }

    @Test
    fun testTinyPositiveDividendWithNegativeDivisorReturnsZero() {
        assertEquals(0.0, mod(1e-20, -1.0), 0.0)
    }

    @Test
    fun testNaNOperandsReturnNaN() {
        assertTrue(mod(Double.NaN, 1.0).isNaN())
        assertTrue(mod(1.0, Double.NaN).isNaN())
        assertTrue(mod(Double.NaN, -1.0).isNaN())
    }

    private fun mod(dividend: Double, divisor: Double): Double {
        return modFunction.execute(dividend, divisor) as? Double
            ?: throw AssertionError("Expected MOD to return a Double")
    }
}
