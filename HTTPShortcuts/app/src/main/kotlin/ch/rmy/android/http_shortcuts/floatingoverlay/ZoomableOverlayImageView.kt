package ch.rmy.android.http_shortcuts.floatingoverlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.min

class ZoomableOverlayImageView(context: Context) : View(context) {

    private val drawMatrix = Matrix()
    private val matrixValues = FloatArray(9)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private var bitmap: Bitmap? = null
    private var baseScale = 1f
    private var currentZoom = 1f
    private var zoomAnimator: ValueAnimator? = null

    var onSingleTapOutsideImage: (() -> Unit)? = null

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val bmp = bitmap ?: return false
                zoomAnimator?.cancel()
                val targetZoom = (currentZoom * detector.scaleFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
                val factor = targetZoom / currentZoom
                if (factor != 1f) {
                    drawMatrix.postScale(factor, factor, detector.focusX, detector.focusY)
                    currentZoom = targetZoom
                    clampTranslation(bmp)
                    invalidate()
                }
                return true
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                val rect = getDisplayedImageRect()
                if (rect == null || !rect.contains(e.x, e.y)) {
                    onSingleTapOutsideImage?.invoke()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val bmp = bitmap ?: return false
                val targetZoom = if (currentZoom > 1.25f) MIN_ZOOM else DOUBLE_TAP_ZOOM
                animateZoomTo(targetZoom, e.x, e.y, bmp)
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (scaleDetector.isInProgress) {
                    return false
                }
                val bmp = bitmap ?: return false
                if (currentZoom > MIN_ZOOM + 0.01f) {
                    drawMatrix.postTranslate(-distanceX, -distanceY)
                    clampTranslation(bmp)
                    invalidate()
                    return true
                }
                return false
            }
        },
    )

    fun setImageBitmap(newBitmap: Bitmap?) {
        zoomAnimator?.cancel()
        bitmap = newBitmap
        fitImageToView()
        invalidate()
    }

    fun resetZoom() {
        val bmp = bitmap ?: return
        animateZoomTo(MIN_ZOOM, width / 2f, height / 2f, bmp)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitImageToView()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        if (!bmp.isRecycled) {
            canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val scaleHandled = scaleDetector.onTouchEvent(event)
        val gestureHandled = gestureDetector.onTouchEvent(event)
        return scaleHandled || gestureHandled || super.onTouchEvent(event)
    }

    private fun fitImageToView() {
        val bmp = bitmap ?: return
        if (width <= 0 || height <= 0 || bmp.width <= 0 || bmp.height <= 0) {
            return
        }
        val scaleX = width.toFloat() / bmp.width.toFloat()
        val scaleY = height.toFloat() / bmp.height.toFloat()
        baseScale = min(scaleX, scaleY)
        currentZoom = MIN_ZOOM

        val dx = (width - bmp.width * baseScale) / 2f
        val dy = (height - bmp.height * baseScale) / 2f
        drawMatrix.reset()
        drawMatrix.postScale(baseScale, baseScale)
        drawMatrix.postTranslate(dx, dy)
    }

    private fun animateZoomTo(targetZoom: Float, focusX: Float, focusY: Float, bmp: Bitmap) {
        zoomAnimator?.cancel()
        val startZoom = currentZoom
        val clampedTarget = targetZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        zoomAnimator = ValueAnimator.ofFloat(startZoom, clampedTarget).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val newZoom = anim.animatedValue as Float
                val factor = newZoom / currentZoom
                if (factor != 1f) {
                    drawMatrix.postScale(factor, factor, focusX, focusY)
                    currentZoom = newZoom
                    clampTranslation(bmp)
                    invalidate()
                }
            }
            start()
        }
    }

    private fun clampTranslation(bmp: Bitmap) {
        drawMatrix.getValues(matrixValues)
        val totalScale = matrixValues[Matrix.MSCALE_X]
        val transX = matrixValues[Matrix.MTRANS_X]
        val transY = matrixValues[Matrix.MTRANS_Y]
        val contentWidth = bmp.width * totalScale
        val contentHeight = bmp.height * totalScale

        val dx = if (contentWidth <= width) {
            (width - contentWidth) / 2f - transX
        } else {
            val minX = width - contentWidth
            val maxX = 0f
            transX.coerceIn(minX, maxX) - transX
        }

        val dy = if (contentHeight <= height) {
            (height - contentHeight) / 2f - transY
        } else {
            val minY = height - contentHeight
            val maxY = 0f
            transY.coerceIn(minY, maxY) - transY
        }

        if (dx != 0f || dy != 0f) {
            drawMatrix.postTranslate(dx, dy)
        }
    }

    private fun getDisplayedImageRect(): RectF? {
        val bmp = bitmap ?: return null
        val rect = RectF(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat())
        drawMatrix.mapRect(rect)
        return rect
    }

    companion object {
        private const val MIN_ZOOM = 1.0f
        private const val DOUBLE_TAP_ZOOM = 2.5f
        private const val MAX_ZOOM = 6.0f
    }
}
