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
        val backpack = backpackFile.bufferedReader().use { backpackGson.fromJson(it, Backpack::class.java) } ?: Backpack()
        backpack.takeUnless { hasNullItems(it) }
    }

    /** Gson loads a null without an error, but BackpackListManager goes through these lists and crashes on it. */
    private fun hasNullItems(backpack: Backpack): Boolean {
        val lists: List<List<Any?>?> = with(backpack) {
            listOf(backpackedScenes, backpackedSprites, backpackedLooks, backpackedSounds) + backpackedScripts.values
        }
        return lists.any { it == null || null in it }
    }

    private fun loadReadableItems(): Backpack? = readOrNull("any part of the Backpack") {
        val json = backpackFile.bufferedReader().use { JsonParser.parseReader(it) }
        removeUnreadableItems(json) { backpackGson.fromJson(it, Backpack::class.java) }
        backpackGson.fromJson(json, Backpack::class.java)
    }

    /**
     * Reads every item on its own, so that one that cannot be read does not take the others with it.
     * This goes from the sections down to the scripts of a group.
     */
    private fun removeUnreadableItems(items: JsonElement, read: (JsonElement) -> Unit) {
        when (items) {
            is JsonArray -> items.removeAll { item ->
                !isReadable("a list item", item) { read(JsonArray().apply { add(it) }) }
            }
            is JsonObject -> items.entrySet().removeAll { (name, item) ->
                val readItem = { part: JsonElement -> read(JsonObject().apply { add(name, part) }) }
                val wasEmpty = isEmpty(item)
                removeUnreadableItems(item, readItem)
                val lostEverything = isEmpty(item) && !wasEmpty
                lostEverything || !isReadable(name, item, readItem)
            }
        }
    }

    private fun isEmpty(items: JsonElement): Boolean =
        (items is JsonArray && items.size() == 0) || (items is JsonObject && items.size() == 0)

    private fun isReadable(name: String, item: JsonElement, read: (JsonElement) -> Unit): Boolean =
        !item.isJsonNull && readOrNull(name) { read(item) } != null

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
