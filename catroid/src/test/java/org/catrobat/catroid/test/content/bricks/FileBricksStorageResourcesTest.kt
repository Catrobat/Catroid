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

import android.os.Build
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.ReadVariableFromFileBrick
import org.catrobat.catroid.content.bricks.WriteEmbroideryToFileBrick
import org.catrobat.catroid.content.bricks.WriteVariableToFileBrick
import org.catrobat.catroid.ui.runtimepermissions.BrickResourcesToRuntimePermissions
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * From Android 10 on, the file bricks let the user pick the file in the system file picker, which
 * needs no storage permission. WRITE_EXTERNAL_STORAGE cannot even be granted there (the manifest
 * declares it up to API 28), and the stage did not start while it was missing (CATROID-1703).
 */
@RunWith(RobolectricTestRunner::class)
class FileBricksStorageResourcesTest {

    @Test
    @Config(sdk = [Build.VERSION_CODES.Q])
    fun fileBricksNeedNoStorageFromAndroid10On() {
        for (brick in fileBricks()) {
            val resources = requiredResources(brick)

            assertEquals(brick.javaClass.simpleName, emptySet<Int>(), storageIn(resources))
            assertEquals(
                brick.javaClass.simpleName,
                emptyList<String>(),
                BrickResourcesToRuntimePermissions.translate(resources, Build.VERSION_CODES.Q)
            )
        }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun fileBricksNeedStorageBeforeAndroid10() {
        assertEquals(
            setOf(Brick.STORAGE_READ),
            storageIn(requiredResources(ReadVariableFromFileBrick("value.txt")))
        )
        assertEquals(
            setOf(Brick.STORAGE_READ, Brick.STORAGE_WRITE),
            storageIn(requiredResources(WriteVariableToFileBrick("value.txt")))
        )
        assertEquals(
            setOf(Brick.STORAGE_READ, Brick.STORAGE_WRITE),
            storageIn(requiredResources(WriteEmbroideryToFileBrick("pattern.dst")))
        )
    }

    private fun fileBricks(): List<Brick> = listOf(
        ReadVariableFromFileBrick("value.txt"),
        WriteVariableToFileBrick("value.txt"),
        WriteEmbroideryToFileBrick("pattern.dst")
    )

    private fun requiredResources(brick: Brick) =
        Brick.ResourcesSet().also { brick.addRequiredResources(it) }

    private fun storageIn(resources: Set<Int>) =
        resources.filter { it == Brick.STORAGE_READ || it == Brick.STORAGE_WRITE }.toSet()
}
