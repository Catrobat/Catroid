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

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.io.LookFileGarbageCollector
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.ui.recyclerview.fragment.ProjectUndoManager
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LookFileGarbageCollectorUndoHistoryTest {

    private val projectName = LookFileGarbageCollectorUndoHistoryTest::class.java.simpleName
    private val emptySnapshot = ProjectUndoManager.VariableSnapshot(
        emptyList(), emptyList(), emptyList(), emptyList(), emptyList()
    )

    private lateinit var project: Project
    private lateinit var sprite: Sprite
    private lateinit var lookFile: File
    private lateinit var keptLookFile: File

    @Before
    fun setUp() {
        project = Project(ApplicationProvider.getApplicationContext(), projectName)
        XstreamSerializer.getInstance().saveProject(project)
        sprite = Sprite("sprite")
        project.defaultScene.addSprite(sprite)

        val imageDirectory = File(project.defaultScene.directory, Constants.IMAGE_DIRECTORY_NAME)
        lookFile = File(imageDirectory, "imported look.png")
        lookFile.createNewFile()
        sprite.lookList.add(LookData("imported look", lookFile))
        keptLookFile = File(imageDirectory, "kept look.png")
        keptLookFile.createNewFile()
        sprite.lookList.add(LookData("kept look", keptLookFile))
        XstreamSerializer.getInstance().saveProject(project)
    }

    @After
    fun tearDown() {
        ProjectUndoManager.clearUndoHistoryForProject(project.directory)
        TestUtils.deleteProjects(projectName)
    }

    @Test
    fun testLookReferencedOnlyBySnapshotIsKept() {
        val undoManager = ProjectUndoManager.forProject(project.directory)
        undoManager.pushState(project.defaultScene.name, sprite.name, emptySnapshot)

        sprite.lookList.removeAt(0)
        XstreamSerializer.getInstance().saveProject(project)
        LookFileGarbageCollector().cleanUpUnusedLookFiles(project)

        assertTrue("Image referenced by the undo history must be kept", lookFile.exists())
        val excluded = LookFileGarbageCollector.selectForArchive(project.directory).excludedFiles
        assertTrue("Exports must leave out images only the undo history uses", excluded.contains(lookFile))
        assertFalse("Exports must keep images code.xml still uses", excluded.contains(keptLookFile))

        undoManager.clearHistory()
        LookFileGarbageCollector().cleanUpUnusedLookFiles(project)

        assertFalse("Image must be deleted once no history entry references it", lookFile.exists())
    }
}
