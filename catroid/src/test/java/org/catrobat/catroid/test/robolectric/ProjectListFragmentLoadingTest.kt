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
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.catrobat.catroid.common.FlavoredConstants
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.test.utils.Reflection
import org.catrobat.catroid.ui.recyclerview.fragment.ProjectListFragment
import org.catrobat.catroid.ui.recyclerview.fragment.RecyclerViewFragment
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

/**
 * The project list reads its projects in the background. By the time they are loaded, its view can be
 * destroyed or replaced by a new one, for example because the device was rotated.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.P])
class ProjectListFragmentLoadingTest {

    private val projectDirectory = File(FlavoredConstants.DEFAULT_ROOT_DIRECTORY, PROJECT_NAME)
    private val heldBackResults = HeldBackDispatcher()
    private val fragment = ProjectListFragment(heldBackResults)
    private lateinit var controller: ActivityController<ListActivity>

    @Before
    fun setUp() {
        projectDirectory.mkdirs()
        val project = Project(ApplicationProvider.getApplicationContext(), PROJECT_NAME)
        project.directory = projectDirectory
        assertTrue(XstreamSerializer.getInstance().saveProject(project))

        controller = Robolectric.buildActivity(ListActivity::class.java).setup()
        controller.get().supportFragmentManager.beginTransaction()
            .add(android.R.id.content, fragment)
            .commitNow()
    }

    @After
    fun tearDown() {
        try {
            if (::controller.isInitialized) {
                controller.pause().stop().destroy()
            }
        } finally {
            assertTrue("The project is still in use", projectDirectory.deleteRecursively())
        }
    }

    @Test
    fun projectsThatLoadWhileTheListIsOpenAreShown() {
        val results = heldBackResults.take(LOADS_WHEN_OPENED)
        assertNull(adapterOfFragment())

        results.forEach(Runnable::run)

        assertNotNull(adapterOfFragment())
    }

    @Test
    fun projectsThatLoadAfterTheActivityWasRecreatedDoNotReachTheOldList() {
        val results = heldBackResults.take(LOADS_WHEN_OPENED)

        controller.recreate()
        controller.get().showProjectsOfRestoredList()
        results.forEach(Runnable::run)

        assertNull(adapterOfFragment())
    }

    @Test
    fun projectsThatWereLoadedForAReplacedViewDoNotReachTheNewView() {
        val resultsForTheOldView = heldBackResults.take(LOADS_WHEN_OPENED)
        val fragmentManager = controller.get().supportFragmentManager
        fragmentManager.beginTransaction().detach(fragment).commitNow()
        fragmentManager.beginTransaction().attach(fragment).commitNow()

        resultsForTheOldView.forEach(Runnable::run)
        assertNull(adapterOfFragment())

        heldBackResults.take(LOADS_WHEN_OPENED).forEach(Runnable::run)
        assertNotNull(adapterOfFragment())
    }

    private fun adapterOfFragment(): Any? =
        Reflection.getPrivateField(RecyclerViewFragment::class.java, fragment, "adapter")

    /** Holds back the projects of a list that it restores, too, so that no load outlives its test. */
    class ListActivity : AppCompatActivity() {
        private val restoredResults = HeldBackDispatcher()

        override fun onCreate(savedInstanceState: Bundle?) {
            supportFragmentManager.fragmentFactory = object : FragmentFactory() {
                override fun instantiate(classLoader: ClassLoader, className: String): Fragment =
                    if (className == ProjectListFragment::class.java.name) {
                        ProjectListFragment(restoredResults)
                    } else {
                        super.instantiate(classLoader, className)
                    }
            }
            super.onCreate(savedInstanceState)
        }

        fun showProjectsOfRestoredList() =
            restoredResults.take(LOADS_WHEN_OPENED).forEach(Runnable::run)
    }

    /** Stands in for the main thread and keeps the loaded projects back until a test delivers them. */
    private class HeldBackDispatcher : CoroutineDispatcher() {
        private val blocks = LinkedBlockingQueue<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) = blocks.put(block)

        fun take(count: Int): List<Runnable> = List(count) {
            checkNotNull(blocks.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "the projects have not loaded" }
        }
    }

    private companion object {
        const val PROJECT_NAME = "ProjectListFragmentLoadingTest"
        const val LOADS_WHEN_OPENED = 2 // one creates the adapter, and onResume() starts another one
        const val TIMEOUT_SECONDS = 30L
    }
}
