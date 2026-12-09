package com.aichat.local.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View

/**
 * 现代化交互式 HSV 调色板控件：
 * - 上方为 2D 饱和度(S) × 明度(V) 渐变色板
 * - 下方为全色谱色相(H) 滑动条
 */
class ColorPaletteView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var onColorChanged: ((Int) -> Unit)? = null

    private val hsv = floatArrayOf(240f, 0.70f, 0.90f)
    private val svRect = RectF()
    private val hueRect = RectF()

    private val svPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val huePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val thumbBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#55000000")
        style = Paint.Style.STROKE
        strokeWidth = 7f
    }
    private val thumbFill = Paint(Paint.ANTI_ALIAS_FLAG)

    private var draggingMode = 0 // 0=none, 1=sv, 2=hue

    fun setColor(color: Int) {
        Color.colorToHSV(color, hsv)
        rebuildSvShader()
        invalidate()
    }

    fun getColor(): Int = Color.HSVToColor(hsv)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val d = resources.displayMetrics.density
        val pad = 8f * d
        val hueH = 26f * d
        val gap = 14f * d
        svRect.set(pad, pad, w - pad, (h - pad - hueH - gap).coerceAtLeast(pad + 60f * d))
        hueRect.set(pad, svRect.bottom + gap, w - pad, svRect.bottom + gap + hueH)

        val rainbow = intArrayOf(
            Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN,
            Color.BLUE, Color.MAGENTA, Color.RED
        )
        huePaint.shader = LinearGradient(
            hueRect.left, hueRect.top, hueRect.right, hueRect.top,
            rainbow, null, Shader.TileMode.CLAMP
        )
        rebuildSvShader()
    }

    private fun rebuildSvShader() {
        if (svRect.width() <= 0f || svRect.height() <= 0f) return
        val pureHue = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        val satShader = LinearGradient(
            svRect.left, svRect.top, svRect.right, svRect.top,
            Color.WHITE, pureHue, Shader.TileMode.CLAMP
        )
        val valShader = LinearGradient(
            svRect.left, svRect.top, svRect.left, svRect.bottom,
            Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP
        )
        svPaint.shader = ComposeShader(satShader, valShader, PorterDuff.Mode.MULTIPLY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val d = resources.displayMetrics.density
        val r = 10f * d
        canvas.drawRoundRect(svRect, r, r, svPaint)
        canvas.drawRoundRect(hueRect, hueRect.height() / 2f, hueRect.height() / 2f, huePaint)

        // SV thumb
        val sx = svRect.left + hsv[1] * svRect.width()
        val sy = svRect.top + (1f - hsv[2]) * svRect.height()
        thumbFill.color = getColor()
        canvas.drawCircle(sx, sy, 10f * d, thumbFill)
        canvas.drawCircle(sx, sy, 10f * d, thumbBorder)
        canvas.drawCircle(sx, sy, 10f * d, thumbStroke)

        // Hue thumb
        val hx = hueRect.left + (hsv[0] / 360f) * hueRect.width()
        val hy = hueRect.centerY()
        thumbFill.color = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        canvas.drawCircle(hx, hy, 11f * d, thumbFill)
        canvas.drawCircle(hx, hy, 11f * d, thumbBorder)
        canvas.drawCircle(hx, hy, 11f * d, thumbStroke)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                draggingMode = when {
                    y >= hueRect.top - 24f -> 2
                    else -> 1
                }
                applyTouch(x, y)
            }
            MotionEvent.ACTION_MOVE -> applyTouch(x, y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggingMode = 0
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun applyTouch(x: Float, y: Float) {
        if (draggingMode == 1 && svRect.width() > 0f && svRect.height() > 0f) {
            hsv[1] = ((x - svRect.left) / svRect.width()).coerceIn(0f, 1f)
            hsv[2] = (1f - (y - svRect.top) / svRect.height()).coerceIn(0f, 1f)
        } else if (draggingMode == 2 && hueRect.width() > 0f) {
            hsv[0] = (((x - hueRect.left) / hueRect.width()).coerceIn(0f, 1f) * 360f).coerceIn(0f, 359.9f)
            rebuildSvShader()
        }
        invalidate()
        onColorChanged?.invoke(getColor())
    }
}
