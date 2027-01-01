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
package org.catrobat.catroid.cast

import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.Image
import android.media.ImageReader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.catrobat.catroid.ProjectManager
import org.catrobat.catroid.R
import org.catrobat.catroid.common.defaultprojectcreators.ChromeCastProjectCreator
import org.catrobat.catroid.io.StorageOperations
import org.catrobat.catroid.stage.StageActivity
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CastStageDisplayTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val cast = CastManager.getInstance()

    @Test
    fun firstSceneIsVisibleOnTheReceiverWhileThePhoneShowsTheGamepad() {
        val project = ChromeCastProjectCreator().createDefaultProject(
            "CastStageDisplayTest-${SystemClock.uptimeMillis()}", context, true
        )
        ProjectManager.getInstance().currentProject = project
        val reader = ImageReader.newInstance(640, 360, PixelFormat.RGBA_8888, 3)
        val display = checkNotNull(context.getSystemService(DisplayManager::class.java)).createVirtualDisplay(
            "Test receiver", reader.width, reader.height, 160, reader.surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
        )
        var presentation: CastService.FirstScreenPresentation? = null
        try {
            instrumentation.runOnMainSync {
                presentation = CastService.FirstScreenPresentation(context, display.display).apply {
                    show()
                    cast.setRemoteLayout(layout)
                }
            }
            ActivityScenario.launch(StageActivity::class.java).use { scenario ->
                val bird = project.defaultScene.getSprite(context.getString(R.string.default_cast_project_sprites_bird_name))
                assertTrue("The receiver never displayed the first scene", waitForScene(reader) { true })
                val initialX = bird.look.xInUserInterfaceDimensionUnit
                scenario.onActivity { touchRight(it, MotionEvent.ACTION_DOWN) }
                try {
                    assertTrue("The gamepad did not move the bird", waitForScene(reader) {
                        bird.look.xInUserInterfaceDimensionUnit > initialX
                    })
                } finally {
                    scenario.onActivity { touchRight(it, MotionEvent.ACTION_UP) }
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                cast.setRemoteLayout(null)
                presentation?.dismiss()
            }
            display.release()
            reader.close()
            ProjectManager.getInstance().resetProjectManager()
            ProjectManager.getInstance().currentProject = null
            StorageOperations.deleteDir(project.directory)
        }
    }

    private fun touchRight(activity: StageActivity, action: Int) {
        val right = activity.findViewById<View>(R.id.gamepadButtonRight)
        assertTrue(right.isShown)
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, 1f, 1f, 0)
        right.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun waitForScene(reader: ImageReader, condition: () -> Boolean): Boolean {
        // Drain the receiver even during startup. Only count frames after the stage has drawn.
        val deadline = SystemClock.uptimeMillis() + 15000
        while (SystemClock.uptimeMillis() < deadline) {
            reader.acquireLatestImage()?.use { image ->
                if (StageActivity.stageListener?.firstFrameDrawn == true && condition() && hasSceneColors(image)) {
                    return true
                }
            }
            SystemClock.sleep(50)
        }
        return false
    }

    private fun hasSceneColors(image: Image): Boolean {
        val plane = image.planes.first()
        val pixels = plane.buffer
        val colors = mutableSetOf<Int>()
        for (y in 0 until image.height step 20) {
            for (x in 0 until image.width step 20) {
                colors.add(pixels.getInt(y * plane.rowStride + x * plane.pixelStride))
            }
        }
        return colors.size > 10
    }
}
