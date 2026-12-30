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
package org.catrobat.catroid.ui.recyclerview.controller

import android.util.Log
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.cast.CastManager
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Scope
import org.catrobat.catroid.content.Script
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.Brick.BrickData
import org.catrobat.catroid.content.bricks.BroadcastMessageBrick
import org.catrobat.catroid.content.bricks.FormulaBrick
import org.catrobat.catroid.content.bricks.PlaySoundAndWaitBrick
import org.catrobat.catroid.content.bricks.PlaySoundBrick
import org.catrobat.catroid.content.bricks.ScriptBrick
import org.catrobat.catroid.content.bricks.SetLookBrick
import org.catrobat.catroid.content.bricks.UserDataBrick
import org.catrobat.catroid.content.bricks.UserDefinedBrick
import org.catrobat.catroid.content.bricks.UserDefinedReceiverBrick
import org.catrobat.catroid.content.bricks.UserListBrick
import org.catrobat.catroid.content.bricks.UserVariableBrickInterface
import org.catrobat.catroid.content.bricks.WhenBackgroundChangesBrick
import org.catrobat.catroid.formulaeditor.FormulaElement.ElementType
import org.catrobat.catroid.formulaeditor.FormulaElement.ElementType.USER_LIST
import org.catrobat.catroid.formulaeditor.FormulaElement.ElementType.USER_VARIABLE
import org.catrobat.catroid.formulaeditor.UserData
import org.catrobat.catroid.formulaeditor.UserDataWrapper
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.ui.controller.BackpackListManager
import org.catrobat.catroid.ui.recyclerview.util.UniqueNameProvider
import org.koin.java.KoinJavaComponent.inject
import java.io.IOException

class ScriptController {
    private val lookController = LookController()
    private val soundController = SoundController()
    private val projectManager by inject(ProjectManager::class.java)
    private val backpackListManager by inject(BackpackListManager::class.java)

    private val renamedUserVariables = HashMap<String, String>()
    private val renamedUserLists = HashMap<String, String>()

    companion object {
        val TAG: String = ScriptController::class.java.simpleName
        const val GLOBAL_USER_VARIABLE = 0
        const val LOCAL_USER_VARIABLE = 1
        const val MULTIPLAYER_USER_VARIABLE = 2
    }

    @Throws(IOException::class, CloneNotSupportedException::class)
    fun copy(
        scriptToCopy: Script,
        destinationProject: Project?,
        destinationScene: Scene?,
        destinationSprite: Sprite?
    ): Script {

        val script: Script = scriptToCopy.clone()
        val scriptFlatBrickList: List<Brick> = ArrayList()
        script.addToFlatList(scriptFlatBrickList)

        for (brick in scriptFlatBrickList) {
            when (brick) {
                is SetLookBrick ->
                    brick.look = brick.look?.let { look ->
                        lookController.findOrCopy(look, destinationScene, destinationSprite)
                    }

                is WhenBackgroundChangesBrick ->
                    brick.look = brick.look?.let { look ->
                        lookController.findOrCopy(look, destinationScene, destinationSprite)
                    }

                is PlaySoundBrick ->
                    brick.sound = brick.sound?.let { sound ->
                        soundController.findOrCopy(sound, destinationScene, destinationSprite)
                    }

                is PlaySoundAndWaitBrick ->
                    brick.sound = brick.sound?.let { sound ->
                        soundController.findOrCopy(sound, destinationScene, destinationSprite)
                    }

                is UserVariableBrickInterface ->
                    brick.userVariable?.let {
                        updateUserVariable(brick, destinationProject, destinationSprite)
                    }

                is UserListBrick ->
                    brick.userList?.let {
                        updateUserList(brick, destinationProject, destinationSprite)
                    }

                is UserDataBrick ->
                    updateUserData(brick, destinationProject, destinationSprite)
            }
        }
        return script
    }

    @Throws(CloneNotSupportedException::class)
    fun pack(groupName: String?, bricksToPack: List<Brick>?) {
        val scriptsToPack: MutableList<Script> = ArrayList()
        val userDefinedBrickListToPack: MutableList<UserDefinedBrick> = ArrayList()
        bricksToPack?.forEach { brick ->
            if (brick is ScriptBrick) {
                if (brick is UserDefinedReceiverBrick) {
                    val userDefinedBrick = brick.userDefinedBrick
                    userDefinedBrickListToPack.add(userDefinedBrick.clone() as UserDefinedBrick)
                }
                val scriptToPack = brick.getScript()
                scriptsToPack.add(scriptToPack.clone())
            }
            if (brick is UserDefinedBrick) {
                val userDefinedScript = projectManager.currentSprite.getUserDefinedScript(brick.userDefinedBrickID)

                if (!checkIfUserDefinedBrickDefinitionIsInBricksToPack(bricksToPack, brick)) {
                    scriptsToPack.add(userDefinedScript)
                    userDefinedBrickListToPack.add(brick.clone() as UserDefinedBrick)
                    checkForUserDataOfScript(projectManager.currentSprite, groupName, userDefinedScript)
                }
            }
            checkForUserData(projectManager.currentSprite, groupName, brick)
        }

        backpackListManager.addUserDefinedBrickToBackPack(groupName, userDefinedBrickListToPack)
        backpackListManager.addScriptToBackPack(groupName, scriptsToPack)
        backpackListManager.saveBackpack()
    }

    private fun checkForUserDataOfScript(sprite: Sprite, groupName: String?, script: Script) {
        val scriptBricks = ArrayList<Brick>()
        script.addToFlatList(scriptBricks)
        scriptBricks.forEach { brick -> checkForUserData(sprite, groupName, brick) }
    }

    private fun checkForUserData(sprite: Sprite, groupName: String?, brick: Brick) {
        for (userVariable in getUserVariables(sprite, brick)) {
            createInitialHashmap(groupName, backpackListManager.backpack.backpackedUserVariables)
            when {
                projectManager.currentProject.userVariables.contains(userVariable) -> addUserDataToBackpack(groupName, userVariable, GLOBAL_USER_VARIABLE)
                sprite.userVariables.contains(userVariable) -> addUserDataToBackpack(groupName, userVariable, LOCAL_USER_VARIABLE)
                projectManager.currentProject.multiplayerVariables.contains(userVariable) -> addUserDataToBackpack(groupName, userVariable, MULTIPLAYER_USER_VARIABLE)
            }
        }

        for (userList in getUserLists(sprite, brick)) {
            createInitialHashmap(groupName, backpackListManager.backpack.backpackedUserLists)
            when {
                projectManager.currentProject.userLists.contains(userList) -> addUserDataToBackpack(groupName, userList, GLOBAL_USER_VARIABLE)
                sprite.userLists.contains(userList) -> addUserDataToBackpack(groupName, userList, LOCAL_USER_VARIABLE)
            }
        }
    }

    private fun getUserDataNamesForBrick(brick: Brick, type: ElementType): List<String> {
        val userDataNameList = ArrayList<String>()

        when {
            brick is UserVariableBrickInterface && type == USER_VARIABLE -> userDataNameList.add(brick.userVariable.name)
            brick is UserListBrick && type == USER_LIST -> userDataNameList.add(brick.userList.name)
            brick is FormulaBrick ->
                for (formula in brick.formulas) {
                    userDataNameList.addAll(formula.formulaTree.getUserDataRecursive(type))
                }
        }
        return userDataNameList
    }

    private fun getUserVariables(sprite: Sprite, brick: Brick): List<UserVariable> {
        val userVariableList = ArrayList<UserVariable>()

        if (brick is FormulaBrick && formulaBrickContainsUserData(brick, USER_VARIABLE)) {
            val userVariableNameList = getUserDataNamesForBrick(brick, USER_VARIABLE)
            userVariableList.addAll(getUserDataFromNames(userVariableNameList, projectManager.currentProject.userVariables))
            userVariableList.addAll(getUserDataFromNames(userVariableNameList, projectManager.currentProject.multiplayerVariables))
            userVariableList.addAll(getUserDataFromNames(userVariableNameList, sprite.userVariables))
        } else if (brick is UserVariableBrickInterface) {
            userVariableList.add(brick.userVariable)
        }

        if (brick is UserDataBrick) {
            userVariableList.addAll(brick.userDataMap.values.filterIsInstance<UserVariable>())
        }

        return userVariableList
    }

    private fun getUserLists(sprite: Sprite, brick: Brick): List<UserList> {
        val userListList = ArrayList<UserList>()

        if (brick is FormulaBrick && formulaBrickContainsUserData(brick, USER_LIST)) {
            val userListNameList = getUserDataNamesForBrick(brick, USER_LIST)
            userListList.addAll(getUserDataFromNames(userListNameList, projectManager.currentProject.userLists))
            userListList.addAll(getUserDataFromNames(userListNameList, sprite.userLists))
        } else if (brick is UserListBrick) {
            userListList.add(brick.userList)
        }

        if (brick is UserDataBrick) {
            userListList.addAll(brick.userDataMap.values.filterIsInstance<UserList>())
        }

        return userListList
    }

    private fun <T> getUserDataFromNames(nameList: List<String>, userDataList: List<T>): List<T> {
        val userData = ArrayList<T>()
        for (variable in userDataList) {
            for (name in nameList) {
                if (variable is UserVariable && variable.name == name) {
                    userData.add(variable)
                } else if (variable is UserList && variable.name == name) {
                    userData.add(variable)
                }
            }
        }
        return userData
    }

    private fun formulaBrickContainsUserData(brick: Brick, type: ElementType): Boolean {
        val formulaBrick = brick as FormulaBrick
        for (formula in formulaBrick.formulas) {
            if (formula.formulaTree.containsElement(type)) {
                return true
            }
        }
        return false
    }

    private fun createInitialHashmap(groupName: String?, map: HashMap<String?, HashMap<String, Int>>?) {
        if (map?.containsKey(groupName) == false) {
            map[groupName] = HashMap()
        }
    }

    private fun <T> addUserDataToBackpack(groupName: String?, userData: T, type: Int) {
        var map: HashMap<String, Int>? = HashMap()
        var name = String()

        if (userData is UserVariable) {
            map = backpackListManager.backpack.backpackedUserVariables[groupName]
            name = userData.name
        } else if (userData is UserList) {
            map = backpackListManager.backpack.backpackedUserLists[groupName]
            name = userData.name
        }

        if (!isUserDataAlreadyInScript(name, map, type)) {
            map?.set(name, type)
        }
    }

    private fun isUserDataAlreadyInScript(userDataName: String, map: HashMap<String, Int>?, variableType: Int): Boolean = map?.get(userDataName) == variableType

    private fun checkIfUserDefinedBrickDefinitionIsInBricksToPack(bricksToPack: List<Brick>?, userDefinedBrick: UserDefinedBrick): Boolean {
        bricksToPack?.forEach { brick ->
            if (brick is UserDefinedReceiverBrick && brick.userDefinedBrick.userDefinedBrickID == userDefinedBrick.userDefinedBrickID) {
                return true
            }
        }
        return false
    }

    @Throws(IOException::class, CloneNotSupportedException::class)
    fun packForSprite(sourceSprite: Sprite, scriptToPack: Script, destinationSprite: Sprite) {
        val script = scriptToPack.clone()
        val scriptFlatBrickList: List<Brick> = ArrayList()
        script.addToFlatList(scriptFlatBrickList)

        for (brick in scriptFlatBrickList) {
            when (brick) {
                is SetLookBrick ->
                    brick.look = brick.look?.let { look ->
                        lookController.packForSprite(look, destinationSprite)
                    }

                is WhenBackgroundChangesBrick ->
                    brick.look = brick.look?.let { look ->
                        lookController.packForSprite(look, destinationSprite)
                    }

                is PlaySoundBrick ->
                    brick.sound = brick.sound?.let { sound ->
                        soundController.packForSprite(sound, destinationSprite)
                    }

                is PlaySoundAndWaitBrick ->
                    brick.sound = brick.sound?.let { sound ->
                        soundController.packForSprite(sound, destinationSprite)
                    }
            }
            checkForUserData(sourceSprite, destinationSprite.name, brick)
        }
        destinationSprite.scriptList.add(script)
    }

    @Throws(CloneNotSupportedException::class)
    fun unpack(scriptName: String, scriptToUnpack: Script, destinationSprite: Sprite) {
        val script = scriptToUnpack.clone()
        copyBroadcastMessages(script.scriptBrick)
        for (brick in script.brickList) {
            if (projectManager.currentProject.isCastProject &&
                CastManager.unsupportedBricks.contains(brick.javaClass)
            ) {
                Log.e(TAG, "CANNOT insert bricks into ChromeCast project")
                return
            }
            unpackUserVariable(projectManager.currentSprite, scriptName, brick)
            unpackUserList(projectManager.currentSprite, scriptName, brick)
            copyBroadcastMessages(brick)
        }
        unpackUserDataBricks(projectManager.currentSprite, scriptName, script)
        destinationSprite.scriptList.add(script)
        renamedUserVariables.clear()
        renamedUserLists.clear()
    }

    private fun unpackUserVariable(sprite: Sprite, scriptName: String, brick: Brick) {
        for (userVariableName in getUserDataNamesForBrick(brick, USER_VARIABLE)) {
            val destinationList = getUserVariableDestination(sprite, scriptName, userVariableName)
            addUserVariableToBrick(sprite, userVariableName, destinationList, brick)
        }
    }

    private fun unpackUserList(sprite: Sprite, scriptName: String, brick: Brick) {
        for (userListName in getUserDataNamesForBrick(brick, USER_LIST)) {
            val destinationList = getUserListDestination(sprite, scriptName, userListName)
            addUserListToBrick(sprite, userListName, destinationList, brick)
        }
    }

    private fun getUserVariableDestination(sprite: Sprite, groupName: String, name: String): MutableList<UserVariable> =
        when (backpackListManager.backpack.backpackedUserVariables[groupName]?.get(name)) {
            LOCAL_USER_VARIABLE -> sprite.userVariables
            MULTIPLAYER_USER_VARIABLE -> projectManager.currentProject.multiplayerVariables
            else -> projectManager.currentProject.userVariables
        }

    private fun getUserListDestination(sprite: Sprite, groupName: String, name: String): MutableList<UserList> =
        if (backpackListManager.backpack.backpackedUserLists[groupName]?.get(name) == GLOBAL_USER_VARIABLE) {
            projectManager.currentProject.userLists
        } else {
            sprite.userLists
        }

    private fun unpackUserDataBricks(sprite: Sprite, groupName: String, script: Script) {
        val flatBrickList = ArrayList<Brick>()
        script.addToFlatList(flatBrickList)
        val userDataBricks = flatBrickList.filterIsInstance<UserDataBrick>()
        val reservedNames = userDataBricks
            .flatMap { brick -> brick.userDataMap.values.mapNotNull { userData -> userData?.name } }
            .distinct()
        userDataBricks.forEach { brick ->
            val selectedNames = brick.userDataMap.mapValues { entry -> entry.value?.name }
            for ((brickData, name) in selectedNames) {
                name ?: continue
                brick.userDataMap[brickData] = if (BrickData.isUserList(brickData)) {
                    findOrCreateUserList(sprite, groupName, name, reservedNames)
                } else {
                    findOrCreateUserVariable(sprite, groupName, name, reservedNames)
                }
            }
        }
    }

    private fun findOrCreateUserVariable(
        sprite: Sprite,
        groupName: String,
        name: String,
        reservedNames: List<String>
    ): UserVariable {
        val currentName = renamedUserVariables[name] ?: name
        val hasStoredScope = backpackListManager.backpack.backpackedUserVariables[groupName]?.containsKey(name) == true
        if (!hasStoredScope) {
            val existingVariable = sequenceOf(
                sprite.userVariables,
                projectManager.currentProject.userVariables,
                projectManager.currentProject.multiplayerVariables
            ).flatten().find { variable -> variable.name == currentName }
            existingVariable?.let { return it }
        }
        val destinationList = getUserVariableDestination(sprite, groupName, name)
        return destinationList.find { variable -> variable.name == currentName }
            ?: createUserVariable(sprite, name, destinationList, reservedNames)
    }

    private fun findOrCreateUserList(
        sprite: Sprite,
        groupName: String,
        name: String,
        reservedNames: List<String>
    ): UserList {
        val currentName = renamedUserLists[name] ?: name
        val hasStoredScope = backpackListManager.backpack.backpackedUserLists[groupName]?.containsKey(name) == true
        if (!hasStoredScope) {
            val existingList = sequenceOf(sprite.userLists, projectManager.currentProject.userLists)
                .flatten()
                .find { list -> list.name == currentName }
            existingList?.let { return it }
        }
        val destinationList = getUserListDestination(sprite, groupName, name)
        return destinationList.find { list -> list.name == currentName }
            ?: createUserList(sprite, name, destinationList, reservedNames)
    }

    private fun createUserVariable(
        sprite: Sprite,
        name: String,
        destinationList: MutableList<UserVariable>,
        reservedNames: List<String> = emptyList()
    ): UserVariable {
        val takenNames = getAllUserDataNames(sprite) + reservedNames.filter { reservedName -> reservedName != name }
        val newName = UniqueNameProvider().getUniqueName(name, takenNames)
        if (newName != name) {
            renamedUserVariables[name] = newName
        }
        val newUserVariable = UserVariable(newName)
        destinationList.add(newUserVariable)
        return newUserVariable
    }

    private fun createUserList(
        sprite: Sprite,
        name: String,
        destinationList: MutableList<UserList>,
        reservedNames: List<String> = emptyList()
    ): UserList {
        val takenNames = getAllUserDataNames(sprite) + reservedNames.filter { reservedName -> reservedName != name }
        val newName = UniqueNameProvider().getUniqueName(name, takenNames)
        if (newName != name) {
            renamedUserLists[name] = newName
        }
        val newUserList = UserList(newName)
        destinationList.add(newUserList)
        return newUserList
    }

    private fun addUserVariableToBrick(sprite: Sprite, name: String, destinationList: MutableList<UserVariable>, brick: Brick) {
        if (renamedUserVariables.containsKey(name)) {
            if (brick is UserVariableBrickInterface) {
                brick.userVariable = destinationList.find { userVariable ->
                    userVariable.name == renamedUserVariables[name]
                }
            }

            updateFormula(brick, name, renamedUserVariables[name], USER_VARIABLE)
        } else if (!destinationList.any { variable -> variable.name == name }) {
            val newUserVariable = createUserVariable(sprite, name, destinationList)
            if (brick is UserVariableBrickInterface) {
                brick.userVariable = newUserVariable
            }

            updateFormula(brick, name, newUserVariable.name, USER_VARIABLE)
        }
    }

    private fun addUserListToBrick(sprite: Sprite, name: String, destinationList: MutableList<UserList>, brick: Brick) {
        if (renamedUserLists.containsKey(name)) {
            if (brick is UserListBrick) {
                brick.userList = destinationList.find { userList ->
                    userList.name == renamedUserLists[name]
                }
            }
            updateFormula(brick, name, renamedUserLists[name], USER_LIST)
        } else if (!destinationList.any { list -> list.name == name }) {
            val newUserList = createUserList(sprite, name, destinationList)
            if (brick is UserListBrick) {
                brick.userList = newUserList
            }

            updateFormula(brick, name, newUserList.name, USER_LIST)
        }
    }

    private fun updateFormula(brick: Brick, name: String, newName: String?, type: ElementType) {
        if (brick is FormulaBrick) {
            brick.formulas.forEach { formula ->
                formula.formulaTree.root.updateElementByName(name, newName, type)
            }
        }
    }

    private fun getAllUserDataNames(sprite: Sprite): List<String> {
        val userDataNameList: ArrayList<String> = ArrayList()

        userDataNameList.addAll(getUserVariableNames(sprite))
        userDataNameList.addAll(getUserListNames(sprite))

        return userDataNameList
    }

    private fun getUserVariableNames(sprite: Sprite): List<String> {
        val variableNameList: ArrayList<String> = ArrayList()

        for (variable in projectManager.currentProject.userVariables) {
            variableNameList.add(variable.name)
        }

        for (variable in sprite.userVariables) {
            variableNameList.add(variable.name)
        }

        for (variable in projectManager.currentProject.multiplayerVariables) {
            variableNameList.add(variable.name)
        }

        return variableNameList
    }

    private fun getUserListNames(sprite: Sprite): List<String> {
        val listNameList: ArrayList<String> = ArrayList()

        for (list in projectManager.currentProject.userLists) {
            listNameList.add(list.name)
        }

        for (list in sprite.userLists) {
            listNameList.add(list.name)
        }

        return listNameList
    }

    private fun copyBroadcastMessages(brick: Brick): Boolean {
        if (brick is BroadcastMessageBrick) {
            val broadcastMessage = brick.broadcastMessage
            return projectManager.currentProject.broadcastMessageContainer.addBroadcastMessage(
                broadcastMessage
            )
        }
        return false
    }

    @Throws(IOException::class, CloneNotSupportedException::class)
    fun unpackForSprite(
        spriteName: String,
        scriptToUnpack: Script,
        destinationScene: Scene?,
        destinationSprite: Sprite
    ) {
        val script = scriptToUnpack.clone()
        for (brick in script.brickList) {
            when {
                projectManager.currentProject.isCastProject && CastManager.unsupportedBricks.contains(
                    brick.javaClass
                ) -> {
                    Log.e(TAG, "CANNOT insert bricks into ChromeCast project")
                    return
                }
                brick is SetLookBrick && brick.look != null ->
                    brick.look = lookController.unpackForSprite(
                        brick.look,
                        destinationScene,
                        destinationSprite
                    )

                brick is WhenBackgroundChangesBrick && brick.look != null ->
                    brick.look = lookController.unpackForSprite(
                        brick.look,
                        destinationScene,
                        destinationSprite
                    )

                brick is PlaySoundBrick && brick.sound != null ->
                    brick.sound = soundController.unpackForSprite(
                        brick.sound,
                        destinationScene,
                        destinationSprite
                    )

                brick is PlaySoundAndWaitBrick && brick.sound != null ->
                    brick.sound = soundController.unpackForSprite(
                        brick.sound,
                        destinationScene,
                        destinationSprite
                    )
            }
            unpackUserVariable(destinationSprite, spriteName, brick)
            unpackUserList(destinationSprite, spriteName, brick)
        }
        unpackUserDataBricks(destinationSprite, spriteName, script)
        destinationSprite.scriptList.add(script)
        renamedUserVariables.clear()
        renamedUserLists.clear()
    }

    private fun updateUserData(
        brick: UserDataBrick,
        destinationProject: Project?,
        destinationSprite: Sprite?
    ) {
        val scope = destinationSprite?.let { sprite -> Scope(destinationProject, sprite, null) }
        for (entry in brick.userDataMap.entries) {
            val selectedName = entry.value?.name ?: continue
            val updatedUserData: UserData<*>? = if (BrickData.isUserList(entry.key)) {
                UserDataWrapper.getUserList(selectedName, scope)
            } else {
                UserDataWrapper.getUserVariable(selectedName, scope)
            }
            entry.setValue(updatedUserData)
        }
    }

    private fun updateUserList(
        brick: UserListBrick,
        destinationProject: Project?,
        destinationSprite: Sprite?
    ) {
        val previousUserList = brick.userList
        val scope = destinationSprite?.let { sprite -> Scope(destinationProject, sprite, null) }
        val updatedUserList = UserDataWrapper.getUserList(previousUserList?.name, scope)
        brick.userList = updatedUserList
    }

    private fun updateUserVariable(
        brick: UserVariableBrickInterface,
        destinationProject: Project?,
        destinationSprite: Sprite?
    ) {
        val previousUserVar = brick.userVariable
        val scope = destinationSprite?.let { sprite -> Scope(destinationProject, sprite, null) }
        val updatedUserVar =
            UserDataWrapper.getUserVariable(previousUserVar?.name, scope)
        brick.userVariable = updatedUserVar
    }
}
