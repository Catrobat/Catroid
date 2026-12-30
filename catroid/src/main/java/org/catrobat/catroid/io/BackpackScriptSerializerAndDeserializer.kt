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
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonSerializationContext
import com.google.gson.JsonSerializer
import org.catrobat.catroid.content.Script
import java.lang.reflect.Type

class BackpackScriptSerializerAndDeserializer : JsonSerializer<Script>, JsonDeserializer<Script> {

    override fun serialize(script: Script, scriptType: Type, context: JsonSerializationContext): JsonElement =
        JsonObject().apply {
            addProperty(TYPE, script.javaClass.simpleName)
            add(PROPERTY, context.serialize(script, script.javaClass))
        }

    override fun deserialize(json: JsonElement, scriptType: Type, context: JsonDeserializationContext): Script {
        val jsonObject = json.asJsonObject
        val type = jsonObject.get(TYPE).asString
        val script: Script? = context.deserialize(jsonObject.get(PROPERTY), scriptClass(type))
        if (script?.brickList == null) {
            throw JsonParseException("Script without a brick list: $type")
        }
        return script
    }

    private fun scriptClass(type: String): Class<*> =
        try {
            Class.forName(PACKAGE_NAME + type)
        } catch (_: ClassNotFoundException) {
            physicsScriptClass(type)
        }

    private fun physicsScriptClass(type: String): Class<*> =
        try {
            Class.forName(PACKAGE_NAME_PHYSICS + type)
        } catch (e: ClassNotFoundException) {
            throw JsonParseException("Unknown script type: $type", e)
        }

    private companion object {
        const val PACKAGE_NAME = "org.catrobat.catroid.content."
        const val PACKAGE_NAME_PHYSICS = "org.catrobat.catroid.physics.content.bricks."
        const val TYPE = "scripttype"
        const val PROPERTY = "properties"
    }
}
