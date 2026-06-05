package com.example.ai

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View

class ContractImageView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    data class Overlay(
        val rects: List<RectF>,
        val color: Int,
        val articleIndex: Int,
        val verdict: String = ""
    ) {
        val fillColor: Int = (color and 0x00FFFFFF) or (0x55 shl 24)
    }

    private var bitmap: Bitmap? = null
    private val overlays = mutableListOf<Overlay>()
    var onOverlayTapped: ((articleIndex: Int) -> Unit)? = null

    private val drawMatrix  = Matrix()
    private val invMatrix   = Matrix()

    private val bitmapPaint   = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fillPaint     = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint   = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f
    }
    private val labelBgPaint  = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 28f; typeface = Typeface.DEFAULT_BOLD; color = Color.WHITE
    }

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val f = detector.scaleFactor.coerceIn(0.8f, 1.25f)
                drawMatrix.postScale(f, f, detector.focusX, detector.focusY)
                invMatrix.set(drawMatrix); invMatrix.invert(invMatrix)
                invalidate()
                return true
            }
        })

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent,
                                  dx: Float, dy: Float): Boolean {
                drawMatrix.postTranslate(-dx, -dy)
                invMatrix.set(drawMatrix); invMatrix.invert(invMatrix)
                invalidate()
                return true
            }
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val pts = floatArrayOf(e.x, e.y)
                invMatrix.mapPoints(pts)
                val hit = overlays.firstOrNull { ov -> ov.rects.any { it.contains(pts[0], pts[1]) } }
                return if (hit != null) { onOverlayTapped?.invoke(hit.articleIndex); true } else false
            }
        })

    fun setBitmap(bmp: Bitmap) {
        bitmap = bmp
        overlays.clear()
        resetMatrix()
        invalidate()
    }

    /** 현재 오버레이가 적용된 전체 이미지(비트맵 원본 크기)를 렌더링 — 공유용 */
    fun renderFull(): android.graphics.Bitmap? {
        val bmp = bitmap ?: return null
        val result = android.graphics.Bitmap.createBitmap(bmp.width, bmp.height, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(result)
        c.drawBitmap(bmp, 0f, 0f, bitmapPaint)
        overlays.forEach { ov ->
            fillPaint.color   = ov.fillColor
            strokePaint.color = ov.color
            ov.rects.forEach { r -> c.drawRect(r, fillPaint); c.drawRect(r, strokePaint) }
            val first = ov.rects.firstOrNull() ?: return@forEach
            if (ov.verdict.isNotEmpty()) {
                val tw = labelTextPaint.measureText(ov.verdict) + 16f
                val th = labelTextPaint.textSize + 10f
                val lx = first.left + 4f; val ly = first.top + 4f
                labelBgPaint.color = ov.color
                c.drawRoundRect(lx, ly, lx + tw, ly + th, 8f, 8f, labelBgPaint)
                c.drawText(ov.verdict, lx + 8f, ly + th - 4f, labelTextPaint)
            }
        }
        return result
    }

    fun addOrUpdateOverlay(overlay: Overlay) {
        val idx = overlays.indexOfFirst { it.articleIndex == overlay.articleIndex }
        if (idx >= 0) overlays[idx] = overlay else overlays.add(overlay)
        invalidate()
    }

    private fun resetMatrix() {
        val bmp = bitmap ?: return
        if (width == 0 || height == 0) return
        val scale = minOf(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        drawMatrix.reset()
        drawMatrix.postScale(scale, scale)
        drawMatrix.postTranslate((width - bmp.width * scale) / 2f, (height - bmp.height * scale) / 2f)
        invMatrix.set(drawMatrix); invMatrix.invert(invMatrix)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetMatrix()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap ?: return
        canvas.save()
        canvas.concat(drawMatrix)

        canvas.drawBitmap(bmp, 0f, 0f, bitmapPaint)

        overlays.forEach { ov ->
            fillPaint.color   = ov.fillColor
            strokePaint.color = ov.color
            ov.rects.forEach { r ->
                canvas.drawRect(r, fillPaint)
                canvas.drawRect(r, strokePaint)
            }
            // 판단 레이블 (첫 번째 rect 상단에 표시)
            val first = ov.rects.firstOrNull() ?: return@forEach
            if (ov.verdict.isNotEmpty()) {
                val tw = labelTextPaint.measureText(ov.verdict) + 16f
                val th = labelTextPaint.textSize + 10f
                val lx = first.left + 4f; val ly = first.top + 4f
                labelBgPaint.color = ov.color
                canvas.drawRoundRect(lx, ly, lx + tw, ly + th, 8f, 8f, labelBgPaint)
                canvas.drawText(ov.verdict, lx + 8f, ly + th - 4f, labelTextPaint)
            }
        }

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val s = scaleDetector.onTouchEvent(event)
        val g = if (!scaleDetector.isInProgress) gestureDetector.onTouchEvent(event) else false
        return s || g || super.onTouchEvent(event)
    }
}
