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
package org.catrobat.catroid.camera.mlkitdetectors

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.Image
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import org.catrobat.catroid.CatroidApplication
import org.catrobat.catroid.facerecognition.FaceNameWindow
import org.catrobat.catroid.facerecognition.Recognizer
import org.catrobat.catroid.camera.CameraDetectionSession
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * "detected face name": recognises the largest face in the camera frames the
 * face detection sensors also analyse, and keeps their scores for
 * [getNameWithThreshold].
 *
 * At most one frame every [FaceNameWindow.FRAME_INTERVAL_MS] is analysed, and
 * none while the previous one is still being recognised. An analysed frame is
 * turned into an upright bitmap on the camera analysis thread, the camera frame
 * is released, and recognition runs on a separate thread. The name is decided
 * by [FaceNameWindow] from the last three frames with a usable face.
 */
object FaceNameDetector : Detector {
    private const val TAG = "FaceNameDetector"
    private const val YUV_OFFSET = 128
    private const val RED_COEFFICIENT = 1436
    private const val GREEN_BLUE_U_COEFFICIENT = 352
    private const val GREEN_V_COEFFICIENT = 731
    private const val BLUE_COEFFICIENT = 1815
    private const val FIXED_POINT_SHIFT = 10
    private const val FULL_ROTATION_DEGREES = 360

    @VisibleForTesting
    internal val window = FaceNameWindow()

    @VisibleForTesting
    internal var clock: () -> Long = { SystemClock.elapsedRealtime() }

    /** Recognition runs here, never on the camera analysis thread. */
    @VisibleForTesting
    internal var recognitionExecutor: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "FaceNameRecognition")
    }

    /**
     * Test-only: replaces the camera frames face name detection analyses with
     * fixture photos; everything after the frame stays the production code.
     * Called once for every frame that is analysed, with whether the active
     * camera faces front; returns the upright frame, which the detector then
     * owns and recycles, or null for a frame without a usable face. Null in
     * the app: frames come from the camera.
     */
    @VisibleForTesting
    @Volatile
    internal var frameSource: ((frontCamera: Boolean) -> Bitmap?)? = null

    /** Loads the face models on first use; until then the name stays empty. */
    @VisibleForTesting
    internal var recognizerProvider: () -> Recognizer? = {
        CatroidApplication.getAppContext()?.let { Recognizer.getInstance(it) }
    }

    private val busy = AtomicBoolean(false)
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    /**
     * Set when the face models could not be loaded. Until the next program
     * start, or until the training brick loads the models successfully (see
     * [onModelsLoaded]), no frame is analysed and the name stays empty,
     * instead of the models being loaded again for every frame.
     */
    @Volatile
    private var recognitionUnavailable = false

    /**
     * Face name analysis is much heavier than the ML Kit detectors, so it stays
     * off until the program first reads "detected face name" (see [activate]).
     * Until then every frame is released without being looked at. A project
     * that uses only other camera sensors never turns it on.
     */
    @Volatile
    private var activated = false

    /** Guards the window and the cached recogniser against a frame recognised across a [reset]. */
    private val lock = Any()
    private var runId = 0
    private var cachedRecognizer: Recognizer? = null

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private data class Task(
        val frame: Bitmap?,
        val frontCamera: Boolean,
        val takenAt: Long,
        val runId: Int,
        val session: CameraDetectionSession
    )

    override fun processImage(request: DetectorRequest) {
        val task = try {
            readFrame(
                request.mediaImage,
                request.inputImage.rotationDegrees,
                request.frontCamera,
                request.session
            )
        } finally {
            request.onCompleteListener.onComplete()
        }
        task?.let { recognise(it) }
    }

    /**
     * The same for an analyser without ML Kit (Huawei devices, or no mobile
     * services): the frame is read here, and the caller releases it afterwards.
     */
    fun analyseFrame(
        mediaImage: Image,
        rotationDegrees: Int,
        frontCamera: Boolean,
        session: CameraDetectionSession
    ) {
        readFrame(mediaImage, rotationDegrees, frontCamera, session)?.let { recognise(it) }
    }

    private fun readFrame(
        mediaImage: Image,
        rotationDegrees: Int,
        frontCamera: Boolean,
        session: CameraDetectionSession
    ): Task? = try {
        takeFrame(mediaImage, rotationDegrees, frontCamera, session)
    } catch (exception: IllegalArgumentException) {
        Log.e(TAG, "Could not read the camera frame", exception)
        null
    } catch (exception: IllegalStateException) {
        Log.e(TAG, "Could not read the camera frame", exception)
        null
    } catch (error: OutOfMemoryError) {
        Log.e(TAG, "No memory for the camera frame; skipped", error)
        null
    }

    /**
     * Start of a program run, including a restart from the stage menu: no
     * frames in the window and "detected face name" back to empty.
     */
    /** Called when the program reads "detected face name": from now on frames are analysed. */
    @JvmStatic
    fun activate() {
        if (!activated) {
            activated = true
            Log.i(TAG, "Face name analysis started: the program read the sensor")
        }
    }

    /** Formula reads only cached scores; loading models remains on the recognition worker. */
    @JvmStatic
    fun getNameWithThreshold(threshold: Double): String {
        activate()
        if (!threshold.isFinite()) {
            return FaceNameWindow.UNKNOWN
        }
        synchronized(lock) {
            if (recognitionUnavailable) {
                return FaceNameWindow.UNKNOWN
            }
            val recognizer = cachedRecognizer ?: return FaceNameWindow.UNKNOWN
            return window.nameWithThreshold(recognizer, threshold.coerceIn(0.0, 1.0).toFloat(), clock())
        }
    }

    /**
     * The stage pauses (the app in the background, the stage menu, a brick's
     * dialog): the people in front of the camera may have changed when it
     * resumes. The frames and the name are forgotten, and a frame from before
     * the pause that is still being recognised is left out. Analysis stays on.
     */
    @JvmStatic
    fun onStagePaused() {
        synchronized(lock) {
            runId++
            window.clear()
        }
    }

    /**
     * The training brick loaded the face models, or trained with them: a load
     * that failed earlier in this run no longer stops the analysis. A failing
     * load itself is still not retried on every frame.
     */
    @JvmStatic
    fun onModelsLoaded() {
        if (recognitionUnavailable) {
            recognitionUnavailable = false
            Log.i(TAG, "The face models work again: face name analysis resumes")
        }
    }

    @JvmStatic
    fun reset() {
        synchronized(lock) {
            runId++
            activated = false
            recognitionUnavailable = false
            cachedRecognizer = null
            window.clear()
        }
        // About 1.2 MB for a camera frame; the next analysed frame allocates it again.
        synchronized(pixelLock) { pixelBuffer = IntArray(0) }
    }

    /** The frame to recognise, or null when this one is skipped. */
    private fun takeFrame(
        mediaImage: Image,
        rotationDegrees: Int,
        frontCamera: Boolean,
        session: CameraDetectionSession
    ): Task? {
        // The frame belongs to the run in which it was taken: a pause or restart
        // while the image is read leaves its result and its failures out.
        val taskRunId = synchronized(lock) {
            if (!session.isActive()) {
                return null
            }
            if (!activated || busy.get() || recognitionUnavailable) {
                return null
            }
            runId
        }
        val now = clock()
        if (!window.isFrameDue(now)) {
            return null
        }
        val source = frameSource
        val frame = if (source != null) source(frontCamera) else uprightBitmap(mediaImage, rotationDegrees)
        busy.set(true)
        return Task(frame, frontCamera, now, taskRunId, session)
    }

    private fun recognise(task: Task) {
        try {
            recognitionExecutor.execute {
                try {
                    recogniseNow(task)
                } catch (exception: IllegalArgumentException) {
                    Log.e(TAG, "Face name recognition failed", exception)
                } catch (exception: IllegalStateException) {
                    Log.e(TAG, "Face name recognition failed", exception)
                } catch (error: OutOfMemoryError) {
                    Log.e(TAG, "No memory to recognise the frame; skipped", error)
                } catch (error: LinkageError) {
                    // Fails the same way on every frame; stop until the next program start.
                    giveUp(error, task.runId)
                } finally {
                    task.frame?.recycle()
                    busy.set(false)
                }
            }
        } catch (exception: RejectedExecutionException) {
            Log.e(TAG, "Face name recognition is not running", exception)
            task.frame?.recycle()
            busy.set(false)
        }
    }

    private fun recogniseNow(task: Task) {
        if (!task.session.isActive()) return
        val recognizer = loadRecognizer(task.runId) ?: return
        val scored = FaceNameWindow.scoreOf(recognizer, task.frame, task.frontCamera)
        val resultWasCurrent = synchronized(lock) {
            if (!task.session.isActive() || task.runId != runId) {
                return@synchronized false
            }
            cachedRecognizer = recognizer
            window.addScores(recognizer, scored?.scores, task.takenAt, scored?.names)
            true
        }
        if (resultWasCurrent) listeners.forEach { it() }
    }

    /** The recogniser, loading the face models on first use; null when they cannot be loaded. */
    private fun loadRecognizer(taskRunId: Int): Recognizer? = try {
        recognizerProvider()
    } catch (exception: IllegalArgumentException) {
        giveUp(exception, taskRunId)
    } catch (exception: IllegalStateException) {
        giveUp(exception, taskRunId)
    } catch (error: LinkageError) {
        giveUp(error, taskRunId)
    } catch (error: OutOfMemoryError) {
        giveUp(error, taskRunId)
    }

    /**
     * Stops the analysis for this run. Like a result, a failure belongs to the run of
     * its frame: one from before a restart or a [reset] does not stop the new run.
     */
    private fun giveUp(cause: Throwable, taskRunId: Int): Recognizer? {
        synchronized(lock) {
            if (taskRunId != runId) {
                Log.w(TAG, "The face models failed for a frame of an earlier run; ignored", cause)
                return null
            }
            recognitionUnavailable = true
            cachedRecognizer = null
            window.clear()
        }
        Log.e(TAG, "The face models cannot be used; detected face name stays empty", cause)
        return null
    }

    /** The YUV_420_888 camera frame as an upright ARGB_8888 bitmap. */
    private fun uprightBitmap(image: Image, rotationDegrees: Int): Bitmap? {
        if (image.format != ImageFormat.YUV_420_888) {
            Log.w(TAG, "Unexpected camera frame format ${image.format}")
            return null
        }
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride

        val frame = synchronized(pixelLock) {
            val pixels = pixelsFor(width * height)
            for (row in 0 until height) {
                val yRow = row * yRowStride
                val uvRow = (row shr 1) * uvRowStride
                for (column in 0 until width) {
                    val y = yBuffer[yRow + column * yPixelStride].toInt() and 0xff
                    val uvIndex = uvRow + (column shr 1) * uvPixelStride
                    val u = (uBuffer[uvIndex].toInt() and 0xff) - YUV_OFFSET
                    val v = (vBuffer[uvIndex].toInt() and 0xff) - YUV_OFFSET
                    val red = clamp(y + ((RED_COEFFICIENT * v) shr FIXED_POINT_SHIFT))
                    val green = clamp(
                        y - ((GREEN_BLUE_U_COEFFICIENT * u +
                            GREEN_V_COEFFICIENT * v) shr FIXED_POINT_SHIFT)
                    )
                    val blue = clamp(y + ((BLUE_COEFFICIENT * u) shr FIXED_POINT_SHIFT))
                    pixels[row * width + column] = (0xff shl 24) or (red shl 16) or (green shl 8) or blue
                }
            }
            // createBitmap copies the pixels, so the array can take the next frame.
            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
        if (rotationDegrees % FULL_ROTATION_DEGREES == 0) {
            return frame
        }
        val rotation = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val upright = try {
            Bitmap.createBitmap(frame, 0, 0, width, height, rotation, true)
        } catch (error: OutOfMemoryError) {
            // The caller skips this frame; its unrotated copy must not stay behind.
            frame.recycle()
            throw error
        }
        if (upright !== frame) {
            frame.recycle()
        }
        return upright
    }

    private fun clamp(value: Int): Int = value.coerceIn(0, 255)

    /**
     * One pixel array for the camera frames, instead of about 1.2 MB of new memory
     * for every analysed 640x480 frame; a frame of another size replaces it.
     */
    private val pixelLock = Any()
    private var pixelBuffer = IntArray(0)

    private fun pixelsFor(size: Int): IntArray {
        if (pixelBuffer.size != size) {
            pixelBuffer = IntArray(size)
        }
        return pixelBuffer
    }
}
