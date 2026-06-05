package com.example.ai

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View

class CameraGuideView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private val dimPaint = Paint().apply {
        color = Color.argb(140, 0, 0, 0)
        isAntiAlias = true
    }
    private val clearPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        isAntiAlias = true
    }
    private val borderPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.WHITE
        pathEffect = DashPathEffect(floatArrayOf(24f, 12f), 0f)
        isAntiAlias = true
    }
    private val cornerPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.WHITE
        isAntiAlias = true
        strokeCap = Paint.Cap.ROUND
    }
    private val hintPaint = Paint().apply {
        color = Color.WHITE
        textSize = 36f
        textAlign = Paint.Align.CENTER
        isAntiAlias = true
    }

    init {
        // PorterDuff CLEAR 는 소프트웨어 레이어 필요
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        val pw = width.toFloat()
        val ph = height.toFloat()

        // 문서 프레임: 너비 85%, 높이는 A4 비율 (1:1.414)
        val docW = pw * 0.85f
        val docH = docW * 1.35f
        val cx = pw / 2f
        val cy = ph / 2f - ph * 0.03f  // 살짝 위
        val left   = cx - docW / 2f
        val top    = cy - docH / 2f
        val right  = cx + docW / 2f
        val bottom = cy + docH / 2f
        val docRect = RectF(left, top, right, bottom)

        // 어두운 오버레이
        canvas.drawRect(0f, 0f, pw, ph, dimPaint)

        // 문서 영역 투명하게 뚫기
        canvas.drawRoundRect(docRect, 12f, 12f, clearPaint)

        // 점선 테두리
        canvas.drawRoundRect(docRect, 12f, 12f, borderPaint)

        // 네 모서리 강조
        val cLen = 40f
        val cx0 = left; val cy0 = top; val cx1 = right; val cy1 = bottom
        // 좌상
        canvas.drawLine(cx0, cy0 + cLen, cx0, cy0, cornerPaint)
        canvas.drawLine(cx0, cy0, cx0 + cLen, cy0, cornerPaint)
        // 우상
        canvas.drawLine(cx1 - cLen, cy0, cx1, cy0, cornerPaint)
        canvas.drawLine(cx1, cy0, cx1, cy0 + cLen, cornerPaint)
        // 좌하
        canvas.drawLine(cx0, cy1 - cLen, cx0, cy1, cornerPaint)
        canvas.drawLine(cx0, cy1, cx0 + cLen, cy1, cornerPaint)
        // 우하
        canvas.drawLine(cx1 - cLen, cy1, cx1, cy1, cornerPaint)
        canvas.drawLine(cx1, cy1 - cLen, cx1, cy1, cornerPaint)

        // 힌트 텍스트
        canvas.drawText("계약서를 프레임 안에 맞춰주세요", cx, bottom + 52f, hintPaint)
    }

    fun getGuideRectF(): RectF? {
        if (width == 0 || height == 0) return null
        val pw = width.toFloat()
        val ph = height.toFloat()
        val docW = pw * 0.85f
        val docH = docW * 1.35f
        val cx = pw / 2f
        val cy = ph / 2f - ph * 0.03f
        return RectF(cx - docW / 2f, cy - docH / 2f, cx + docW / 2f, cy + docH / 2f)
    }
}
