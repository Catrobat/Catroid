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
package org.catrobat.catroid.test.io

import org.catrobat.catroid.io.LookFileGarbageCollector
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LookFileGarbageCollectorArchiveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var projectDir: File
    private lateinit var imageDir: File

    @Before
    fun setUp() {
        projectDir = tempFolder.newFolder("project")
        imageDir = File(projectDir, "Scene 1/images").apply { mkdirs() }
    }

    private fun image(name: String) = File(imageDir, name).apply { createNewFile() }

    @Test
    fun testUnreferencedImagesAreExcluded() {
        val used = image("used.png")
        val unused = image("unused.png")
        image(".nomedia")
        File(projectDir, "code.xml").writeText("<look fileName=\"used.png\" name=\"a\"/>")

        val selection = LookFileGarbageCollector.selectForArchive(projectDir)

        assertEquals(setOf(unused), selection.excludedFiles)
        assertEquals(false, selection.excludedFiles.contains(used))
    }

    @Test
    fun testSingleQuotesAndSpacesAroundEqualsAreRecognized() {
        image("a.png")
        image("b.png")
        File(projectDir, "code.xml").writeText("<look fileName='a.png'/><look fileName = \"b.png\"/>")

        assertEquals(emptySet<File>(), LookFileGarbageCollector.selectForArchive(projectDir).excludedFiles)
    }

    @Test
    fun testXmlReferencesInFileNamesAreDecoded() {
        image("photo\r.png")
        image("a&b.png")
        image("x&#xd;y.png")
        File(projectDir, "code.xml").writeText(
            "<look fileName=\"photo&#xd;.png\"/><look fileName=\"a&amp;b.png\"/>" +
                "<look fileName=\"x&amp;#xd;y.png\"/>"
        )

        val selection = LookFileGarbageCollector.selectForArchive(projectDir)

        assertEquals(emptySet<File>(), selection.excludedFiles)
    }
}
