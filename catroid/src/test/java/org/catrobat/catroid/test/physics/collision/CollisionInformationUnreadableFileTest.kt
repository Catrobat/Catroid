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

package org.catrobat.catroid.test.physics.collision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.sensing.CollisionInformation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.io.File

@RunWith(JUnit4::class)
class CollisionInformationUnreadableFileTest {

    @Test
    fun `a look file that cannot be decoded has no collision polygons`() {
        // BitmapFactory reports no MIME type for a missing or undecodable file.
        val lookData = mockk<LookData> {
            every { file } returns File("missing-look.png")
            every { imageMimeType } returns null
        }
        val collisionInformation = CollisionInformation(lookData)

        collisionInformation.loadCollisionPolygon()

        assertEquals(0, collisionInformation.collisionPolygons?.size)
    }

    @Test
    fun `a look file that cannot be decoded is decoded only once for the bubble positions`() {
        assertDecodedOnceWithoutBubblePositions(null)
    }

    @Test
    fun `a transparent look file is decoded only once for the bubble positions`() {
        // A mocked bitmap leaves the pixels at 0, which is transparent.
        val transparentBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 2
            every { height } returns 2
        }
        assertDecodedOnceWithoutBubblePositions(transparentBitmap)
    }

    private fun assertDecodedOnceWithoutBubblePositions(bitmap: Bitmap?) {
        val collisionInformation = CollisionInformation(LookData("look", File("look.png")))
        mockkStatic(BitmapFactory::class)
        try {
            every { BitmapFactory.decodeFile(any()) } returns bitmap

            repeat(2) { collisionInformation.calculateBubblePositions() }

            verify(exactly = 1) { BitmapFactory.decodeFile(any()) }
            assertNull(collisionInformation.leftBubblePos)
            assertNull(collisionInformation.rightBubblePos)
        } finally {
            unmockkStatic(BitmapFactory::class)
        }
    }
}
