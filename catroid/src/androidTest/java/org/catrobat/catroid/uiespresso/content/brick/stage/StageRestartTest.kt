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
package org.catrobat.catroid.uiespresso.content.brick.stage

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.withId
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.g2d.Batch
import com.badlogic.gdx.scenes.scene2d.Actor
import org.catrobat.catroid.R
import org.catrobat.catroid.content.Look
import org.catrobat.catroid.content.Scene
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.stage.StageLifeCycleController
import org.catrobat.catroid.testsuites.annotations.Cat.AppUi
import org.catrobat.catroid.testsuites.annotations.Level.Functional
import org.catrobat.catroid.ui.SpriteActivity
import org.catrobat.catroid.uiespresso.stage.utils.ScriptEvaluationGateBrick
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.rules.FragmentActivityTestRule
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@Category(AppUi::class, Functional::class)
class StageRestartTest {
    @get:Rule
    val activityRule = FragmentActivityTestRule(
        SpriteActivity::class.java,
        SpriteActivity.EXTRA_FRAGMENT_POSITION,
        SpriteActivity.FRAGMENT_SCRIPTS
    )

    @Test
    fun restartFromAnotherSceneKeepsActorsAttachedUntilTheFrameEnds() = restartDuringDraw(changeScene = true)

    @Test
    fun restartFromTheStartSceneDoesNotWaitForTheRenderer() = restartDuringDraw(changeScene = false)

    @Test
    fun pausingDuringRestartDoesNotTraverseActorsBeingReplaced() {
        val project = UiTestUtils.createDefaultTestProject("Pause during restart")
        project.addScene(Scene("Idle", project).apply {
            addSprite(Sprite("Background"))
            // A second iteration is needed to observe the renderer replacing the list.
            addSprite(Sprite("Actor"))
        })
        val started = ScriptEvaluationGateBrick.appendToScript(UiTestUtils.getDefaultTestScript(project))
        activityRule.launchActivity()
        onView(withId(R.id.button_play)).perform(click())
        started.waitUntilEvaluated(10_000)
        val listener = StageActivity.stageListener
        onRenderThread { listener.transitionToScene("Idle") }
        pressBack()
        started.reset()
        val restart = restartButton()
        val stage = checkNotNull(StageActivity.activeStageActivity.get())
        val sprites = checkNotNull(listener.spritesFromStage)
        assertTrue(sprites.size > 1)
        val first = sprites.first()
        val original = first.look
        val allowReload = CountDownLatch(1)
        var failure: Throwable? = null
        onRenderThread {
            first.look = object : Look(first) {
                override fun pauseParticleEffect() {
                    super.pauseParticleEffect()
                    // Finish replacing the list before the activity advances its iterator.
                    allowReload.countDown()
                    onRenderThread {}
                }
            }
        }
        try {
            onMainThread {
                Gdx.app.postRunnable { allowReload.await(3, TimeUnit.SECONDS) }
                try {
                    restart.performClick()
                    failure = runCatching { StageLifeCycleController.stagePause(stage) }.exceptionOrNull()
                } finally {
                    allowReload.countDown()
                }
            }
        } finally {
            onRenderThread { first.look = original }
        }
        started.waitUntilEvaluated(10_000)
        assertNull("Activity pause traversed actors while restart replaced them", failure)
    }

    private fun restartButton(): View {
        lateinit var restart: View
        onView(withId(R.id.stage_dialog_button_restart)).inRoot(isDialog()).check { view, error ->
            if (error != null) throw error
            restart = checkNotNull(view)
        }
        return restart
    }

    private fun restartDuringDraw(changeScene: Boolean) {
        val project = UiTestUtils.createDefaultTestProject("Restart during draw")
        project.addScene(Scene("Idle", project).apply { addSprite(Sprite("Background")) })
        val started = ScriptEvaluationGateBrick.appendToScript(UiTestUtils.getDefaultTestScript(project))
        activityRule.launchActivity()
        onView(withId(R.id.button_play)).perform(click())
        started.waitUntilEvaluated(10_000)
        val listener = StageActivity.stageListener
        if (changeScene) onRenderThread { listener.transitionToScene("Idle") }
        pressBack()
        started.reset()
        val restart = restartButton()

        val drawn = CountDownLatch(1)
        val handled = CountDownLatch(1)
        var attached = false
        var responsive = false
        onRenderThread {
            val pen = checkNotNull(listener.penActor)
            val owner = checkNotNull(listener.stage)
            assertSame(owner, pen.stage)
            // The last actor can observe the outgoing pen without drawing a detached actor.
            listener.addActor(object : Actor() {
                override fun draw(batch: Batch, parentAlpha: Float) {
                    if (drawn.count == 0L) return
                    Handler(Looper.getMainLooper()).post {
                        restart.performClick()
                        handled.countDown()
                    }
                    // Bound the observation so even a UI thread waiting on this frame can recover.
                    responsive = handled.await(2, TimeUnit.SECONDS)
                    attached = pen.stage === owner
                    drawn.countDown()
                }
            })
        }
        assertTrue("Restart did not overlap a draw", drawn.await(5, TimeUnit.SECONDS))
        started.waitUntilEvaluated(10_000)
        assertTrue("Restart detached the outgoing pen during draw", attached)
        assertTrue("Restart blocked the UI until the next frame", responsive)
        onRenderThread { assertSame(listener.stage, checkNotNull(listener.penActor).stage) }
    }
}
