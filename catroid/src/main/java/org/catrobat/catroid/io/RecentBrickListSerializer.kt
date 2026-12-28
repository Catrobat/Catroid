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
import org.catrobat.catroid.common.RecentBricksHolder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

class RecentBrickListSerializer(private val recentBricksFile: File) {

    private val recentBrickListGson = brickGsonBuilder().create()

    fun saveRecentBricks(recentBricksHolder: RecentBricksHolder): Boolean {
        val json = recentBrickListGson.toJson(recentBricksHolder)
        return try {
            recentBricksFile.writeText(json)
            true
        } catch (e: IOException) {
            Log.e(TAG, "Cannot save the recent bricks.", e)
            false
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun loadRecentBricks(): RecentBricksHolder {
        if (!recentBricksFile.exists()) {
            return RecentBricksHolder()
        }
        return try {
            val holder = recentBricksFile.bufferedReader().use {
                recentBrickListGson.fromJson(it, RecentBricksHolder::class.java)
            }
            holder?.takeIf { it.recentBricks != null } ?: RecentBricksHolder()
        } catch (e: FileNotFoundException) {
            Log.e(TAG, "Cannot open the recent bricks file.", e)
            RecentBricksHolder()
        } catch (e: Exception) {
            Log.e(TAG, "Cannot load the recent bricks file. It is deleted, so that a new one can be created.", e)
            if (!recentBricksFile.delete()) {
                Log.e(TAG, "Cannot delete the recent bricks file.")
            }
            RecentBricksHolder()
        }
    }

    private companion object {
        val TAG: String = RecentBrickListSerializer::class.java.simpleName
    }
}
