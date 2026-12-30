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

package org.catrobat.catroid.test.content.backpack

import androidx.test.core.app.ApplicationProvider
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.common.Constants
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.common.SoundInfo
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Script
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.WhenBackgroundChangesScript
import org.catrobat.catroid.content.WhenConditionScript
import org.catrobat.catroid.content.bricks.AddItemToUserListBrick
import org.catrobat.catroid.content.bricks.AssertUserListsBrick
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.Brick.BrickData
import org.catrobat.catroid.content.bricks.BroadcastBrick
import org.catrobat.catroid.content.bricks.FlashBrick
import org.catrobat.catroid.content.bricks.ForItemInUserListBrick
import org.catrobat.catroid.content.bricks.ForeverBrick
import org.catrobat.catroid.content.bricks.IfLogicBeginBrick
import org.catrobat.catroid.content.bricks.PlaySoundBrick
import org.catrobat.catroid.content.bricks.SetLookBrick
import org.catrobat.catroid.content.bricks.SetVariableBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.FormulaElement
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.ui.controller.BackpackListManager
import org.catrobat.catroid.ui.recyclerview.controller.ScriptController
import org.catrobat.catroid.ui.recyclerview.controller.SpriteController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.get
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class UnpackNestedBricksTest {
    private val projectManager: ProjectManager = get(ProjectManager::class.java)
    private val backpackListManager: BackpackListManager = get(BackpackListManager::class.java)
    private lateinit var project: Project
    private lateinit var sourceSprite: Sprite
    private lateinit var destinationSprite: Sprite

    @Before
    fun setUp() {
        project = createProject("source")
        sourceSprite = Sprite("sourceSprite")
        destinationSprite = Sprite("destinationSprite")
        project.defaultScene.addSprite(sourceSprite)
        project.defaultScene.addSprite(destinationSprite)
        projectManager.currentProject = project
        projectManager.currentSprite = sourceSprite
    }

    @After
    fun tearDown() {
        backpackListManager.backpack.backpackedScripts.clear()
        backpackListManager.backpack.backpackedUserVariables.clear()
        backpackListManager.backpack.backpackedUserLists.clear()
        projectManager.currentProject = null
    }

    @Test
    fun unpackedScriptCreatesAMissingVariableOfANestedBrick() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        addScriptWithNested(setVariableBrick())

        val brick = nestedBrickOf(packAndUnpackScript()) as SetVariableBrick

        assertNotNull(destinationSprite.getUserVariable(VARIABLE_NAME))
        assertSame(destinationSprite.getUserVariable(VARIABLE_NAME), brick.userVariable)
    }

    @Test
    fun unpackedScriptCreatesAMissingListOfANestedBrick() {
        sourceSprite.addUserList(UserList(LIST_NAME))
        addScriptWithNested(addItemBrick())

        val brick = nestedBrickOf(packAndUnpackScript()) as AddItemToUserListBrick

        assertNotNull(destinationSprite.getUserList(LIST_NAME))
        assertSame(destinationSprite.getUserList(LIST_NAME), brick.userList)
    }

    @Test
    fun unpackedScriptCreatesAMissingVariableOfABrickInAnElseBranch() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        val ifBrick = IfLogicBeginBrick()
        ifBrick.addBrickToElseBranch(setVariableBrick())
        sourceSprite.addScript(StartScript().apply { addBrick(ForeverBrick().apply { addBrick(ifBrick) }) })

        val unpackedIfBrick = nestedBrickOf(packAndUnpackScript()) as IfLogicBeginBrick

        val brick = unpackedIfBrick.secondaryNestedBricks[0] as SetVariableBrick
        assertNotNull(destinationSprite.getUserVariable(VARIABLE_NAME))
        assertSame(destinationSprite.getUserVariable(VARIABLE_NAME), brick.userVariable)
    }

    @Test
    fun unpackedScriptAddsTheMessageOfANestedBrick() {
        addScriptWithNested(BroadcastBrick(MESSAGE))
        packScript()
        projectManager.currentProject = createProject("destination")

        unpackScript()

        assertTrue(projectManager.currentProject.broadcastMessageContainer.broadcastMessages.contains(MESSAGE))
    }

    @Test
    fun unpackedScriptKeepsANestedBrickWithoutVariableOrList() {
        sourceSprite.addScript(StartScript().apply {
            addBrick(ForeverBrick().apply {
                addBrick(SetVariableBrick())
                addBrick(AddItemToUserListBrick())
            })
        })

        val nestedBricks = (packAndUnpackScript().getBrick(0) as ForeverBrick).nestedBricks

        assertNull((nestedBricks[0] as SetVariableBrick).userVariable)
        assertNull((nestedBricks[1] as AddItemToUserListBrick).userList)
    }

    @Test
    fun unpackedScriptKeepsABrickWithoutVariableOrList() {
        sourceSprite.addScript(StartScript().apply {
            addBrick(SetVariableBrick())
            addBrick(AddItemToUserListBrick())
        })

        val script = packAndUnpackScript()

        assertNull((script.getBrick(0) as SetVariableBrick).userVariable)
        assertNull((script.getBrick(1) as AddItemToUserListBrick).userList)
    }

    @Test
    fun unpackedScriptRenamesTheVariableOfANestedBrickIfTheNameIsTaken() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        destinationSprite.addUserList(UserList(VARIABLE_NAME))
        addScriptWithNested(setVariableBrick())

        val brick = nestedBrickOf(packAndUnpackScript()) as SetVariableBrick

        assertEquals(1, destinationSprite.userVariables.size)
        assertSame(destinationSprite.userVariables[0], brick.userVariable)
        assertEquals("$VARIABLE_NAME (1)", brick.userVariable.name)
    }

    @Test
    fun unpackedScriptCreatesTheVariableInTheConditionOfTheScript() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        sourceSprite.addScript(WhenConditionScript(variableFormula(VARIABLE_NAME)))

        packAndUnpackScript()

        assertNotNull(destinationSprite.getUserVariable(VARIABLE_NAME))
    }

    @Test
    fun unpackedObjectCreatesTheVariableOfANestedBrick() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        addScriptWithNested(setVariableBrick())

        val unpackedSprite = packAndUnpackObject()

        val brick = nestedBrickOf(unpackedSprite.getScript(0)) as SetVariableBrick
        assertNotNull(unpackedSprite.getUserVariable(VARIABLE_NAME))
        assertSame(unpackedSprite.getUserVariable(VARIABLE_NAME), brick.userVariable)
    }

    @Test
    fun unpackedObjectConnectsTheLookOfANestedBrick() {
        val looks = addTwoLooks()
        addScriptWithNested(SetLookBrick().apply { look = looks[1] })

        val unpackedSprite = packAndUnpackObject()

        val brick = nestedBrickOf(unpackedSprite.getScript(0)) as SetLookBrick
        assertEquals(2, unpackedSprite.lookList.size)
        assertSame(unpackedSprite.lookList[1], brick.look)
    }

    @Test
    fun unpackedObjectConnectsTheSoundOfANestedBrick() {
        val directory = File(project.defaultScene.directory, Constants.SOUND_DIRECTORY_NAME)
        listOf("first", "second").forEach { name ->
            sourceSprite.soundList.add(SoundInfo(name, createFile(directory, name)))
        }
        addScriptWithNested(PlaySoundBrick().apply { sound = sourceSprite.soundList[1] })

        val unpackedSprite = packAndUnpackObject()

        val brick = nestedBrickOf(unpackedSprite.getScript(0)) as PlaySoundBrick
        assertEquals(2, unpackedSprite.soundList.size)
        assertSame(unpackedSprite.soundList[1], brick.sound)
    }

    @Test
    fun unpackedObjectConnectsTheLookOfWhenBackgroundChanges() {
        val looks = addTwoLooks()
        sourceSprite.addScript(WhenBackgroundChangesScript().apply { look = looks[1] })

        val unpackedSprite = packAndUnpackObject()

        val script = unpackedSprite.getScript(0) as WhenBackgroundChangesScript
        assertSame(unpackedSprite.lookList[1], script.look)
    }

    @Test
    fun unpackedScriptCreatesTheVariableInTheFormulaOfABrickWithoutVariable() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        addScriptWithNested(SetVariableBrick(variableFormula(VARIABLE_NAME), null))

        val brick = nestedBrickOf(packAndUnpackScript()) as SetVariableBrick

        assertNotNull(destinationSprite.getUserVariable(VARIABLE_NAME))
        assertNull(brick.userVariable)
    }

    @Test
    fun unpackedScriptCreatesTheListInTheFormulaOfABrickWithoutList() {
        sourceSprite.addUserList(UserList(LIST_NAME))
        val formula = Formula(FormulaElement(FormulaElement.ElementType.USER_LIST, LIST_NAME, null))
        addScriptWithNested(AddItemToUserListBrick(formula))

        val brick = nestedBrickOf(packAndUnpackScript()) as AddItemToUserListBrick

        assertNotNull(destinationSprite.getUserList(LIST_NAME))
        assertNull(brick.userList)
    }

    @Test
    fun unpackedScriptCreatesTheSelectedVariableAndTheOneInTheFormula() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        sourceSprite.addUserVariable(UserVariable(OTHER_VARIABLE_NAME))
        destinationSprite.addUserList(UserList(VARIABLE_NAME))
        destinationSprite.addUserList(UserList(OTHER_VARIABLE_NAME))
        addScriptWithNested(
            SetVariableBrick(variableFormula(OTHER_VARIABLE_NAME), sourceSprite.getUserVariable(VARIABLE_NAME))
        )

        val brick = nestedBrickOf(packAndUnpackScript()) as SetVariableBrick

        assertSame(destinationSprite.getUserVariable("$VARIABLE_NAME (1)"), brick.userVariable)
        assertNotNull(brick.userVariable)
        assertNotNull(destinationSprite.getUserVariable("$OTHER_VARIABLE_NAME (1)"))
        assertEquals(
            listOf("$OTHER_VARIABLE_NAME (1)"),
            brick.formulas[0].formulaTree.getUserDataRecursive(FormulaElement.ElementType.USER_VARIABLE)
        )
    }

    @Test
    fun refusedScriptLeavesNothingInACastProject() {
        addScriptWithVariableAndNestedFlash()
        packScript()
        project.xmlHeader.setIsCastProject(true)
        projectManager.currentSprite = destinationSprite

        ScriptController().unpack(
            GROUP_NAME, backpackListManager.backpackedScripts.getValue(GROUP_NAME).single(), destinationSprite
        )

        assertTrue(destinationSprite.scriptList.isEmpty())
        assertTrue(destinationSprite.userVariables.isEmpty())
        assertTrue(project.userVariables.isEmpty())
    }

    @Test
    fun refusedScriptOfAnObjectLeavesNothingInACastProject() {
        addScriptWithVariableAndNestedFlash()
        val packedSprite = SpriteController().pack(sourceSprite)
        project.xmlHeader.setIsCastProject(true)

        val unpackedSprite = SpriteController().unpack(packedSprite, project, project.defaultScene)

        assertTrue(unpackedSprite.scriptList.isEmpty())
        assertTrue(unpackedSprite.userVariables.isEmpty())
        assertTrue(project.userVariables.isEmpty())
    }

    @Test
    fun unpackedObjectKeepsTheListOfANestedForItemInUserListBrick() {
        sourceSprite.addUserList(UserList(LIST_NAME))
        addScriptWithNested(ForItemInUserListBrick().apply {
            userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = sourceSprite.getUserList(LIST_NAME)
        })

        val brick = nestedBrickOf(packAndUnpackObject().getScript(0)) as ForItemInUserListBrick

        assertEquals(LIST_NAME, brick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST)?.name)
    }

    @Test
    fun unpackedObjectKeepsTheListsOfANestedAssertUserListsBrick() {
        sourceSprite.addUserList(UserList(LIST_NAME))
        addScriptWithNested(AssertUserListsBrick().apply {
            userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = sourceSprite.getUserList(LIST_NAME)
        })

        val brick = nestedBrickOf(packAndUnpackObject().getScript(0)) as AssertUserListsBrick

        assertEquals(LIST_NAME, brick.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL)?.name)
    }

    @Test
    fun unpackedScriptConnectsAllBricksWithTheSameMissingVariable() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        sourceSprite.addScript(StartScript().apply {
            addBrick(ForeverBrick().apply { addBrick(setVariableBrick()) })
            addBrick(setVariableBrick())
        })

        val script = packAndUnpackScript()

        val variable = destinationSprite.getUserVariable(VARIABLE_NAME)
        assertNotNull(variable)
        assertSame(variable, (nestedBrickOf(script) as SetVariableBrick).userVariable)
        assertSame(variable, (script.getBrick(1) as SetVariableBrick).userVariable)
    }

    @Test
    fun unpackedScriptConnectsAllBricksWithTheSameMissingList() {
        sourceSprite.addUserList(UserList(LIST_NAME))
        sourceSprite.addScript(StartScript().apply {
            addBrick(ForeverBrick().apply { addBrick(addItemBrick()) })
            addBrick(addItemBrick())
        })

        val script = packAndUnpackScript()

        val list = destinationSprite.getUserList(LIST_NAME)
        assertNotNull(list)
        assertSame(list, (nestedBrickOf(script) as AddItemToUserListBrick).userList)
        assertSame(list, (script.getBrick(1) as AddItemToUserListBrick).userList)
    }

    @Test
    fun unpackedObjectConnectsTheSameVariableInTwoScripts() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        addScriptWithNested(setVariableBrick())
        sourceSprite.addScript(StartScript().apply { addBrick(setVariableBrick()) })

        val unpackedSprite = packAndUnpackObject()

        val variable = unpackedSprite.getUserVariable(VARIABLE_NAME)
        assertNotNull(variable)
        assertSame(variable, (nestedBrickOf(unpackedSprite.getScript(0)) as SetVariableBrick).userVariable)
        assertSame(variable, (unpackedSprite.getScript(1).getBrick(0) as SetVariableBrick).userVariable)
    }

    @Test
    fun unpackedScriptUsesTheVariableAndListTheObjectAlreadyHas() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        sourceSprite.addUserList(UserList(LIST_NAME))
        val existingVariable = UserVariable(VARIABLE_NAME)
        val existingList = UserList(LIST_NAME)
        destinationSprite.addUserVariable(existingVariable)
        destinationSprite.addUserList(existingList)
        sourceSprite.addScript(StartScript().apply {
            addBrick(setVariableBrick())
            addBrick(addItemBrick())
        })

        val script = packAndUnpackScript()

        assertSame(existingVariable, (script.getBrick(0) as SetVariableBrick).userVariable)
        assertSame(existingList, (script.getBrick(1) as AddItemToUserListBrick).userList)
        assertEquals(1, destinationSprite.userVariables.size)
        assertEquals(1, destinationSprite.userLists.size)
    }

    private fun setVariableBrick() =
        SetVariableBrick().apply { userVariable = sourceSprite.getUserVariable(VARIABLE_NAME) }

    private fun addItemBrick() =
        AddItemToUserListBrick().apply { userList = sourceSprite.getUserList(LIST_NAME) }

    private fun addScriptWithVariableAndNestedFlash() {
        sourceSprite.addUserVariable(UserVariable(VARIABLE_NAME))
        sourceSprite.addScript(StartScript().apply {
            addBrick(setVariableBrick())
            addBrick(ForeverBrick().apply { addBrick(FlashBrick()) })
        })
    }

    private fun variableFormula(name: String) =
        Formula(FormulaElement(FormulaElement.ElementType.USER_VARIABLE, name, null))

    private fun createProject(name: String) =
        Project(ApplicationProvider.getApplicationContext(), name)

    private fun createFile(directory: File, content: String): File {
        directory.mkdirs()
        return File(directory, content).apply { writeText(content) }
    }

    private fun addTwoLooks(): List<LookData> {
        val directory = File(project.defaultScene.directory, Constants.IMAGE_DIRECTORY_NAME)
        listOf("first", "second").forEach { name ->
            sourceSprite.lookList.add(LookData(name, createFile(directory, name)))
        }
        return sourceSprite.lookList
    }

    private fun addScriptWithNested(brick: Brick) {
        sourceSprite.addScript(StartScript().apply { addBrick(ForeverBrick().apply { addBrick(brick) }) })
    }

    private fun nestedBrickOf(script: Script): Brick = (script.getBrick(0) as ForeverBrick).nestedBricks[0]

    private fun packScript() {
        val bricks = ArrayList<Brick>()
        sourceSprite.getScript(0).addToFlatList(bricks)
        ScriptController().pack(GROUP_NAME, bricks)
    }

    private fun unpackScript(): Script {
        projectManager.currentSprite = destinationSprite
        val packedScript = backpackListManager.backpackedScripts.getValue(GROUP_NAME).single()
        ScriptController().unpack(GROUP_NAME, packedScript, destinationSprite)
        return destinationSprite.getScript(0)
    }

    private fun packAndUnpackScript(): Script {
        packScript()
        return unpackScript()
    }

    private fun packAndUnpackObject(): Sprite {
        val packedSprite = SpriteController().pack(sourceSprite)
        return SpriteController().unpack(packedSprite, project, project.defaultScene)
    }

    companion object {
        private const val GROUP_NAME = "group"
        private const val VARIABLE_NAME = "score"
        private const val OTHER_VARIABLE_NAME = "level"
        private const val LIST_NAME = "shopping"
        private const val MESSAGE = "hello"
    }
}
