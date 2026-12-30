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

import androidx.annotation.WorkerThread
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import org.catrobat.catroid.db.AppDatabase
import org.catrobat.catroid.ui.recyclerview.repository.LocalHashVersionRepository
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One instance per process. WorkManager keeps the existing schedule across process restarts. */
class CommunitySyncScheduler(
    private val workManager: WorkManager,
    private val database: AppDatabase,
    private val cache: LocalHashVersionRepository
) {
    private var registered = false
    private val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .setRequiresStorageNotLow(true)
        .setRequiresBatteryNotLow(true)
        .build()

    @WorkerThread
    @Synchronized
    fun onMenuShown() {
        if (!registered) {
            registerDaily(FEATURED, FeaturedProjectSyncWorker::class.java)
            registerDaily(CATEGORIES, ProjectsCategoriesSyncWorker::class.java)
            registered = true
        }

        val now = System.currentTimeMillis()
        if (isStale(cache.lastFeaturedProjectsSync(), now) || !database.featuredProjectDao().hasFeaturedProjects()) {
            refresh(FEATURED, FeaturedProjectSyncWorker::class.java)
        }
        if (cache.categoriesLanguage() != Locale.getDefault().language ||
            isStale(cache.lastCategoriesSync(), now) || !database.projectCategoryDao().hasProjectCategories()
        ) {
            refresh(CATEGORIES, ProjectsCategoriesSyncWorker::class.java)
        }
    }

    private fun isStale(lastSync: Long, now: Long) = lastSync == 0L || now - lastSync !in 0 until INTERVAL_MS

    private fun registerDaily(name: String, worker: Class<out ListenableWorker>) {
        val request = PeriodicWorkRequest.Builder(worker, INTERVAL_MS, TimeUnit.MILLISECONDS)
            // The one-time refresh below handles an empty cache on first launch.
            .setInitialDelay(INTERVAL_MS, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun refresh(name: String, worker: Class<out ListenableWorker>) {
        val request = OneTimeWorkRequest.Builder(worker)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork("${name}_refresh", ExistingWorkPolicy.KEEP, request)
    }

    private companion object {
        const val FEATURED = "featured_projects_work"
        const val CATEGORIES = "projects_categories_work"
        const val BACKOFF_SECONDS = 20L
        val INTERVAL_MS = TimeUnit.DAYS.toMillis(1)
    }
}
