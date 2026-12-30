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
package org.catrobat.catroid.test.content.bricks

import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.AssertUserListsBrick
import org.catrobat.catroid.content.bricks.Brick.BrickData
import org.catrobat.catroid.content.bricks.ForItemInUserListBrick
import org.catrobat.catroid.content.bricks.UserDataBrick
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.test.MockUtil
import org.catrobat.catroid.ui.recyclerview.controller.SpriteController
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class CopyUserDataBrickTest {
    private lateinit var project: Project
    private lateinit var sprite: Sprite
    private lateinit var projectList: UserList
    private lateinit var spriteList: UserList
    private lateinit var spriteVariable: UserVariable

    @Before
    fun setUp() {
        project = Project(MockUtil.mockContextForProject(), "testProject")
        sprite = Sprite("testSprite")
        project.defaultScene.addSprite(sprite)

        projectList = UserList(PROJECT_LIST_NAME)
        project.addUserList(projectList)
        spriteList = UserList(SPRITE_LIST_NAME)
        sprite.addUserList(spriteList)
        spriteVariable = UserVariable(SPRITE_VARIABLE_NAME)
        sprite.addUserVariable(spriteVariable)
    }

    @Test
    fun copiedForItemInListBrickKeepsItsLocalListAndVariable() {
        val brick = ForItemInUserListBrick()
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = spriteList
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_VARIABLE] = spriteVariable

        val copiedSprite = copySpriteWith(brick)
        val copiedBrick = firstBrickOf(copiedSprite)

        val copiedList = copiedSprite.getUserList(SPRITE_LIST_NAME)
        val copiedVariable = copiedSprite.getUserVariable(SPRITE_VARIABLE_NAME)
        assertNotNull(copiedList)
        assertNotNull(copiedVariable)
        assertSame(copiedList, copiedBrick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
        assertSame(
            copiedVariable,
            copiedBrick.getUserVariableWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_VARIABLE)
        )
    }

    @Test
    fun copiedAssertListsBrickKeepsItsProjectAndLocalLists() {
        val brick = AssertUserListsBrick()
        brick.userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = projectList
        brick.userDataMap[BrickData.ASSERT_LISTS_EXPECTED] = spriteList

        val copiedSprite = copySpriteWith(brick)
        val copiedBrick = firstBrickOf(copiedSprite)

        assertSame(projectList, copiedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL))
        assertSame(
            copiedSprite.getUserList(SPRITE_LIST_NAME),
            copiedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_EXPECTED)
        )
    }

    @Test
    fun copiedBrickWithoutSelectionStaysEmpty() {
        val brick = ForItemInUserListBrick()

        val copiedBrick = firstBrickOf(copySpriteWith(brick))

        assertNull(copiedBrick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
        assertNull(copiedBrick.getUserVariableWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_VARIABLE))
    }

    @Test
    fun cloneOfAnObjectKeepsTheListsAndVariableOfItsForItemInListBrick() {
        val brick = ForItemInUserListBrick()
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = spriteList
        brick.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_VARIABLE] = spriteVariable
        addScriptWith(brick)
        ProjectManager.getInstance().currentProject = project

        val clone = SpriteController().copyForCloneBrick(sprite)
        val clonedBrick = firstBrickOf(clone)

        val clonedList = clone.getUserList(SPRITE_LIST_NAME)
        val clonedVariable = clone.getUserVariable(SPRITE_VARIABLE_NAME)
        assertNotNull(clonedList)
        assertNotNull(clonedVariable)
        assertSame(clonedList, clonedBrick.getUserListWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_LIST))
        assertSame(
            clonedVariable,
            clonedBrick.getUserVariableWithBrickData(BrickData.FOR_ITEM_IN_USERLIST_VARIABLE)
        )
    }

    @Test
    fun cloneOfAnObjectKeepsTheProjectListOfItsAssertListsBrick() {
        val brick = AssertUserListsBrick()
        brick.userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = projectList
        brick.userDataMap[BrickData.ASSERT_LISTS_EXPECTED] = spriteList
        addScriptWith(brick)
        ProjectManager.getInstance().currentProject = project

        val clone = SpriteController().copyForCloneBrick(sprite)
        val clonedBrick = firstBrickOf(clone)

        assertSame(projectList, clonedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_ACTUAL))
        assertSame(
            clone.getUserList(SPRITE_LIST_NAME),
            clonedBrick.getUserListWithBrickData(BrickData.ASSERT_LISTS_EXPECTED)
        )
    }

    private fun addScriptWith(brick: UserDataBrick) {
        val script = StartScript()
        script.addBrick(brick)
        sprite.addScript(script)
    }

    private fun copySpriteWith(brick: UserDataBrick): Sprite {
        addScriptWith(brick)
        return SpriteController().copy(sprite, project, project.defaultScene)
    }

    private fun firstBrickOf(sprite: Sprite): UserDataBrick =
        sprite.getScript(0).getBrick(0) as UserDataBrick

    companion object {
        private const val PROJECT_LIST_NAME = "projectList"
        private const val SPRITE_LIST_NAME = "spriteList"
        private const val SPRITE_VARIABLE_NAME = "spriteVariable"
    }
}
