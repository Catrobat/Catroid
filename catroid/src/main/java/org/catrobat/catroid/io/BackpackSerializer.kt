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
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.catrobat.catroid.common.Backpack
import org.catrobat.catroid.content.Script
import java.io.File
import java.io.IOException

class BackpackSerializer(private val backpackFile: File) {

    private val backpackGson = brickGsonBuilder()
        .registerTypeAdapter(Script::class.java, BackpackScriptSerializerAndDeserializer())
        .create()

    fun saveBackpack(backpack: Backpack): Boolean {
        val json = backpackGson.toJson(backpack)
        return try {
            backpackFile.writeText(json)
            true
        } catch (e: IOException) {
            Log.e(TAG, "Cannot save the Backpack.", e)
            false
        }
    }

    fun loadBackpack(): Backpack {
        if (!backpackFile.exists()) {
            return Backpack()
        }
        return loadAllItems() ?: loadReadableItems() ?: Backpack()
    }

    private fun loadAllItems(): Backpack? = readOrNull("the whole Backpack") {
        backpackFile.bufferedReader().use { backpackGson.fromJson(it, Backpack::class.java) } ?: Backpack()
    }

    private fun loadReadableItems(): Backpack? = readOrNull("any part of the Backpack") {
        val json = backpackFile.bufferedReader().use { JsonParser.parseReader(it) }.asJsonObject
        json.entrySet().forEach { (section, items) -> removeUnreadableItems(section, items) }
        backpackGson.fromJson(json, Backpack::class.java)
    }

    private fun removeUnreadableItems(section: String, items: JsonElement) {
        when (items) {
            is JsonArray -> items.removeAll { item ->
                !isReadable(section, JsonArray().apply { add(item) })
            }
            is JsonObject -> items.entrySet().removeAll { (name, item) ->
                !isReadable(section, JsonObject().apply { add(name, item) })
            }
        }
    }

    private fun isReadable(section: String, items: JsonElement): Boolean =
        readOrNull("an item of $section") {
            backpackGson.fromJson(JsonObject().apply { add(section, items) }, Backpack::class.java)
        } != null

    /** Gson fails with many kinds of exceptions, and none of them may cost the user the whole Backpack. */
    @Suppress("TooGenericExceptionCaught")
    private fun <T> readOrNull(description: String, read: () -> T): T? =
        try {
            read()
        } catch (e: Exception) {
            Log.e(TAG, "Cannot load $description.", e)
            null
        }

    private companion object {
        val TAG: String = BackpackSerializer::class.java.simpleName
    }
}
