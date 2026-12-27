/*
 * Catroid: An on-device visual programming system for Android devices
 * Copyright (C) 2010-2025 The Catrobat Team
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
import android.os.Build
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.camera.core.Preview.SurfaceProvider
import androidx.camera.core.SurfaceRequest
import kotlin.math.roundToInt

class PreviewView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    val surfaceView = SurfaceView(context)

    init {
        addView(surfaceView)
    }

    private var stageView: View? = null
    private var onGeometry: ((PreviewGeometry?) -> Unit)? = null
    private var currentRequest: SurfaceRequest? = null
    private var transform: SurfaceRequest.TransformationInfo? = null

    internal fun trackGeometry(stage: View, listener: (PreviewGeometry?) -> Unit) {
        stageView = stage
        onGeometry = listener
        stage.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateGeometry() }
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = updateGeometry()
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                updateGeometry()
            override fun surfaceDestroyed(holder: SurfaceHolder) = listener(null)
        })
    }

    internal fun clearGeometry() {
        currentRequest = null
        transform = null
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
        val stage = stageView ?: return
        val size = currentRequest?.resolution ?: return
        val info = transform ?: return
        val visible = surfaceView.isShown && surfaceView.holder.surface.isValid && info.hasCameraTransform()
        if (!visible || stage.width <= 0 || stage.height <= 0) {
            onGeometry?.invoke(null)
            return
        }
        // getLocationInWindow includes the center-pivot scale applied by scaleView.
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

    fun createSurfaceProvider() = SurfaceProvider { request ->
        clearGeometry()
        currentRequest = request
        with(request.resolution) {
            surfaceView.holder.setFixedSize(width, height)
            scaleView(width, height)
        }
        if (onGeometry != null) {
            request.setTransformationInfoListener(context.mainExecutor) { info ->
                if (request === currentRequest) {
                    transform = info
                    updateGeometry()
                }
            }
        }
        request.provideSurface(surfaceView.holder.surface, context.mainExecutor) {
            if (request === currentRequest) clearGeometry()
        }
    }

    private fun scaleView(imageWidth: Int, imageHeight: Int) {
        val imageAspectRatio = imageHeight.toFloat() / imageWidth
        val screenAspectRatio = this.width.toFloat() / this.height

        if (screenAspectRatio < 1) { // portrait mode
            val scalingFactor = imageAspectRatio / screenAspectRatio
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.M) {
                surfaceView.layoutParams.width = (this.width * scalingFactor).roundToInt()
            }
            surfaceView.scaleX = scalingFactor
        } else { // landscape mode
            val scalingFactor = imageAspectRatio * screenAspectRatio
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.M) {
                surfaceView.layoutParams.height = (this.height * scalingFactor).roundToInt()
            }
            surfaceView.scaleY = scalingFactor
        }
    }
}
