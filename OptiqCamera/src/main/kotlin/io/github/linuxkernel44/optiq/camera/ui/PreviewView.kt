package io.github.linuxkernel44.optiq.camera.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.util.Size
import android.view.TextureView
import kotlin.math.max

/**
 * A TextureView (not a SurfaceView, so the glass can blur it) that keeps the camera image upright.
 * The parent gives it the aspect ratio of the frame, so nothing is cropped.
 */
@SuppressLint("ViewConstructor")
class PreviewView(context: Context, private val onTexture: (SurfaceTexture?) -> Unit) : TextureView(context) {

    private var buffer = Size(1440, 1080)
    private var displayDegrees = 0

    init {
        surfaceTextureListener = object : SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                applyTransform()
                onTexture(texture)
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = applyTransform()

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                onTexture(null)
                return true
            }

            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        }
    }

    fun update(bufferSize: Size, degrees: Int) {
        buffer = bufferSize
        displayDegrees = degrees
        applyTransform()
    }

    private fun applyTransform() {
        if (width == 0 || height == 0) return
        val matrix = Matrix()
        val cx = width / 2f
        val cy = height / 2f
        if (displayDegrees == 90 || displayDegrees == 270) {
            val view = RectF(0f, 0f, width.toFloat(), height.toFloat())
            val image = RectF(0f, 0f, buffer.height.toFloat(), buffer.width.toFloat())
            image.offset(cx - image.centerX(), cy - image.centerY())
            matrix.setRectToRect(view, image, Matrix.ScaleToFit.FILL)
            val scale = max(height.toFloat() / buffer.height, width.toFloat() / buffer.width)
            matrix.postScale(scale, scale, cx, cy)
            matrix.postRotate(if (displayDegrees == 90) -90f else 90f, cx, cy)
        } else if (displayDegrees == 180) {
            matrix.postRotate(180f, cx, cy)
        }
        setTransform(matrix)
    }
}
