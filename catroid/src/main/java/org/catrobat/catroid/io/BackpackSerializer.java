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

package org.catrobat.catroid.io;

import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import org.catrobat.catroid.common.Backpack;
import org.catrobat.catroid.content.Script;
import org.catrobat.catroid.content.bricks.Brick;
import org.catrobat.catroid.content.bricks.UserDataHashMap;
import org.catrobat.catroid.userbrick.UserDefinedBrickData;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public final class BackpackSerializer {

	private static final String TAG = BackpackSerializer.class.getSimpleName();
	private final File backpackFile;

	private Gson backpackGson;

	public BackpackSerializer(File backpackFile) {
		this.backpackFile = backpackFile;
		GsonBuilder gsonBuilder = new GsonBuilder().enableComplexMapKeySerialization().setPrettyPrinting();
		gsonBuilder.registerTypeAdapter(Script.class,
				new BackpackScriptSerializerAndDeserializer());
		gsonBuilder.registerTypeAdapter(Brick.class,
				new BackpackInterfaceSerializerAndDeserializer(backpackFile));
		gsonBuilder.registerTypeAdapter(UserDefinedBrickData.class,
				new BackpackInterfaceSerializerAndDeserializer(backpackFile));
		gsonBuilder.registerTypeAdapter(Brick.FormulaField.class,
				new BackpackFormulaFieldSerializerAndDeserializer(backpackFile));
		gsonBuilder.registerTypeAdapter(UserDataHashMap.class, new UserDataHashMapDeserializer());
		gsonBuilder.registerTypeAdapter(new TypeToken<List<Brick>>() { }.getType(), new BrickListDeserializer());
		backpackGson = gsonBuilder.create();
	}

	public boolean saveBackpack(Backpack backpack) {
		FileWriter writer = null;
		String json = backpackGson.toJson(backpack);

		try {
			backpackFile.createNewFile();
			writer = new FileWriter(backpackFile);
			writer.write(json);
			return true;
		} catch (IOException e) {
			Log.e(TAG, Log.getStackTraceString(e));
			return false;
		} finally {
			if (writer != null) {
				try {
					writer.close();
				} catch (IOException e) {
					Log.e(TAG, "Cannot close Buffered Writer", e);
				}
			}
		}
	}

	public Backpack loadBackpack() {
		if (!backpackFile.exists()) {
			return new Backpack();
		}

		try (BufferedReader bufferedReader = new BufferedReader(new FileReader(backpackFile))) {
			Backpack backpack = backpackGson.fromJson(bufferedReader, Backpack.class);
			return backpack == null ? new Backpack() : backpack;
		} catch (Exception e) {
			Log.e(TAG, "Cannot load the whole Backpack. Leaving out what cannot be loaded.", e);
			return loadReadableItems();
		}
	}

	private Backpack loadReadableItems() {
		try (BufferedReader bufferedReader = new BufferedReader(new FileReader(backpackFile))) {
			JsonObject json = JsonParser.parseReader(bufferedReader).getAsJsonObject();
			for (Map.Entry<String, JsonElement> section : json.entrySet()) {
				removeUnreadableItems(section.getKey(), section.getValue());
			}
			return backpackGson.fromJson(json, Backpack.class);
		} catch (Exception e) {
			Log.e(TAG, "Cannot load anything from the Backpack.", e);
			return new Backpack();
		}
	}

	private void removeUnreadableItems(String section, JsonElement items) {
		if (items.isJsonArray()) {
			Iterator<JsonElement> iterator = items.getAsJsonArray().iterator();
			while (iterator.hasNext()) {
				JsonArray singleItem = new JsonArray();
				singleItem.add(iterator.next());
				if (!isReadable(section, singleItem)) {
					iterator.remove();
				}
			}
		} else if (items.isJsonObject()) {
			items.getAsJsonObject().entrySet().removeIf(item -> {
				JsonObject singleItem = new JsonObject();
				singleItem.add(item.getKey(), item.getValue());
				return !isReadable(section, singleItem);
			});
		}
	}

	private boolean isReadable(String section, JsonElement items) {
		JsonObject json = new JsonObject();
		json.add(section, items);
		try {
			backpackGson.fromJson(json, Backpack.class);
			return true;
		} catch (RuntimeException e) {
			Log.e(TAG, "Leaving out an item of " + section, e);
			return false;
		}
	}
}
