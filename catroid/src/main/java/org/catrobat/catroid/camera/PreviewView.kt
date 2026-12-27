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

import android.content.Context
import android.util.AttributeSet
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.camera.core.Preview.SurfaceProvider
import androidx.camera.core.SurfaceRequest

private const val HALF_TURN = 180

class PreviewView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    val surfaceView = SurfaceView(context)

    init {
        addView(surfaceView)
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = Unit

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                surface = holder.surface
                surfaceSize = Size(width, height)
                provideIfReady()
                updateGeometry()
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surface = null
                surfaceSize = null
                if (provided) {
                    val request = currentRequest
                    releaseRequest()
                    request?.invalidate()
                }
            }
        })
    }

    private var stageView: View? = null
    private var onGeometry: ((PreviewGeometry?) -> Unit)? = null
    private var surface: Surface? = null
    private var surfaceSize: Size? = null
    private var provided = false
    private var providerGeneration = 0
    private var currentRequest: SurfaceRequest? = null
    private var transform: SurfaceRequest.TransformationInfo? = null

    internal fun trackGeometry(stage: View, listener: (PreviewGeometry?) -> Unit) {
        stageView = stage
        onGeometry = listener
        stage.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateGeometry() }
    }

    internal fun clearGeometry() {
        providerGeneration++
        releaseRequest()
    }

    private fun releaseRequest() {
        val request = currentRequest
        currentRequest = null
        transform = null
        request?.clearTransformationInfoListener()
        if (!provided) request?.willNotProvideSurface()
        provided = false
        onGeometry?.invoke(null)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateGeometry()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateGeometry()
    }

    private fun updateGeometry() {
        val size = currentRequest?.resolution ?: return
        val info = transform ?: return
        if (width <= 0 || height <= 0) {
            onGeometry?.invoke(null)
            return
        }
        val scale = previewScale(size.width, size.height, info.rotationDegrees, width, height)
        surfaceView.scaleX = scale.first
        surfaceView.scaleY = scale.second
        val stage = stageView ?: return
        val visible = provided && surfaceView.isShown && surface?.isValid == true && info.hasCameraTransform()
        if (!visible || stage.width <= 0 || stage.height <= 0) {
            onGeometry?.invoke(null)
            return
        }
        // getLocationInWindow includes the center-pivot scale of the surface.
        val origin = IntArray(2)
        val surface = IntArray(2)
        stage.getLocationInWindow(origin)
        surfaceView.getLocationInWindow(surface)
        onGeometry?.invoke(PreviewGeometry(
            (surface[0] - origin[0]).toDouble() / stage.width,
            (surface[1] - origin[1]).toDouble() / stage.height,
            surfaceView.width * surfaceView.scaleX.toDouble() / stage.width,
            surfaceView.height * surfaceView.scaleY.toDouble() / stage.height,
            info.rotationDegrees, info.isMirroring, size.width.toDouble() / size.height
        ))
    }

    fun createSurfaceProvider(): SurfaceProvider {
        clearGeometry()
        val generation = providerGeneration
        return SurfaceProvider { request ->
            if (generation == providerGeneration) {
                acceptRequest(request)
            } else {
                request.willNotProvideSurface()
            }
        }
    }

    private fun acceptRequest(request: SurfaceRequest) {
        releaseRequest()
        currentRequest = request
        surfaceView.holder.setFixedSize(request.resolution.width, request.resolution.height)
        request.addRequestCancellationListener(context.mainExecutor) {
            if (request === currentRequest) releaseRequest()
        }
        request.setTransformationInfoListener(context.mainExecutor) { info ->
            if (request === currentRequest) {
                transform = info
                updateGeometry()
            }
        }
        provideIfReady()
    }

    // CameraX and SurfaceHolder callbacks can arrive in either order. setFixedSize is asynchronous.
    private fun provideIfReady() {
        val request = currentRequest ?: return
        val ready = surface ?: return
        if (provided || request.resolution != surfaceSize || !ready.isValid) return
        provided = true
        request.provideSurface(ready, context.mainExecutor) {
            if (request === currentRequest) releaseRequest()
        }
    }
}

// SurfaceView handles the camera rotation. Center-crop the resulting image, even in a square view.
internal fun previewScale(
    imageWidth: Int,
    imageHeight: Int,
    rotation: Int,
    viewWidth: Int,
    viewHeight: Int
): Pair<Float, Float> {
    val aspect = if (rotation % HALF_TURN == 0) imageWidth.toFloat() / imageHeight else imageHeight.toFloat() / imageWidth
    val scale = aspect * viewHeight / viewWidth
    return scale.coerceAtLeast(1f) to (1f / scale).coerceAtLeast(1f)
}
