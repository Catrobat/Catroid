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

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.UserDataHashMap
import org.catrobat.catroid.userbrick.UserDefinedBrickData

/** What the Backpack and the recently used bricks both need to save bricks and load them again. */
internal fun brickGsonBuilder(): GsonBuilder = GsonBuilder()
    .enableComplexMapKeySerialization()
    .setPrettyPrinting()
    .registerTypeAdapter(Brick::class.java, BackpackInterfaceSerializerAndDeserializer<Brick>())
    .registerTypeAdapter(
        UserDefinedBrickData::class.java,
        BackpackInterfaceSerializerAndDeserializer<UserDefinedBrickData>()
    )
    .registerTypeAdapter(Brick.FormulaField::class.java, BackpackFormulaFieldSerializerAndDeserializer())
    .registerTypeAdapter(UserDataHashMap::class.java, UserDataHashMapDeserializer())
    .registerTypeAdapter(
        object : TypeToken<MutableList<Brick>>() {}.type,
        NonNullListDeserializer(Brick::class.java)
    )
    .registerTypeAdapter(
        object : TypeToken<MutableList<UserDefinedBrickData>>() {}.type,
        NonNullListDeserializer(UserDefinedBrickData::class.java)
    )
