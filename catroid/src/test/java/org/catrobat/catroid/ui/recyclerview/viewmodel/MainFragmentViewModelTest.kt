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
package org.catrobat.catroid.ui.recyclerview.viewmodel

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Test

class MainFragmentViewModelTest {

    @Test
    fun updateEnqueuesPeriodicSyncWorkWithKeepPolicy() {
        val workManager = mockk<WorkManager>(relaxed = true)
        val capturedNames = mutableListOf<String>()

        val viewModel = MainFragmentViewModel(
            workManager = workManager,
            featuredProjectsRepository = mockk(relaxed = true),
            projectCategoriesRepository = mockk(relaxed = true),
            connectionMonitor = mockk(relaxed = true),
            dispatcherProvider = mockk(relaxed = true)
        )

        viewModel.update()

        verify(exactly = 4) {
            workManager.enqueueUniquePeriodicWork(
                capture(capturedNames),
                ExistingPeriodicWorkPolicy.KEEP,
                any<PeriodicWorkRequest>()
            )
        }
        assertEquals(2, capturedNames.distinct().size)
    }
}