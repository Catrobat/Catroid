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

package org.catrobat.catroid.content.actions

import android.util.Log
import com.google.gson.JsonParseException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.io.DeviceVariableAccessor
import org.koin.java.KoinJavaComponent.inject

class ReadVariableFromDeviceAction : AsynchronousAction() {
    var userVariable: UserVariable? = null

    @Volatile
    private var readActionFinished = false
    private val projectManager: ProjectManager by inject(ProjectManager::class.java)
    private val readScope = CoroutineScope(readDispatcher)

    override fun act(delta: Float): Boolean {
        if (userVariable == null) {
            return true
        }
        return super.act(delta)
    }

    override fun initialize() {
        readActionFinished = false
        userVariable?.let { executeReadTask(it) }
    }

    override fun isFinished(): Boolean = readActionFinished

    private fun executeReadTask(variable: UserVariable) {
        readScope.launch {
            try {
                DeviceVariableAccessor(projectManager.currentProject.directory).readUserData(variable)
            } catch (exception: JsonParseException) {
                Log.e(TAG, "Could not read variable ${variable.name} from the device", exception)
            }

            withContext(Dispatchers.Main) {
                readActionFinished = true
            }
        }
    }

    companion object {
        private val TAG = ReadVariableFromDeviceAction::class.java.simpleName

        // One read at a time and in order, so that an older read never overwrites a newer value.
        private val readDispatcher = Dispatchers.IO.limitedParallelism(1)
    }
}
