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
package org.catrobat.catroid.camera

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.view.View
import android.widget.Button
import androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA
import androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import org.catrobat.catroid.R
import org.catrobat.catroid.content.CameraDistanceSource
import org.catrobat.catroid.content.Project
import org.catrobat.catroid.utils.Resolution
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import kotlin.math.min
import kotlin.math.roundToInt

/** A preview owned only by the Compute dialog. The stage never uses this camera or its readings. */
internal class ComputeCamera(
    private val context: Context,
    project: Project?,
    private val view: PreviewView,
    private val switch: Button,
    private val update: () -> Unit
) : CameraDistanceSource, LifecycleEventObserver, Runnable {
    private val owner = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<LifecycleOwner>().firstOrNull()
    private val size = project?.xmlHeader?.run {
        if (virtualScreenWidth > 0 && virtualScreenHeight > 0) {
            Resolution(virtualScreenWidth, virtualScreenHeight)
        } else {
            null
        }
    }
    private val stage = size?.let { CameraStage.forCompute(it) }
    private var provider: ProcessCameraProvider? = null
    private var distance: CameraDistance? = null
    private var selector = DEFAULT_BACK_CAMERA
    private var generation = 0

    init {
        size?.flipToPortrait()?.let { box ->
            val screen = context.resources.displayMetrics
            val scale = min(
                screen.widthPixels * WIDTH_FRACTION / box.width,
                screen.heightPixels * HEIGHT_FRACTION / box.height
            )
            view.layoutParams = view.layoutParams.apply {
                width = (box.width * scale).roundToInt().coerceAtLeast(1)
                height = (box.height * scale).roundToInt().coerceAtLeast(1)
            }
        }
        view.trackGeometry(view) { distance?.setGeometry(it) }
        switch.setOnClickListener {
            selector = if (selector == DEFAULT_BACK_CAMERA) DEFAULT_FRONT_CAMERA else DEFAULT_BACK_CAMERA
            close()
            open()
        }
    }

    fun start() {
        owner?.lifecycle?.addObserver(this)
    }

    fun stop() {
        owner?.lifecycle?.removeObserver(this)
        close()
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        when (event) {
            Lifecycle.Event.ON_RESUME -> open()
            Lifecycle.Event.ON_PAUSE -> close()
            Lifecycle.Event.ON_DESTROY -> stop()
            else -> Unit
        }
    }

    private fun open() {
        if (stage == null ||
            context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val token = ++generation
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (generation == token) onProviderReady(future)
        }, context.mainExecutor)
    }

    private fun onProviderReady(future: Future<ProcessCameraProvider>) {
        try {
            bind(future.get())
        } catch (_: ExecutionException) {
            close()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            close()
        } catch (_: androidx.camera.core.CameraInfoUnavailableException) {
            close()
        } catch (_: RuntimeException) {
            // Permission may have been revoked or no compatible camera may be available.
            close()
        }
    }

    private fun bind(cameras: ProcessCameraProvider) {
        val host = owner ?: return
        val back = cameras.hasCamera(DEFAULT_BACK_CAMERA)
        val front = cameras.hasCamera(DEFAULT_FRONT_CAMERA)
        if (!front && !back) return
        if (!back) selector = DEFAULT_FRONT_CAMERA
        if (!front) selector = DEFAULT_BACK_CAMERA
        provider = cameras
        val source = CameraDistance(context.mainExecutor)
        distance = source
        source.preview.setSurfaceProvider(view.createSurfaceProvider())
        source.bind(cameras.bindToLifecycle(host, selector, source.preview))
        switch.visibility = if (back && front) View.VISIBLE else View.GONE
        switch.setText(if (selector == DEFAULT_BACK_CAMERA) R.string.choose_camera_front else R.string.choose_camera_back)
        run()
    }

    override fun run() {
        if (distance == null) return
        update()
        view.postDelayed(this, UPDATE_MS)
    }

    private fun close() {
        generation++
        view.removeCallbacks(this)
        distance?.let {
            it.bind(null)
            it.preview.setSurfaceProvider(null)
            provider?.unbind(it.preview)
        }
        provider = null
        distance = null
        view.clearGeometry()
        update()
    }

    override fun distanceAt(x: Double, y: Double): Double {
        val mapping = stage ?: return DistanceReadings.UNKNOWN
        return distance?.distanceAt(mapping, x, y) ?: DistanceReadings.UNKNOWN
    }

    private companion object {
        const val WIDTH_FRACTION = 0.75f
        const val HEIGHT_FRACTION = 0.5f
        const val UPDATE_MS = 100L
    }
}
