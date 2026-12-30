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
import androidx.room.Room
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.ResponseBody
import org.catrobat.catroid.db.AppDatabase
import org.catrobat.catroid.retrofit.WebService
import org.catrobat.catroid.retrofit.models.CursorPaginatedResponse
import org.catrobat.catroid.retrofit.models.FeaturedProjectApi
import org.catrobat.catroid.retrofit.models.ProjectResponseApi
import org.catrobat.catroid.retrofit.models.ProjectsCategoryApi
import org.catrobat.catroid.retrofit.models.ProjectsCategoryListResponse
import org.catrobat.catroid.retrofit.models.toRoomEntity
import org.catrobat.catroid.ui.recyclerview.repository.LocalHashVersionRepository
import org.catrobat.catroid.utils.toProjectCategoryWithResponsesList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import retrofit2.Response
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P], application = Application::class)
class CommunityCacheTest {
    private val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val webService = mockk<WebService>()
    private val cache = mockk<LocalHashVersionRepository>(relaxUnitFun = true)
    private val headers = Headers.Builder().add("x-response-hash", "same").build()

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun missingFeaturedRowsAreRestoredEvenWhenTheHashMatches() {
        val project = FeaturedProjectApi("1", "2", name = "Test", author = "Author")
        val response = CursorPaginatedResponse(listOf(project))
        every { webService.getFeaturedProjects().execute() } returns Response.success(response, headers)
        every { cache.getFeaturedProjectsHashVersion() } returns "same"

        assertFalse(database.featuredProjectDao().hasFeaturedProjects())
        DefaultFeaturedProjectSync(webService, database, cache).sync()

        assertTrue(database.featuredProjectDao().hasFeaturedProjects())
        verify { cache.recordFeaturedProjectsSync("same") }
    }

    @Test
    fun unchangedResponseRenewsFreshnessWithoutReplacingCachedProjects() {
        val project = FeaturedProjectApi("1", "2", name = "Test", author = "Author")
        val dao = database.featuredProjectDao()
        dao.insertFeaturedProjects(listOf(project.toRoomEntity()))
        val response = CursorPaginatedResponse<FeaturedProjectApi>(emptyList())
        every { webService.getFeaturedProjects().execute() } returns Response.success(response, headers)
        every { cache.getFeaturedProjectsHashVersion() } returns "same"

        DefaultFeaturedProjectSync(webService, database, cache).sync()

        assertTrue(dao.hasFeaturedProjects())
        verify { cache.recordFeaturedProjectsSync("same") }
    }

    @Test
    fun changingLanguageReplacesCategoryNamesEvenWhenTheHashMatches() {
        val old = ProjectsCategoryApi("popular", "Old", listOf(ProjectResponseApi("1", "Test", "Author")))
        val dao = database.projectCategoryDao()
        dao.insertProjectCategoriesWithResponses(listOf(old).toProjectCategoryWithResponsesList())
        val response = ProjectsCategoryListResponse(listOf(old.copy(name = "Translated")))
        every { webService.getProjectCategories().execute() } returns Response.success(response, headers)
        every { cache.getProjectsCategoriesHashVersion() } returns "same"
        every { cache.categoriesLanguage() } returns "previous-language"

        DefaultProjectsCategoriesSync(webService, database, cache).sync()

        assertTrue(dao.hasProjectCategories())
        val category = runBlocking { dao.getProjectsCategories().first().single().category }
        assertEquals("Translated", category.name)
        verify { cache.recordCategoriesSync("same", Locale.getDefault().language) }
    }

    @Test
    fun aResponseForThePreviousLanguageDoesNotReplaceCategories() {
        val originalLocale = Locale.getDefault()
        val otherLocale = if (originalLocale.language == "en") Locale.GERMAN else Locale.ENGLISH
        every { cache.getProjectsCategoriesHashVersion() } returns "old"
        every { webService.getProjectCategories().execute() } answers {
            Locale.setDefault(otherLocale)
            Response.success(ProjectsCategoryListResponse(emptyList()), headers)
        }

        try {
            DefaultProjectsCategoriesSync(webService, database, cache).sync()
        } finally {
            Locale.setDefault(originalLocale)
        }

        verify(exactly = 0) { cache.recordCategoriesSync(any(), any()) }
    }

    @Test
    fun failedRequestDoesNotMakeStaleDataFresh() {
        every { cache.getProjectsCategoriesHashVersion() } returns "old"
        every { webService.getProjectCategories().execute() } returns
            Response.error(503, ResponseBody.create(null, ""))

        DefaultProjectsCategoriesSync(webService, database, cache).sync()

        verify(exactly = 0) { cache.recordCategoriesSync(any(), any()) }
    }
}
