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