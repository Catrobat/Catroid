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

import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import org.catrobat.catroid.content.bricks.Brick.BrickData
import org.catrobat.catroid.content.bricks.UserDataHashMap
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import java.lang.reflect.Type

/**
 * Gson cannot create the interface UserData, and the saved file does not say whether an entry is a
 * list or a variable. The entry's key does.
 */
class UserDataHashMapDeserializer : JsonDeserializer<UserDataHashMap> {

    override fun deserialize(
        json: JsonElement,
        type: Type,
        context: JsonDeserializationContext
    ): UserDataHashMap {
        val userDataMap = UserDataHashMap()
        json.asJsonObject.entrySet().forEach { (key, value) ->
            val brickData = BrickData.valueOf(key)
            val userDataClass =
                if (BrickData.isUserList(brickData)) UserList::class.java else UserVariable::class.java
            userDataMap[brickData] = context.deserialize(value, userDataClass)
        }
        return userDataMap
    }
}
