package com.smith.read2translate

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer

internal data class DisplaySpec(val width: Int, val height: Int, val densityDpi: Int, val rotation: Int)

internal class ProjectionCapture(
    private val projection: MediaProjection,
    private val main: Handler,
    private val onStopped: () -> Unit,
    private val onContentResized: (Int, Int) -> Unit,
) {
    private val workerThread = HandlerThread("Read2Translate capture").apply { start() }
    private val worker = Handler(workerThread.looper)
    private var display: VirtualDisplay? = null
    private var pending: Request? = null
    private var closed = false

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (!closed) onStopped()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (!closed) onContentResized(width, height)
        }
    }

    private inner class Request(val reader: ImageReader, val deliver: (Bitmap?) -> Unit) {
        val timeout = Runnable { finish(this, null, notify = true) }
    }

    fun open(spec: DisplaySpec) {
        projection.registerCallback(callback, main)
        display = checkNotNull(
            projection.createVirtualDisplay(
                "Read2Translate",
                spec.width,
                spec.height,
                spec.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                null,
                null,
                main,
            ),
        )
    }

    fun resize(spec: DisplaySpec) {
        checkNotNull(display).resize(spec.width, spec.height, spec.densityDpi)
    }

    fun capture(spec: DisplaySpec, deliver: (Bitmap?) -> Unit) {
        check(pending == null)
        val output = checkNotNull(display)
        val reader = ImageReader.newInstance(spec.width, spec.height, PixelFormat.RGBA_8888, 2)
        val request = Request(reader, deliver)
        pending = request
        try {
            reader.setOnImageAvailableListener({ source ->
                val bitmap = try {
                    val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                    image.use {
                        source.setOnImageAvailableListener(null, null)
                        copyFrame(it)
                    }
                } catch (_: RuntimeException) {
                    null
                }
                main.post { finish(request, bitmap, notify = true) }
            }, worker)
            output.surface = reader.surface
            main.postDelayed(request.timeout, FRAME_TIMEOUT_MS)
        } catch (_: RuntimeException) {
            finish(request, null, notify = true)
        }
    }

    fun cancel() {
        pending?.let { finish(it, null, notify = false) }
    }

    fun close() {
        if (closed) return
        closed = true
        cancel()
        val output = display
        display = null
        runCatching { output?.release() }
        runCatching { projection.unregisterCallback(callback) }
        runCatching { projection.stop() }
        workerThread.quitSafely()
    }

    private fun finish(request: Request, frame: Bitmap?, notify: Boolean) {
        if (pending !== request) {
            frame?.recycle()
            return
        }
        pending = null
        main.removeCallbacks(request.timeout)
        runCatching { display?.surface = null }
        // Close on the same thread that reads the image planes.
        worker.post { request.reader.close() }
        if (notify) request.deliver(frame)
    }

    private fun copyFrame(image: Image): Bitmap {
        val plane = image.planes.single()
        val rowBytes = image.width * 4
        check(plane.pixelStride == 4 && plane.rowStride >= rowBytes)
        val source = plane.buffer
        val pixels = if (plane.rowStride == rowBytes) {
            source
        } else {
            // The final row can end before the row padding.
            val start = source.position()
            val packed = ByteBuffer.allocateDirect(rowBytes * image.height)
            val rowBuffer = source.duplicate()
            for (row in 0 until image.height) {
                val rowStart = start + row * plane.rowStride
                rowBuffer.limit(rowStart + rowBytes)
                rowBuffer.position(rowStart)
                packed.put(rowBuffer)
            }
            packed.flip()
            packed
        }
        val bitmap = createBitmap(image.width, image.height)
        try {
            bitmap.copyPixelsFromBuffer(pixels)
        } catch (error: RuntimeException) {
            bitmap.recycle()
            throw error
        }
        return bitmap
    }

    private companion object {
        const val FRAME_TIMEOUT_MS = 3_000L
    }
}
