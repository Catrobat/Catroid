/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2025  The Catrobat Team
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
import org.catrobat.catroid.content.Script
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.AssertUserListsBrick
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.Brick.BrickData
import org.catrobat.catroid.content.bricks.ForItemInUserListBrick
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.ui.controller.BackpackListManager
import org.catrobat.catroid.ui.recyclerview.controller.ScriptController
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.java.KoinJavaComponent.inject

@RunWith(AndroidJUnit4::class)
class BackpackUserDataTest {
    private val manager: ProjectManager by inject(ProjectManager::class.java)
    private val controller = ScriptController()
    private val source = Sprite("source")
    private val target = Sprite("target")
    private val script = StartScript()
    private val items = UserList("items")
    private val item = UserVariable("item")
    private lateinit var project: Project

    @Before
    fun setUp() {
        TestUtils.clearBackPack(BackpackListManager.getInstance())
        project = Project(ApplicationProvider.getApplicationContext(), javaClass.simpleName)
        project.defaultScene.addSprite(source)
        project.defaultScene.addSprite(target)
        manager.currentProject = project
        manager.currentSprite = source
        project.userLists.add(items)
        source.userVariables.add(item)
        source.addScript(script)
        script.addBrick(AssertUserListsBrick().apply {
            userDataMap[BrickData.ASSERT_LISTS_ACTUAL] = items
            userDataMap[BrickData.ASSERT_LISTS_EXPECTED] = null
        })
        script.addBrick(ForItemInUserListBrick().apply {
            userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST] = items
            userDataMap[BrickData.FOR_ITEM_IN_USERLIST_VARIABLE] = item
        })
    }

    @After
    fun tearDown() {
        TestUtils.deleteProjects(javaClass.simpleName)
        TestUtils.clearBackPack(BackpackListManager.getInstance())
    }

    @Test
    fun copyUsesDestinationVariable() {
        target.userVariables.add(UserVariable(item.name))
        checkSelections(controller.copy(script, project, project.defaultScene, target))
    }

    @Test
    fun unpackScriptReusesExistingData() {
        val bricks = arrayListOf<Brick>()
        script.addToFlatList(bricks)
        controller.pack("group", bricks)
        target.userVariables.add(UserVariable(item.name))
        val packed = BackpackListManager.getInstance().backpackedScripts["group"]!!.single()
        controller.unpack("group", packed, target)
        checkSelections(target.scriptList.single())
    }

    @Test
    fun unpackSpriteCreatesMissingDataInOriginalScope() {
        val packed = Sprite("packed")
        controller.packForSprite(source, script, packed)
        project.userLists.remove(items)
        controller.unpackForSprite(packed.name, packed.scriptList.single(), project, project.defaultScene, target)
        checkSelections(target.scriptList.single())
    }

    private fun checkSelections(result: Script) {
        val list = project.userLists.single { it.name == items.name }
        val variable = target.userVariables.single { it.name == item.name }
        val assertion = result.brickList.filterIsInstance<AssertUserListsBrick>().single()
        val loop = result.brickList.filterIsInstance<ForItemInUserListBrick>().single()
        Assert.assertSame(list, assertion.userDataMap[BrickData.ASSERT_LISTS_ACTUAL])
        Assert.assertNull(assertion.userDataMap[BrickData.ASSERT_LISTS_EXPECTED])
        Assert.assertSame(list, loop.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_LIST])
        Assert.assertSame(variable, loop.userDataMap[BrickData.FOR_ITEM_IN_USERLIST_VARIABLE])
    }
}
