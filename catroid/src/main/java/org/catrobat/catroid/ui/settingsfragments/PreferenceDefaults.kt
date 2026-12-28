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
@file:Suppress("DEPRECATION")

package org.catrobat.catroid.ui.settingsfragments

import android.content.Context
import android.preference.PreferenceManager
import androidx.core.content.edit
import org.catrobat.catroid.R
import org.catrobat.catroid.common.SharedPreferenceKeys.PREFERENCE_DEFAULTS_VERSION

// Increment when an upgrade needs to seed new defaults in any of these screens.
private const val DEFAULTS_VERSION = 1

internal fun initializePreferenceDefaults(context: Context) {
    val preferences = PreferenceManager.getDefaultSharedPreferences(context)
    if (preferences.getInt(PREFERENCE_DEFAULTS_VERSION, 0) >= DEFAULTS_VERSION) {
        return
    }

    // Android shares a single "defaults set" flag across all XML resources. Read all three
    // together, keeping existing user values, before marking this version complete.
    PreferenceManager.setDefaultValues(context, R.xml.preferences, true)
    PreferenceManager.setDefaultValues(context, R.xml.nxt_preferences, true)
    PreferenceManager.setDefaultValues(context, R.xml.ev3_preferences, true)
    preferences.edit { putInt(PREFERENCE_DEFAULTS_VERSION, DEFAULTS_VERSION) }
}
