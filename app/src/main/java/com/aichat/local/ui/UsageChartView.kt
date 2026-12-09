package com.aichat.local.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.aichat.local.R
import com.aichat.local.data.UsageBucket

/**
 * 现代化圆角渐变柱状图（用于用量统计 24h / 周 / 月 / 总计趋势可视化）
 */
class UsageChartView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : View(ctx, attrs) {

    private var buckets: List<UsageBucket> = emptyList()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun setData(list: List<UsageBucket>) {
        buckets = list
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val textSecondary = ContextCompat.getColor(context, R.color.wx_text_secondary)
        val divider = ContextCompat.getColor(context, R.color.wx_divider)

        val padL = 12 * d
        val padR = 12 * d
        val padT = 18 * d
        val padB = 26 * d
        val chartW = (w - padL - padR).coerceAtLeast(1f)
        val chartH = (h - padT - padB).coerceAtLeast(1f)

        // 3 条柔和水平参考线
        gridPaint.color = divider
        gridPaint.strokeWidth = 0.8f * d
        for (i in 0..2) {
            val y = padT + chartH * i / 2f
            canvas.drawLine(padL, y, w - padR, y, gridPaint)
        }

        if (buckets.isEmpty() || buckets.all { it.tokens == 0L && it.calls == 0 }) {
            emptyPaint.color = textSecondary
            emptyPaint.textSize = 13 * d
            emptyPaint.textAlign = Paint.Align.CENTER
            canvas.drawText("当前时段暂无用量数据", w / 2f, padT + chartH / 2f + 4 * d, emptyPaint)
            return
        }

        val useTokens = buckets.any { it.tokens > 0L }
        val maxVal = buckets.maxOf { if (useTokens) it.tokens else it.calls.toLong() }.coerceAtLeast(1L)

        // 左上角峰值标注
        textPaint.color = textSecondary
        textPaint.textSize = 10.5f * d
        textPaint.textAlign = Paint.Align.LEFT
        val peakStr = if (useTokens) "峰值 ${formatShort(maxVal)} tok" else "峰值 $maxVal 次"
        canvas.drawText(peakStr, padL, 12 * d, textPaint)

        val n = buckets.size
        val step = chartW / n.toFloat()
        val barW = (step * 0.56f).coerceIn(3 * d, 22 * d)
        val radius = (barW / 2f).coerceAtMost(6 * d)
        val labelInterval = when {
            n <= 7 -> 1
            n <= 12 -> 2
            n <= 24 -> 4
            else -> 5
        }

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 10 * d

        val lightAccent = Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent))

        for (i in 0 until n) {
            val b = buckets[i]
            val v = if (useTokens) b.tokens else b.calls.toLong()
            val ratio = v.toFloat() / maxVal.toFloat()
            val barH = if (v > 0L) (chartH * ratio).coerceAtLeast(4 * d) else 2 * d
            val cx = padL + step * (i + 0.5f)
            val top = padT + chartH - barH
            val bottom = padT + chartH

            barPaint.shader = if (v > 0L) {
                LinearGradient(cx, top, cx, bottom, accent, lightAccent, Shader.TileMode.CLAMP)
            } else {
                null
            }
            if (v == 0L) barPaint.color = divider

            rect.set(cx - barW / 2f, top, cx + barW / 2f, bottom)
            canvas.drawRoundRect(rect, radius, radius, barPaint)

            if (i % labelInterval == 0 || i == n - 1) {
                canvas.drawText(b.label, cx, h - 6 * d, textPaint)
            }
        }
    }

    private fun formatShort(v: Long): String = when {
        v >= 1_000_000L -> String.format("%.1fM", v / 1_000_000.0)
        v >= 1_000L -> String.format("%.1fK", v / 1_000.0)
        else -> v.toString()
    }
}
