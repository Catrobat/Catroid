/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2026  The Catrobat Team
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
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.UserDefinedScript
import org.catrobat.catroid.content.bricks.AssertUserListsBrick
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.Brick.BrickData
import org.catrobat.catroid.content.bricks.ForItemInUserListBrick
import org.catrobat.catroid.content.bricks.ForeverBrick
import org.catrobat.catroid.content.bricks.UserDataBrick
import org.catrobat.catroid.content.bricks.UserDefinedBrick
import org.catrobat.catroid.content.bricks.UserDefinedReceiverBrick
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.ui.controller.BackpackListManager
import org.catrobat.catroid.ui.recyclerview.controller.SceneController
import org.catrobat.catroid.ui.recyclerview.controller.ScriptController
import org.catrobat.catroid.ui.recyclerview.controller.SpriteController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject

@RunWith(AndroidJUnit4::class)
class BackpackUserDataBrickTest {
    private val projectManager: ProjectManager by inject(ProjectManager::class.java)
    private lateinit var backpackListManager: BackpackListManager
    private lateinit var project: Project
    private lateinit var firstSprite: Sprite
    private lateinit var secondSprite: Sprite
    private lateinit var projectList: UserList

    @Before
    fun setUp() {
        backpackListManager = BackpackListManager.getInstance()
        TestUtils.clearBackPack(backpackListManager)
        createProject()
    }

    @After
    fun tearDown() {
        TestUtils.deleteProjects(PROJECT_NAME)
        TestUtils.clearBackPack(backpackListManager)
    }

    @Test
    fun unpackedScriptUsesTheListsAndVariablesOfTheProject() {
        val brick = ForItemInUserListBrick()
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = projectList
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_VARIABLE] =
            firstSprite.getUserVariable(SPRITE_VARIABLE_NAME)
        addScriptWith(brick)

        packAndUnpackScriptInto(secondSprite)
        val unpackedBrick = firstBrickOf(secondSprite)

        val createdVariable = secondSprite.getUserVariable(SPRITE_VARIABLE_NAME)
        assertNotNull(createdVariable)
        assertNull(project.getUserVariable(SPRITE_VARIABLE_NAME))
        assertSame(projectList, unpackedBrick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
        assertSame(
            createdVariable,
            unpackedBrick.getUserVariableWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_VARIABLE)
        )
    }

    @Test
    fun unpackedScriptCreatesAMissingLocalList() {
        val brick = AssertUserListsBrick()
        brick.userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = projectList
        brick.userDataMap[BrickData.ASSERT_LISTS_EXPECTED] = firstSprite.getUserList(SPRITE_LIST_NAME)
        addScriptWith(brick)

        packAndUnpackScriptInto(secondSprite)
        val unpackedBrick = firstBrickOf(secondSprite)

        val createdList = secondSprite.getUserList(SPRITE_LIST_NAME)
        assertNotNull(createdList)
        assertSame(projectList, unpackedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL))
        assertSame(createdList, unpackedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_EXPECTED))
    }

    @Test
    fun unpackedScriptConnectsABrickInsideALoop() {
        val brick = ForItemInUserListBrick()
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = projectList
        val foreverBrick = ForeverBrick()
        foreverBrick.addBrick(brick)
        addScriptWith(foreverBrick)

        packAndUnpackScriptInto(secondSprite)

        val unpackedForeverBrick = secondSprite.getScript(0).getBrick(0) as ForeverBrick
        val unpackedBrick = unpackedForeverBrick.nestedBricks[0] as UserDataBrick
        assertSame(projectList, unpackedBrick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
    }

    @Test
    fun unpackedScriptKeepsTwoDifferentListsApartWhenOneIsRenamed() {
        val brick = AssertUserListsBrick()
        brick.userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = UserList(TAKEN_NAME)
        brick.userDataMap[BrickData.ASSERT_LISTS_EXPECTED] = UserList(RENAMED_NAME)
        addScriptWith(brick)
        secondSprite.addUserVariable(UserVariable(TAKEN_NAME))

        packAndUnpackScriptInto(secondSprite)
        val unpackedBrick = firstBrickOf(secondSprite)

        val actualList = unpackedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL)
        val expectedList = unpackedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_EXPECTED)
        assertNotNull(actualList)
        assertNotNull(expectedList)
        assertNotSame(actualList, expectedList)
        assertSame(secondSprite.getUserList(RENAMED_NAME), expectedList)
    }

    @Test
    fun unpackedObjectUsesTheListsAndVariablesOfTheProject() {
        val brick = ForItemInUserListBrick()
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = projectList
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_VARIABLE] =
            firstSprite.getUserVariable(SPRITE_VARIABLE_NAME)
        addScriptWith(brick)

        val spriteController = SpriteController()
        val packedSprite = spriteController.pack(firstSprite)
        val unpackedSprite = spriteController.unpack(packedSprite, project, project.defaultScene)
        val unpackedBrick = firstBrickOf(unpackedSprite)

        val createdVariable = unpackedSprite.getUserVariable(SPRITE_VARIABLE_NAME)
        assertNotNull(createdVariable)
        assertSame(projectList, unpackedBrick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
        assertSame(
            createdVariable,
            unpackedBrick.getUserVariableWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_VARIABLE)
        )
    }

    @Test
    fun copiedSceneKeepsTheSelectedLists() {
        val brick = AssertUserListsBrick()
        brick.userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = projectList
        brick.userDataMap[BrickData.ASSERT_LISTS_EXPECTED] = firstSprite.getUserList(SPRITE_LIST_NAME)
        addScriptWith(brick)
        XstreamSerializer.getInstance().saveProject(project)

        val copiedScene = SceneController().copy(project.defaultScene, project)
        val copiedSprite = copiedScene.getSprite(FIRST_SPRITE_NAME)
        val copiedBrick = firstBrickOf(copiedSprite)

        assertSame(projectList, copiedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL))
        assertSame(
            copiedSprite.getUserList(SPRITE_LIST_NAME),
            copiedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_EXPECTED)
        )
    }

    @Test
    fun unpackedScriptWithoutStoredScopeUsesTheListOfTheProject() {
        val brick = ForItemInUserListBrick()
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = projectList
        addScriptWith(brick)

        packScript()
        forgetStoredScopes()
        unpackScriptInto(secondSprite)
        val unpackedBrick = firstBrickOf(secondSprite)

        assertSame(projectList, unpackedBrick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
        assertTrue(secondSprite.userLists.isEmpty())
    }

    @Test
    fun unpackedScriptWithoutStoredScopeUsesTheListOfTheObject() {
        val brick = AssertUserListsBrick()
        brick.userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = firstSprite.getUserList(SPRITE_LIST_NAME)
        addScriptWith(brick)
        val existingList = UserList(SPRITE_LIST_NAME)
        secondSprite.addUserList(existingList)

        packScript()
        forgetStoredScopes()
        unpackScriptInto(secondSprite)
        val unpackedBrick = firstBrickOf(secondSprite)

        assertSame(existingList, unpackedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL))
        assertEquals(1, secondSprite.userLists.size)
    }

    @Test
    fun unpackedDefinitionOfAPackedUserDefinedBrickUsesTheListOfTheProject() {
        val forItemInListBrick = ForItemInUserListBrick()
        forItemInListBrick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = projectList
        val userDefinedBrick = UserDefinedBrick()
        val definition = UserDefinedScript(userDefinedBrick.userDefinedBrickID)
        definition.scriptBrick = UserDefinedReceiverBrick(userDefinedBrick)
        definition.addBrick(forItemInListBrick)
        firstSprite.addScript(definition)
        firstSprite.addUserDefinedBrick(userDefinedBrick)
        val script = StartScript()
        script.addBrick(userDefinedBrick)
        firstSprite.addScript(script)

        val bricksToPack = ArrayList<Brick>()
        script.addToFlatList(bricksToPack)
        ScriptController().pack(BACKPACK_GROUP_NAME, bricksToPack)
        unpackScriptInto(secondSprite)

        val unpackedDefinition = secondSprite.getUserDefinedScript(userDefinedBrick.userDefinedBrickID)
        val unpackedBrick = unpackedDefinition.getBrick(0) as UserDataBrick
        assertSame(projectList, unpackedBrick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
        assertTrue(secondSprite.userLists.isEmpty())
    }

    @Test
    fun unpackedScriptKeepsTheListsOfAllBricksApartWhenAnEarlierBrickRenamesOne() {
        val firstBrick = ForItemInUserListBrick()
        firstBrick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = UserList(TAKEN_NAME)
        val secondBrick = AssertUserListsBrick()
        secondBrick.userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = UserList(TAKEN_NAME)
        secondBrick.userDataMap[BrickData.ASSERT_LISTS_EXPECTED] = UserList(RENAMED_NAME)
        val script = StartScript()
        script.addBrick(firstBrick)
        script.addBrick(secondBrick)
        firstSprite.addScript(script)
        secondSprite.addUserVariable(UserVariable(TAKEN_NAME))

        packAndUnpackScriptInto(secondSprite)
        val unpackedSecondBrick = secondSprite.getScript(0).getBrick(1) as UserDataBrick

        assertNotSame(
            unpackedSecondBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL),
            unpackedSecondBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_EXPECTED)
        )
    }

    private fun forgetStoredScopes() {
        backpackListManager.backpack.backpackedUserLists.remove(BACKPACK_GROUP_NAME)
        backpackListManager.backpack.backpackedUserVariables.remove(BACKPACK_GROUP_NAME)
    }

    private fun addScriptWith(brick: Brick) {
        val script = StartScript()
        script.addBrick(brick)
        firstSprite.addScript(script)
    }

    private fun packAndUnpackScriptInto(destinationSprite: Sprite) {
        packScript()
        unpackScriptInto(destinationSprite)
    }

    private fun packScript() {
        val bricksToPack = ArrayList<Brick>()
        firstSprite.getScript(0).addToFlatList(bricksToPack)
        ScriptController().pack(BACKPACK_GROUP_NAME, bricksToPack)
    }

    private fun unpackScriptInto(destinationSprite: Sprite) {
        val scriptController = ScriptController()
        projectManager.currentSprite = destinationSprite
        backpackListManager.backpackedScripts[BACKPACK_GROUP_NAME]?.forEach { script ->
            scriptController.unpack(BACKPACK_GROUP_NAME, script, destinationSprite)
        }
    }

    private fun firstBrickOf(sprite: Sprite): UserDataBrick =
        sprite.getScript(0).getBrick(0) as UserDataBrick

    private fun createProject() {
        project = Project(ApplicationProvider.getApplicationContext(), PROJECT_NAME)
        projectList = UserList(PROJECT_LIST_NAME)
        project.addUserList(projectList)

        firstSprite = Sprite(FIRST_SPRITE_NAME)
        firstSprite.addUserList(UserList(SPRITE_LIST_NAME))
        firstSprite.addUserVariable(UserVariable(SPRITE_VARIABLE_NAME))
        secondSprite = Sprite("secondSprite")
        project.defaultScene.addSprite(firstSprite)
        project.defaultScene.addSprite(secondSprite)

        projectManager.currentProject = project
        projectManager.currentSprite = firstSprite
    }

    companion object {
        private const val PROJECT_NAME = "BackpackUserDataBrickTest"
        private const val BACKPACK_GROUP_NAME = "user data bricks"
        private const val FIRST_SPRITE_NAME = "firstSprite"
        private const val PROJECT_LIST_NAME = "projectList"
        private const val SPRITE_LIST_NAME = "spriteList"
        private const val SPRITE_VARIABLE_NAME = "spriteVariable"
        private const val TAKEN_NAME = "taken"
        private const val RENAMED_NAME = "taken (1)"
    }
}
