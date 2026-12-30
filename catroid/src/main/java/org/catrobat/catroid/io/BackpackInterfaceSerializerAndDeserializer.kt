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

import android.util.Log
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import org.catrobat.catroid.content.bricks.UserDataBrick
import java.lang.reflect.Type

open class BackpackInterfaceSerializerAndDeserializer<T : Any> : JsonSerializer<T>, JsonDeserializer<T> {

    override fun serialize(element: T, interfaceType: Type, context: JsonSerializationContext): JsonElement {
        val elementClass = element.javaClass
        return JsonObject().apply {
            addProperty(TYPE, "${elementClass.`package`?.name}.${elementClass.simpleName}")
            add(PROPERTY, context.serialize(element, elementClass))
        }
    }

    override fun deserialize(json: JsonElement, interfaceType: Type, context: JsonDeserializationContext): T? {
        val jsonObject = json.asJsonObject
        val type = jsonObject.get(TYPE).asString
        val classToDeserialize = try {
            Class.forName(type)
        } catch (e: ClassNotFoundException) {
            Log.e(TAG, "Could not deserialize backpacked element: $type", e)
            return null
        }
        val element: T? = context.deserialize(jsonObject.get(PROPERTY), classToDeserialize)
        if (element is UserDataBrick) {
            addUnselectedUserData(element)
        }
        return element
    }

    /** Gson does not save null, so a list or variable that is not selected is missing in the file. */
    private fun addUnselectedUserData(brick: UserDataBrick) {
        brick.brickDataToTextViewIdMap.keys.forEach { brickData ->
            brick.userDataMap.putIfAbsent(brickData, null)
        }
    }

    private companion object {
        val TAG: String = BackpackInterfaceSerializerAndDeserializer::class.java.simpleName
        const val TYPE = "type"
        const val PROPERTY = "properties"
    }
}
