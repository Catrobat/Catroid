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

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.badlogic.gdx.math.Vector2
import org.catrobat.catroid.common.Constants.IMAGE_DIRECTORY_NAME
import org.catrobat.catroid.common.LookData
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.content.Sprite
import org.catrobat.catroid.content.StartScript
import org.catrobat.catroid.content.bricks.Brick
import org.catrobat.catroid.content.bricks.PlaceAtBrick
import org.catrobat.catroid.content.bricks.SetBounceBrick
import org.catrobat.catroid.content.bricks.SetCameraFocusPointBrick
import org.catrobat.catroid.content.bricks.SetGravityBrick
import org.catrobat.catroid.content.bricks.SetPhysicsObjectTypeBrick
import org.catrobat.catroid.content.bricks.SetSizeToBrick
import org.catrobat.catroid.content.bricks.SetVelocityBrick
import org.catrobat.catroid.io.ResourceImporter
import org.catrobat.catroid.io.XstreamSerializer
import org.catrobat.catroid.physics.PhysicsLook
import org.catrobat.catroid.physics.PhysicsObject
import org.catrobat.catroid.physics.PhysicsWorld
import org.catrobat.catroid.stage.StageActivity
import org.catrobat.catroid.test.R
import org.catrobat.catroid.test.utils.TestUtils
import org.catrobat.catroid.uiespresso.util.UiTestUtils
import org.catrobat.catroid.uiespresso.util.rules.BaseActivityTestRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * Physical objects only move inside the active physics area. The area has to stay around what the
 * camera shows, also when "Become focus point" moves the camera away from the center of the stage.
 */
@RunWith(AndroidJUnit4::class)
class PhysicsAreaFollowsCameraTest {

    @get:Rule
    val stageRule = BaseActivityTestRule(StageActivity::class.java, true, false)

    private lateinit var project: Project
    private var areaEdge = 0

    @Before
    fun setUp() {
        project = UiTestUtils.createDefaultTestProject(PROJECT_NAME)
        // Creates the image folder of the project.
        XstreamSerializer.getInstance().saveProject(project)
        val screenWidth = project.xmlHeader.virtualScreenWidth
        areaEdge = (screenWidth * PhysicsWorld.ACTIVE_AREA_WIDTH_FACTOR / 2).toInt()
    }

    @After
    fun tearDown() {
        stageRule.finishActivity()
        TestUtils.deleteProjects(PROJECT_NAME)
    }

    @Test
    fun focusedObjectKeepsMovingFarFromTheCenter() {
        val ball = addObject(
            "ball",
            SetGravityBrick(Vector2(0f, 0f)),
            SetPhysicsObjectTypeBrick(PhysicsObject.Type.DYNAMIC),
            SetCameraFocusPointBrick(),
            SetVelocityBrick(Vector2(SPEED, 0f))
        )

        stageRule.launchActivity(null)

        waitUntil({ "the ball is far outside of the old area, it is at x=${ball.x}" }) {
            ball.x > 2 * areaEdge
        }
    }

    @Test
    fun objectWithoutFocusStillStopsOutsideOfTheArea() {
        val ball = addObject(
            "ball",
            SetGravityBrick(Vector2(0f, 0f)),
            SetPhysicsObjectTypeBrick(PhysicsObject.Type.DYNAMIC),
            SetVelocityBrick(Vector2(SPEED, 0f))
        )

        stageRule.launchActivity(null)

        waitUntil({ "the ball is stopped, it is at x=${ball.x}" }) { (ball.look as? PhysicsLook)?.isHangedUp == true }
        assertTrue("The ball must stop at the edge, but it is at x=${ball.x}", ball.x > areaEdge)
    }

    @Test
    fun objectChangedOutsideOfTheAreaIsSolidOnceTheCameraReachesIt() {
        val farAway = 4 * areaEdge
        val ground = addObject(
            "ground",
            SetPhysicsObjectTypeBrick(PhysicsObject.Type.FIXED),
            SetBounceBrick(0.0),
            PlaceAtBrick(farAway, GROUND_Y),
            // Changing the size while the ground is outside of the area switches its collisions off.
            SetSizeToBrick(GROUND_SIZE)
        )
        val ball = addObject(
            "ball",
            SetPhysicsObjectTypeBrick(PhysicsObject.Type.DYNAMIC),
            SetGravityBrick(Vector2(0f, GRAVITY)),
            SetBounceBrick(0.0),
            PlaceAtBrick(farAway, 0),
            SetCameraFocusPointBrick(),
            SetVelocityBrick(Vector2(0f, 0f))
        )

        stageRule.launchActivity(null)

        // Without bouncing, the ball stays on the ground, so a slow test thread can't miss it.
        waitUntil({ "the ball lies on the ground, it is at y=${ball.y}" }) {
            ball.y < GROUND_Y / 4 && abs(ball.look.yVelocityInUserInterfaceDimensionUnit) < 1
        }
        assertTrue("The ball must stay above the ground", ball.y > ground.y)
    }

    private fun addObject(name: String, vararg bricks: Brick): Sprite {
        val sprite = Sprite(name)
        project.defaultScene.addSprite(sprite)
        val image = ResourceImporter.createImageFileFromResourcesInDirectory(
            InstrumentationRegistry.getInstrumentation().context.resources,
            R.raw.rectangle_125x125,
            File(project.defaultScene.directory, IMAGE_DIRECTORY_NAME),
            "$name.png",
            1.0
        )
        sprite.lookList.add(LookData(name, image))
        sprite.addScript(StartScript().apply { bricks.forEach { addBrick(it) } })
        return sprite
    }

    private fun waitUntil(what: () -> String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MILLIS
        while (!condition()) {
            assertTrue("Timed out waiting until ${what()}", SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(POLL_MILLIS)
        }
    }

    private val Sprite.x get() = look.xInUserInterfaceDimensionUnit
    private val Sprite.y get() = look.yInUserInterfaceDimensionUnit

    private companion object {
        const val PROJECT_NAME = "PhysicsAreaFollowsCameraTest"
        const val SPEED = 1500f
        const val GRAVITY = -500f
        const val GROUND_Y = -400
        const val GROUND_SIZE = 200.0
        const val TIMEOUT_MILLIS = 60_000L
        const val POLL_MILLIS = 20L
    }
}
