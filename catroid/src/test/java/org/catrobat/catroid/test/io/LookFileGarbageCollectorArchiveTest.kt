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
import org.catrobat.catroid.ui.recyclerview.fragment.ProjectUndoManager
import org.junit.After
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
    private lateinit var codeFile: File

    private val emptySnapshot = ProjectUndoManager.VariableSnapshot(
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
    )

    @Before
    fun setUp() {
        projectDir = tempFolder.newFolder("project")
        imageDir = File(projectDir, "Scene 1/images").apply { mkdirs() }
        codeFile = File(projectDir, "code.xml")
        ProjectUndoManager.setHistoryRootForTesting(tempFolder.newFolder("history"))
    }

    @After
    fun tearDown() {
        ProjectUndoManager.setHistoryRootForTesting(null)
    }

    private fun image(name: String) = File(imageDir, name).apply { createNewFile() }

    /** Records [before] as an undo step and makes [after] the current code.xml. */
    private fun editCodeXml(before: String, after: String) {
        codeFile.writeText(before)
        ProjectUndoManager.forProject(projectDir).pushState("scene", "sprite", emptySnapshot)
        codeFile.writeText(after)
    }

    private fun excludedFiles() = LookFileGarbageCollector.selectForArchive(projectDir).excludedFiles

    @Test
    fun testNothingIsExcludedWithoutHistory() {
        image("unused.png")
        codeFile.writeText("<look fileName=\"used.png\"/>")

        assertEquals(emptySet<File>(), excludedFiles())
    }

    @Test
    fun testOnlyImagesKeptForUndoAreExcluded() {
        image("used.png")
        val keptForUndo = image("deleted.png")
        image("unknown.png")
        editCodeXml(
            "<look fileName=\"used.png\"/><look fileName=\"deleted.png\"/>",
            "<look fileName=\"used.png\"/>"
        )

        assertEquals(setOf(keptForUndo), excludedFiles())
    }

    @Test
    fun testXmlReferencesInFileNamesAreDecoded() {
        val files = setOf(image("photo\r.png"), image("a&b.png"), image("x&#xd;y.png"))
        val looks = "<look fileName=\"photo&#xd;.png\"/><look fileName=\"a&amp;b.png\"/>" +
            "<look fileName=\"x&amp;#xd;y.png\"/>"

        editCodeXml(looks, "<scenes/>")
        assertEquals(files, excludedFiles())

        editCodeXml("<scenes/>", looks)
        assertEquals(emptySet<File>(), excludedFiles())
    }

    @Test
    fun testSingleQuotesAndSpacesAroundEqualsAreRecognized() {
        val files = setOf(image("a.png"), image("b.png"))
        val looks = "<look fileName='a.png'/><look fileName = \"b.png\"/>"

        editCodeXml(looks, "<scenes/>")
        assertEquals(files, excludedFiles())

        editCodeXml("<scenes/>", looks)
        assertEquals(emptySet<File>(), excludedFiles())
    }
}
