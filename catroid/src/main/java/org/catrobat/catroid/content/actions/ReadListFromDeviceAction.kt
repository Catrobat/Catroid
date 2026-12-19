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
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.io.DeviceListAccessor
import org.koin.java.KoinJavaComponent.inject

class ReadListFromDeviceAction : AsynchronousAction() {
    var userList: UserList? = null

    @Volatile
    private var readActionFinished = false
    private val projectManager: ProjectManager by inject(ProjectManager::class.java)
    private val readScope = CoroutineScope(readDispatcher)

    override fun act(delta: Float): Boolean {
        if (userList == null) {
            return true
        }
        return super.act(delta)
    }

    override fun initialize() {
        readActionFinished = false
        userList?.let { executeReadTask(it) }
    }

    override fun isFinished(): Boolean = readActionFinished

    private fun executeReadTask(list: UserList) {
        readScope.launch {
            try {
                DeviceListAccessor(projectManager.currentProject.directory).readUserData(list)
            } catch (exception: JsonParseException) {
                logCorruptedFile(list, exception)
            } catch (exception: ClassCastException) {
                logCorruptedFile(list, exception)
            }

            withContext(Dispatchers.Main) {
                readActionFinished = true
            }
        }
    }

    private fun logCorruptedFile(list: UserList, exception: RuntimeException) {
        Log.e(TAG, "Could not read list ${list.name} from the device", exception)
    }

    companion object {
        private val TAG = ReadListFromDeviceAction::class.java.simpleName

        // One read at a time and in order, so that an older read never overwrites a newer value.
        private val readDispatcher = Dispatchers.IO.limitedParallelism(1)
    }
}
