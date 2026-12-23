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

package org.catrobat.catroid.test.content.actions

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.common.Constants.DEVICE_LIST_JSON_FILE_NAME
import org.catrobat.catroid.common.Constants.DEVICE_VARIABLE_JSON_FILE_NAME
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.actions.AsynchronousAction
import org.catrobat.catroid.content.actions.ReadListFromDeviceAction
import org.catrobat.catroid.content.actions.ReadVariableFromDeviceAction
import org.catrobat.catroid.formulaeditor.UserList
import org.catrobat.catroid.formulaeditor.UserVariable
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class ReadUserDataFromDeviceActionTest {
    @get:Rule
    val projectDirectory = TemporaryFolder()

    private val firstReadStarted = CountDownLatch(1)
    private val secondReadStarted = CountDownLatch(1)
    private val finishFirstRead = CountDownLatch(1)
    private val startedActions = mutableListOf<AsynchronousAction>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val project = mock(Project::class.java)
        `when`(project.directory).thenReturn(projectDirectory.root)
        val projectManager = mock(ProjectManager::class.java)
        `when`(projectManager.currentProject).thenReturn(project)
        startKoin { modules(module { single { projectManager } }) }
    }

    @After
    fun tearDown() {
        finishFirstRead.countDown()
        val unfinishedReads = startedActions.count { !waitUntilFinished(it) }
        // Restore global state even after a hanging read, so that later tests are not affected.
        stopKoin()
        Dispatchers.resetMain()
        assertEquals("Reads still running after $TIMEOUT_SECONDS seconds", 0, unfinishedReads)
    }

    @Test
    fun testVariableReadsDoNotOverlap() {
        // Without a device file, reading resets the variable.
        val variable = object : UserVariable("variable") {
            override fun reset() = onRead()
        }
        assertReadsDoNotOverlap { ReadVariableFromDeviceAction().apply { userVariable = variable } }
    }

    @Test
    fun testListReadsDoNotOverlap() {
        val list = object : UserList("list") {
            override fun reset() = onRead()
        }
        assertReadsDoNotOverlap { ReadListFromDeviceAction().apply { userList = list } }
    }

    @Test
    fun testVariableReadFinishesWhenFileIsCorrupted() {
        val variable = UserVariable("variable", "old")
        listOf("{", "{\"not a UUID\": 1}").forEach { content ->
            writeDeviceFile(DEVICE_VARIABLE_JSON_FILE_NAME, content)
            val action = ReadVariableFromDeviceAction().apply { userVariable = variable }
            start(action)
            assertTrue(content, waitUntilFinished(action))
            assertEquals("old", variable.value)
        }
    }

    @Test
    fun testListReadFinishesWhenFileIsCorrupted() {
        val list = UserList("list", listOf("old"))
        listOf("{", "{\"not a UUID\": []}", "{\"${list.deviceKey}\": 1}").forEach { content ->
            writeDeviceFile(DEVICE_LIST_JSON_FILE_NAME, content)
            val action = ReadListFromDeviceAction().apply { userList = list }
            start(action)
            assertTrue(content, waitUntilFinished(action))
            assertEquals(listOf<Any>("old"), list.value)
        }
    }

    private fun writeDeviceFile(name: String, content: String) =
        File(projectDirectory.root, name).writeText(content)

    private fun start(action: AsynchronousAction) {
        startedActions.add(action)
        action.act(1f)
    }

    private fun waitUntilFinished(action: AsynchronousAction): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS)
        while (!action.isFinished() && System.nanoTime() < deadline) {
            Thread.sleep(POLL_MILLISECONDS)
        }
        return action.isFinished()
    }

    private fun onRead() {
        if (firstReadStarted.count > 0) {
            firstReadStarted.countDown()
            finishFirstRead.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } else {
            secondReadStarted.countDown()
        }
    }

    private fun assertReadsDoNotOverlap(createAction: () -> AsynchronousAction) {
        start(createAction())
        assertTrue(firstReadStarted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))

        start(createAction())
        assertFalse(secondReadStarted.await(OVERLAP_MILLISECONDS, TimeUnit.MILLISECONDS))

        finishFirstRead.countDown()
        assertTrue(secondReadStarted.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
    }

    companion object {
        private const val TIMEOUT_SECONDS = 10L
        private const val POLL_MILLISECONDS = 10L
        private const val OVERLAP_MILLISECONDS = 500L
    }
}
