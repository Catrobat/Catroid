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

package org.catrobat.catroid.sync

import android.app.Application
import android.os.Build
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.catrobat.catroid.db.AppDatabase
import org.catrobat.catroid.db.FeaturedProjectDao
import org.catrobat.catroid.db.ProjectsCategoryDao
import org.catrobat.catroid.ui.recyclerview.repository.LocalHashVersionRepository
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], application = Application::class)
class CommunitySyncSchedulerTest {
    private val work = mockk<WorkManager>(relaxed = true)
    private val database = mockk<AppDatabase>()
    private val featured = mockk<FeaturedProjectDao>()
    private val categories = mockk<ProjectsCategoryDao>()
    private val cache = mockk<LocalHashVersionRepository>()
    private val scheduler = CommunitySyncScheduler(work, database, cache)

    @Before
    fun setUp() {
        every { database.featuredProjectDao() } returns featured
        every { database.projectCategoryDao() } returns categories
        every { featured.hasFeaturedProjects() } returns true
        every { categories.hasProjectCategories() } returns true
        every { cache.lastFeaturedProjectsSync() } returns System.currentTimeMillis()
        every { cache.lastCategoriesSync() } returns System.currentTimeMillis()
        every { cache.categoriesLanguage() } returns Locale.getDefault().language
    }

    @Test
    fun repeatedMenuCreationWithFreshDataRegistersEachScheduleOnlyOnce() {
        confirmVerified(work)

        scheduler.onMenuShown()
        scheduler.onMenuShown()

        verifyDailySchedules()
        confirmVerified(work)
    }

    @Test
    fun firstLaunchRequestsBothFeedsWithoutReplacingPeriodicJobs() {
        every { cache.lastFeaturedProjectsSync() } returns 0L
        every { cache.lastCategoriesSync() } returns 0L
        every { cache.categoriesLanguage() } returns null

        scheduler.onMenuShown()

        verifyDailySchedules()
        verifyRefresh("featured_projects_work_refresh", FeaturedProjectSyncWorker::class.java)
        verifyRefresh("projects_categories_work_refresh", ProjectsCategoriesSyncWorker::class.java)
        confirmVerified(work)
    }

    @Test
    fun missingRowsOverrideARecentSuccessfulSync() {
        every { featured.hasFeaturedProjects() } returns false

        scheduler.onMenuShown()

        verifyDailySchedules()
        verifyRefresh("featured_projects_work_refresh", FeaturedProjectSyncWorker::class.java)
        confirmVerified(work)
    }

    @Test
    fun staleDataRefreshesOnlyTheAffectedFeed() {
        val yesterday = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        every { cache.lastCategoriesSync() } returns yesterday

        scheduler.onMenuShown()

        verifyDailySchedules()
        verifyRefresh("projects_categories_work_refresh", ProjectsCategoriesSyncWorker::class.java)
        confirmVerified(work)
    }

    @Test
    fun languageChangeRefreshesCategoriesWithoutResettingTheSchedules() {
        scheduler.onMenuShown()
        every { cache.categoriesLanguage() } returns "previous-language"

        scheduler.onMenuShown()

        verifyDailySchedules()
        verifyRefresh("projects_categories_work_refresh", ProjectsCategoriesSyncWorker::class.java)
        confirmVerified(work)
    }

    private fun verifyDailySchedules() {
        verify(exactly = 1) {
            work.enqueueUniquePeriodicWork(
                "featured_projects_work",
                ExistingPeriodicWorkPolicy.KEEP,
                match { FeaturedProjectSyncWorker::class.java.name in it.tags }
            )
            work.enqueueUniquePeriodicWork(
                "projects_categories_work",
                ExistingPeriodicWorkPolicy.KEEP,
                match { ProjectsCategoriesSyncWorker::class.java.name in it.tags }
            )
        }
    }

    private fun verifyRefresh(name: String, worker: Class<*>) {
        verify(exactly = 1) {
            work.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, match<OneTimeWorkRequest> { worker.name in it.tags })
        }
    }
}
