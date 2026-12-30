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
import org.catrobat.catroid.content.bricks.UserDefinedBrick
import org.catrobat.catroid.content.bricks.WaitBrick
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.test.xmlformat.ClassDiscoverer
import org.catrobat.catroid.userbrick.UserDefinedBrickInput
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
    fun aScriptThatCannotBeLoadedLeavesTheOthersInItsGroup() {
        val backpack = Backpack().apply {
            backpackedScripts[GROUP] = listOf(scriptWith(NoteBrick()), scriptWith(WaitBrick()))
        }
        serializer.saveBackpack(backpack)
        val afterFirstScript = NoteBrick::class.java.name
        replaceInFile("\"scripttype\": \"StartScript\"", "\"scripttype\": \"RemovedScript\"", afterFirstScript)

        assertEquals(listOf(NoteBrick::class.java), classesOf(bricksOf(serializer.loadBackpack())))
    }

    @Test
    fun aSectionThatCannotBeLoadedLeavesTheOthersInTheBackpack() {
        serializer.saveBackpack(backpackWithScripts(GROUP to listOf(NoteBrick())))
        replaceInFile("\"backpackedScenes\": []", "\"backpackedScenes\": {}", "{")

        val loaded = serializer.loadBackpack()

        assertEquals(setOf(GROUP), loaded.backpackedScripts.keys)
        assertTrue(loaded.backpackedScenes.isEmpty())
    }

    /** BackpackListManager goes through all groups after loading, and a null group crashes it. */
    @Test
    fun aGroupThatIsNullIsLeftOut() {
        serializer.saveBackpack(backpackWithScripts("good" to listOf(NoteBrick())))
        replaceInFile("\"good\":", "\"empty\": null, \"good\":", "\"backpackedScripts\"")

        assertEquals(setOf("good"), serializer.loadBackpack().backpackedScripts.keys)
    }

    @Test
    fun aGroupThatIsNullIsLeftOutTogetherWithABadOne() {
        serializer.saveBackpack(backpackWithScripts("good" to listOf(NoteBrick()), "bad" to listOf(WaitBrick())))
        replaceInFile("\"scripttype\": \"StartScript\"", "\"scripttype\": \"RemovedScript\"", "\"bad\"")
        replaceInFile("\"good\":", "\"empty\": null, \"good\":", "\"backpackedScripts\"")

        assertEquals(setOf("good"), serializer.loadBackpack().backpackedScripts.keys)
    }

    /** BackpackListManager calls setParents() for every script, and a script without a brick list crashes it. */
    @Test
    fun aScriptWithoutPropertiesIsLeftOut() {
        assertOnlyTheGoodScriptIsLoaded(GOOD_SCRIPT, SCRIPT_WITHOUT_PROPERTIES)
    }

    @Test
    fun aScriptWhoseBrickListIsNullIsLeftOut() {
        assertOnlyTheGoodScriptIsLoaded(GOOD_SCRIPT, SCRIPT_WITHOUT_BRICK_LIST)
    }

    @Test
    fun aScriptThatIsNullIsLeftOut() {
        assertOnlyTheGoodScriptIsLoaded(GOOD_SCRIPT, "null")
    }

    @Test
    fun brokenScriptsAreLeftOutTogetherWithOneThatNoLongerExists() {
        assertOnlyTheGoodScriptIsLoaded(
            REMOVED_SCRIPT, SCRIPT_WITHOUT_PROPERTIES, GOOD_SCRIPT, SCRIPT_WITHOUT_BRICK_LIST, "null"
        )
    }

    @Test
    fun aSectionThatIsNullLeavesTheOthersInTheBackpack() {
        serializer.saveBackpack(backpackWithScripts(GROUP to listOf(NoteBrick())))
        replaceInFile("\"backpackedSprites\": []", "\"backpackedSprites\": null", "{")

        val loaded = serializer.loadBackpack()

        assertEquals(setOf(GROUP), loaded.backpackedScripts.keys)
        assertEquals(emptyList<Sprite>(), loaded.backpackedSprites)
    }

    @Test
    fun aSpriteThatIsNullLeavesTheOthersInTheBackpack() {
        val backpack = Backpack().apply { backpackedSprites.add(Sprite("cat")) }
        serializer.saveBackpack(backpack)
        replaceInFile("[", "[null, ", "\"backpackedSprites\"")

        assertEquals(listOf("cat"), serializer.loadBackpack().backpackedSprites.map { it?.name })
    }

    @Test
    fun everyScriptCanBeLoadedFromTheBackpack() {
        val scriptClasses = ClassDiscoverer.removeAbstractClasses(ClassDiscoverer.getAllSubClassesOf(Script::class.java))
            .filter { scriptClass -> scriptClass.constructors.any { it.parameterCount == 0 } }
        assertTrue("Only ${scriptClasses.size} scripts were found", scriptClasses.size > MANY_SCRIPTS)

        val lost = scriptClasses.filterNot { isLoadedAgain(it.getConstructor().newInstance() as Script) }

        assertEquals("Scripts that were lost in the Backpack", emptyList<Class<*>>(), lost)
    }

    /** The parts are the labels and inputs. The brick asks each of them for its kind when it is shown. */
    @Test
    fun aPartOfAUserDefinedBrickThatNoLongerExistsIsLeftOut() {
        val brick = UserDefinedBrick().apply {
            addLabel("jump")
            addInput("height")
        }
        val partClass = UserDefinedBrickInput::class.java.name
        serializer.saveBackpack(backpackWithScripts(GROUP to listOf(brick)))
        replaceInFile(partClass, "${partClass}Removed", "\"userDefinedBrickDataList\"")

        val loaded = bricksOf(serializer.loadBackpack()).single() as UserDefinedBrick

        assertEquals(listOf("jump"), loaded.userDefinedBrickDataList.map { it?.name })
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

    private fun isLoadedAgain(script: Script): Boolean = runCatching {
        serializer.saveBackpack(Backpack().apply { backpackedScripts[GROUP] = listOf(script) })
        serializer.loadBackpack().backpackedScripts[GROUP].orEmpty().map { it.javaClass } == listOf(script.javaClass)
    }.getOrDefault(false)

    private fun assertOnlyTheGoodScriptIsLoaded(vararg scripts: String) {
        file.writeText("{\"backpackedScripts\": {\"$GROUP\": [${scripts.joinToString()}]}}")

        val loaded: List<Script?> = serializer.loadBackpack().backpackedScripts[GROUP].orEmpty()

        assertEquals(listOf(StartScript::class.java), loaded.map { it?.javaClass })
        loaded.forEach { it?.setParents() }
    }

    private fun backpackWithScripts(vararg groups: Pair<String, List<Brick>>) = Backpack().apply {
        groups.forEach { (name, bricks) ->
            backpackedScripts[name] = listOf(scriptWith(*bricks.toTypedArray()))
        }
    }

    private fun scriptWith(vararg bricks: Brick): Script = StartScript().apply {
        bricks.forEach { addBrick(it) }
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
        assertTrue("$after was not saved", after in json)
        val start = json.indexOf(old, json.indexOf(after))
        assertTrue("$old was not saved after $after", start >= 0)
        file.writeText(json.replaceRange(start, start + old.length, new))
    }

    private companion object {
        const val GROUP = "group"
        const val MANY_BRICKS = 150
        const val MANY_SCRIPTS = 10
        const val GOOD_SCRIPT = """{"scripttype": "StartScript", "properties": {"brickList": []}}"""
        const val SCRIPT_WITHOUT_PROPERTIES = """{"scripttype": "WhenScript"}"""
        const val SCRIPT_WITHOUT_BRICK_LIST = """{"scripttype": "WhenScript", "properties": {"brickList": null}}"""
        const val REMOVED_SCRIPT = """{"scripttype": "RemovedScript", "properties": {"brickList": []}}"""
    }
}
