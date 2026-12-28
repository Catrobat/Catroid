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

package org.catrobat.catroid.test.ui

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.preference.PreferenceManager
import android.view.View
import androidx.core.content.edit
import org.catrobat.catroid.R
import org.catrobat.catroid.common.SharedPreferenceKeys
import org.catrobat.catroid.ui.settingsfragments.SettingsFragment
import org.catrobat.catroid.ui.settingsfragments.initializePreferenceDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], application = Application::class)
class StartupPreferencesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val preferences get() = PreferenceManager.getDefaultSharedPreferences(context)
    private val nxtSensor = SettingsFragment.NXT_SENSORS.first()
    private val ev3Sensor = SettingsFragment.EV3_SENSORS.first()

    @Test
    fun firstLaunchSeedsAllThreePreferenceScreens() {
        initializePreferenceDefaults(context)

        assertTrue(preferences.getBoolean(SettingsFragment.SETTINGS_CRASH_REPORTS, false))
        assertEquals("NO_SENSOR", preferences.getString(nxtSensor, null))
        assertEquals("NO_SENSOR", preferences.getString(ev3Sensor, null))
    }

    @Test
    fun upgradeFillsMissingDefaultsAndKeepsUserValues() {
        // Android's shared defaults flag may already be set by an earlier release.
        PreferenceManager.setDefaultValues(context, R.xml.preferences, true)
        preferences.edit {
            putInt(SharedPreferenceKeys.PREFERENCE_DEFAULTS_VERSION, 0)
            putBoolean(SettingsFragment.SETTINGS_CRASH_REPORTS, false)
            putString(nxtSensor, "TOUCH")
        }

        initializePreferenceDefaults(context)

        assertFalse(preferences.getBoolean(SettingsFragment.SETTINGS_CRASH_REPORTS, true))
        assertEquals("TOUCH", preferences.getString(nxtSensor, null))
        assertEquals("NO_SENSOR", preferences.getString(ev3Sensor, null))
    }

    @Test
    fun warmStartDoesNotInflateTheScreensAgain() {
        initializePreferenceDefaults(context)
        // Re-inflating an XML resource would restore its missing key.
        preferences.edit {
            remove(SettingsFragment.SETTINGS_CRASH_REPORTS)
            remove(nxtSensor)
            remove(ev3Sensor)
        }

        initializePreferenceDefaults(context)

        assertFalse(preferences.contains(SettingsFragment.SETTINGS_CRASH_REPORTS))
        assertFalse(preferences.contains(nxtSensor))
        assertFalse(preferences.contains(ev3Sensor))
    }

    @Test
    fun matchingLocaleDoesNotReconfigureResources() {
        val target = contextWithLocale(Locale.GERMAN)

        SettingsFragment.updateLocale(target, Locale.GERMAN)

        verify(target.resources, never()).updateConfiguration(any(), any())
    }

    @Test
    fun matchingLanguageStillRepairsAnIncorrectLayoutDirection() {
        val target = contextWithLocale(Locale.GERMAN)
        target.resources.configuration.setLayoutDirection(Locale.forLanguageTag("ar"))

        SettingsFragment.updateLocale(target, Locale.GERMAN)

        val updated = ArgumentCaptor.forClass(Configuration::class.java)
        verify(target.resources).updateConfiguration(updated.capture(), any())
        assertEquals(View.LAYOUT_DIRECTION_LTR, updated.value.layoutDirection)
    }

    @Test
    fun changingLanguageUpdatesLocaleAndLayoutDirection() {
        val target = contextWithLocale(Locale.GERMAN)
        val arabic = Locale.forLanguageTag("ar")

        SettingsFragment.updateLocale(target, arabic)

        val updated = ArgumentCaptor.forClass(Configuration::class.java)
        verify(target.resources).updateConfiguration(updated.capture(), any())
        assertEquals(arabic, updated.value.locales[0])
        assertEquals(View.LAYOUT_DIRECTION_RTL, updated.value.layoutDirection)
    }

    private fun contextWithLocale(locale: Locale): Context {
        val target = mock(Context::class.java)
        val resources = mock(Resources::class.java)
        `when`(target.resources).thenReturn(resources)
        `when`(resources.configuration).thenReturn(Configuration().apply { setLocale(locale) })
        return target
    }
}
