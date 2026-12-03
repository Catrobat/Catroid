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

package org.catrobat.catroid.test.stage

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.ChangeVariableBrick
import org.catrobat.catroid.content.bricks.ForeverBrick
import org.catrobat.catroid.formulaeditor.Formula
import org.catrobat.catroid.formulaeditor.UserVariable
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageListener
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android can destroy a stage only after the next stage has started, for example when a CLT ran
 * into its timeout or a shortcut restarts a running project. Destroying the old stage must then
 * leave the new stage running.
 */
@RunWith(AndroidJUnit4::class)
class StageDestroyedAfterNextStageTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val startedStages = mutableListOf<StageActivity>()
    private lateinit var counter: UserVariable

    @Before
    fun setUp() {
        val script = StartScript()
        val project = UiTestUtils.createProjectWithCustomScript(PROJECT_NAME, script)
        counter = UserVariable("counter", 0.0)
        project.addUserVariable(counter)
        val forever = ForeverBrick()
        forever.addBrick(ChangeVariableBrick(Formula(1), counter))
        script.addBrick(forever)
    }

    @After
    fun tearDown() {
        // Also a stage that started but never got resumed, so it is not in startedStages.
        (startedStages + stagesIn(*LIVE_STAGES)).distinct().filterNot { isDestroyed(it) }.forEach { stage ->
            instrumentation.runOnMainSync { stage.finish() }
            waitUntil("the stage is destroyed") { isDestroyed(stage) }
        }
        TestUtils.deleteProjects(PROJECT_NAME)
    }

    @Test
    fun destroyingAnOlderStageKeepsTheNewStageRunning() {
        val olderStage = startStage()
        // Started from the older stage, so it runs on top of it instead of bringing its task back.
        val newStage = startStage(launcher = olderStage)
        val newStageListener = newStage.applicationListener as StageListener
        // The new stage must be fully running before the older one is destroyed.
        val counterAtStart = counter.value
        waitUntil("the new stage runs its scripts") { counter.value != counterAtStart }

        instrumentation.runOnMainSync { olderStage.finish() }
        waitUntil("the older stage is destroyed") { isDestroyed(olderStage) }

        val newStageOwnsListener = StageActivity.stageListener === newStageListener
        if (!newStageOwnsListener) {
            // Gives the listener back, so tearDown can close the new stage. Without it, pausing the
            // new stage crashes the test process (unless its render thread already did).
            StageActivity.stageListener = newStageListener
        }
        val counterBefore = counter.value
        val newStageKeepsRunning = becomesTrue { counter.value != counterBefore }

        assertTrue(
            "The new stage must keep its stage listener (kept: $newStageOwnsListener) " +
                "and keep running its scripts (running: $newStageKeepsRunning)",
            newStageOwnsListener && newStageKeepsRunning
        )
    }

    /**
     * Waits until the stage is resumed instead of using startActivitySync(), which also waits for
     * the main thread to go idle and gives up after 45 s while this project's stage runs.
     */
    private fun startStage(launcher: Context = ApplicationProvider.getApplicationContext()): StageActivity {
        val intent = Intent(launcher, StageActivity::class.java)
        if (launcher !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        instrumentation.runOnMainSync { launcher.startActivity(intent) }

        var stage: StageActivity? = null
        waitUntil("the new stage is resumed") {
            stage = stagesIn(Stage.RESUMED).firstOrNull { it !in startedStages }
            stage != null
        }
        return checkNotNull(stage).also { startedStages += it }
    }

    /**
     * Activity.isDestroyed() turns true before onDestroy() runs. Asked on the main thread, it is
     * true only after onDestroy() has finished.
     */
    private fun isDestroyed(stage: StageActivity): Boolean {
        var destroyed = false
        instrumentation.runOnMainSync { destroyed = stage.isDestroyed }
        return destroyed
    }

    private fun stagesIn(vararg lifecycleStages: Stage): List<StageActivity> {
        var stages = emptyList<StageActivity>()
        instrumentation.runOnMainSync {
            val monitor = ActivityLifecycleMonitorRegistry.getInstance()
            stages = lifecycleStages
                .flatMap { monitor.getActivitiesInStage(it) }
                .filterIsInstance<StageActivity>()
                .distinct()
        }
        return stages
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        assertTrue("Timed out waiting until $what", becomesTrue(condition))
    }

    private fun becomesTrue(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MILLIS
        while (!condition()) {
            if (SystemClock.uptimeMillis() >= deadline) {
                return false
            }
            SystemClock.sleep(POLL_MILLIS)
        }
        return true
    }

    private companion object {
        const val PROJECT_NAME = "StageDestroyedAfterNextStageTest"
        const val TIMEOUT_MILLIS = 10_000L
        const val POLL_MILLIS = 20L
        val LIVE_STAGES = Stage.values().filter { it != Stage.DESTROYED }.toTypedArray()
    }
}
