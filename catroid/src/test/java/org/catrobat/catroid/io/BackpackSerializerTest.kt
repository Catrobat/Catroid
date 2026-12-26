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
package org.catrobat.catroid.io

import org.catrobat.catroid.common.Backpack
import org.catrobat.catroid.content.Script
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.AssertUserListsBrick
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.Brick.BrickData
import org.catrobat.catroid.content.bricks.ForItemInUserListBrick
import org.catrobat.catroid.content.bricks.ForeverBrick
import org.catrobat.catroid.content.bricks.NoteBrick
import org.catrobat.catroid.content.bricks.ScriptBrick
import org.catrobat.catroid.content.bricks.UserDataBrick
import org.catrobat.catroid.content.bricks.WaitBrick
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.test.xmlformat.ClassDiscoverer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * CATROID-1529: one brick that could not be loaded emptied the whole Backpack, because the
 * Backpack file was deleted. The "For each item in list" brick was such a brick.
 */
@RunWith(RobolectricTestRunner::class)
class BackpackSerializerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var file: File
    private lateinit var serializer: BackpackSerializer

    @Before
    fun setUp() {
        file = File(folder.root, "backpack.json")
        serializer = BackpackSerializer(file)
    }

    @Test
    fun aForEachItemBrickKeepsItsListAndVariable() {
        val brick = ForItemInUserListBrick()
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = UserList("names")
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_VARIABLE] = UserVariable("name")
        brick.addBrick(WaitBrick())

        val loaded = saveAndLoad(brick) as ForItemInUserListBrick

        assertEquals("names", loaded.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST)?.name)
        assertEquals("name", loaded.getUserVariableWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_VARIABLE)?.name)
        assertEquals(listOf(WaitBrick::class.java), classesOf(loaded.nestedBricks))
    }

    @Test
    fun anAssertListsBrickKeepsItsLists() {
        val brick = AssertUserListsBrick()
        brick.userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = UserList("actual")
        brick.userDataMap[BrickData.ASSERT_LISTS_EXPECTED] = UserList("expected")

        val loaded = saveAndLoad(brick) as AssertUserListsBrick

        assertEquals("actual", loaded.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL)?.name)
        assertEquals("expected", loaded.getUserListWithBrickData(BrickData.ASSERT_LISTS_EXPECTED)?.name)
    }

    @Test
    fun aForEachItemBrickWithNothingSelectedCanStillBeAskedForItsData() {
        val loaded = saveAndLoad(ForItemInUserListBrick()) as ForItemInUserListBrick

        assertNull(loaded.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
        assertNull(loaded.getUserVariableWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_VARIABLE))
    }

    /** Script bricks are left out, because the Backpack saves their script instead. */
    @Test
    fun everyBrickCanBeLoadedFromTheBackpack() {
        val brickClasses = ClassDiscoverer.removeAbstractClasses(ClassDiscoverer.getAllSubClassesOf(Brick::class.java))
            .filter { brickClass -> brickClass.constructors.any { it.parameterCount == 0 } }
            .filterNot { ScriptBrick::class.java.isAssignableFrom(it) }
        assertTrue("Only ${brickClasses.size} bricks were found", brickClasses.size > MANY_BRICKS)

        val lost = brickClasses.map { it.getConstructor().newInstance() }.filterNot { isLoadedAgain(it) }

        assertEquals("Bricks that were lost in the Backpack", emptyList<Class<*>>(), classesOf(lost))
    }

    @Test
    fun aScriptThatCannotBeLoadedLeavesTheOthersInTheBackpack() {
        val backpack = backpackWithScripts("good" to listOf(NoteBrick()), "bad" to listOf(WaitBrick()))
        backpack.backpackedSprites.add(Sprite("cat"))
        serializer.saveBackpack(backpack)
        replaceInFile("\"scripttype\": \"StartScript\"", "\"scripttype\": \"RemovedScript\"", "\"bad\"")

        val loaded = serializer.loadBackpack()

        assertEquals(setOf("good"), loaded.backpackedScripts.keys)
        assertEquals(listOf("cat"), loaded.backpackedSprites.map { it.name })
        assertEquals("The next load finds nothing", setOf("good"), serializer.loadBackpack().backpackedScripts.keys)
    }

    @Test
    fun aSpriteThatCannotBeLoadedLeavesTheOthersInTheBackpack() {
        val backpack = backpackWithScripts("good" to listOf(NoteBrick()))
        backpack.backpackedSprites.add(Sprite("cat"))
        backpack.backpackedSprites.add(Sprite("dog").apply { addScript(StartScript()) })
        serializer.saveBackpack(backpack)
        replaceInFile("\"scripttype\": \"StartScript\"", "\"scripttype\": \"RemovedScript\"", "\"dog\"")

        val loaded = serializer.loadBackpack()

        assertEquals(listOf("cat"), loaded.backpackedSprites.map { it.name })
        assertEquals(setOf("good"), loaded.backpackedScripts.keys)
    }

    @Test
    fun onlyABrickThatNoLongerExistsIsLeftOut() {
        val forever = ForeverBrick()
        forever.addBrick(WaitBrick())
        forever.addBrick(NoteBrick())
        serializer.saveBackpack(backpackWithScripts(GROUP to listOf(WaitBrick(), forever)))
        file.writeText(file.readText().replace(WaitBrick::class.java.name, "${WaitBrick::class.java.name}Removed"))

        val bricks = bricksOf(serializer.loadBackpack())

        assertEquals(listOf(ForeverBrick::class.java), classesOf(bricks))
        assertEquals(listOf(NoteBrick::class.java), classesOf(bricks.first().nestedBricks()))
        assertEquals("The next load finds nothing", setOf(GROUP), serializer.loadBackpack().backpackedScripts.keys)
    }

    @Test
    fun aFileThatIsNoJsonIsNotDeleted() {
        file.writeText("{\"backpackedScenes\": [")

        val loaded = serializer.loadBackpack()

        assertTrue(loaded.backpackedScripts.isEmpty())
        assertEquals("{\"backpackedScenes\": [", file.readText())
    }

    @Test
    fun anEmptyFileGivesAnEmptyBackpack() {
        file.createNewFile()

        assertTrue(serializer.loadBackpack().backpackedScripts.isEmpty())
    }

    private fun saveAndLoad(brick: Brick): Brick {
        serializer.saveBackpack(
            backpackWithScripts(GROUP to listOf(brick), "other" to listOf(NoteBrick()))
        )
        val loaded = serializer.loadBackpack()
        assertEquals("Scripts left in the Backpack", setOf(GROUP, "other"), loaded.backpackedScripts.keys)
        return bricksOf(loaded).single()
    }

    private fun isLoadedAgain(brick: Brick): Boolean {
        selectUserData(brick)
        return runCatching {
            serializer.saveBackpack(backpackWithScripts(GROUP to listOf(brick)))
            classesOf(bricksOf(serializer.loadBackpack())) == listOf(brick.javaClass)
        }.getOrDefault(false)
    }

    private fun backpackWithScripts(vararg groups: Pair<String, List<Brick>>) = Backpack().apply {
        groups.forEach { (name, bricks) ->
            val script: Script = StartScript()
            bricks.forEach { script.addBrick(it) }
            backpackedScripts[name] = listOf(script)
        }
    }

    private fun bricksOf(backpack: Backpack): List<Brick> =
        backpack.backpackedScripts[GROUP].orEmpty().flatMap { it.brickList }

    private fun classesOf(bricks: List<Brick?>): List<Class<*>?> = bricks.map { it?.javaClass }

    private fun Brick.nestedBricks(): List<Brick> = (this as ForeverBrick).nestedBricks

    private fun selectUserData(brick: Brick) {
        if (brick is UserDataBrick) {
            brick.userDataMap.keys.toList().forEach { brickData ->
                brick.userDataMap[brickData] =
                    if (BrickData.isUserList(brickData)) UserList("list") else UserVariable("variable")
            }
        }
    }

    /** Replaces the first match after the given text, so that only one saved item changes. */
    private fun replaceInFile(old: String, new: String, after: String) {
        val json = file.readText()
        val start = json.indexOf(old, json.indexOf(after))
        assertTrue("$old was not saved after $after", start >= 0)
        file.writeText(json.replaceRange(start, start + old.length, new))
    }

    private companion object {
        const val GROUP = "group"
        const val MANY_BRICKS = 150
    }
}
