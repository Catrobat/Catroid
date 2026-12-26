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
package org.catrobat.catroid.test.robolectric

import android.os.Build
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import org.catrobat.catroid.R
import org.catrobat.catroid.common.Nameable
import org.catrobat.catroid.ui.recyclerview.fragment.RecyclerViewFragment
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Lists such as the project list create their adapter only once their items have loaded in the
 * background, so a user can leave the list while it has no adapter yet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class RecyclerViewFragmentLifecycleTest {

    @Test
    fun leavingAListBeforeItsItemsHaveLoadedDoesNotCrashTheApp() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val fragment = ListStillLoadingFragment()
        controller.get().supportFragmentManager.beginTransaction()
            .add(android.R.id.content, fragment)
            .commitNow()
        assertNull(fragment.adapterOrNull())

        controller.pause().stop().destroy()
    }

    /** A list whose items have not loaded yet: it creates no adapter. */
    class ListStillLoadingFragment : RecyclerViewFragment<Nameable>() {
        fun adapterOrNull() = adapter

        override fun initializeAdapter() = Unit
        override fun packItems(selectedItems: List<Nameable>) = Unit
        override fun isBackpackEmpty() = true
        override fun switchToBackpack() = Unit
        override fun copyItems(selectedItems: List<Nameable>) = Unit
        override fun getDeleteAlertTitleId() = R.plurals.delete_projects
        override fun deleteItems(selectedItems: List<Nameable>) = Unit
        override fun getRenameDialogTitle() = R.string.rename_project
        override fun getRenameDialogHint() = R.string.project_name_label
        override fun onSettingsClick(item: Nameable, view: View) = Unit
    }
}
