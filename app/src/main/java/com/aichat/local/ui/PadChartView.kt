package com.aichat.local.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.aichat.local.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 现代化 PAD 三维情绪雷达图：
 * - 三个维度：愉悦度 (P, 顶) / 唤醒度 (A, 右下) / 支配度 (D, 左下)，范围 [-1, +1] 映射到 [0.15, 1.0] 半径
 * - 虚线轮廓：角色性格基线
 * - 主题色半透明填充 + 实线描边 + 发光顶点：当前实时情绪
 */
class PadChartView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : View(ctx, attrs) {

    var curP: Float = 0.2f
    var curA: Float = 0.0f
    var curD: Float = 0.0f

    var baseP: Float = 0.2f
    var baseA: Float = 0.0f
    var baseD: Float = 0.0f

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val baseStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val curFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val curStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.WHITE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    fun updateValues(p: Float, a: Float, d: Float, bp: Float, ba: Float, bd: Float) {
        curP = p.coerceIn(-1f, 1f)
        curA = a.coerceIn(-1f, 1f)
        curD = d.coerceIn(-1f, 1f)
        baseP = bp.coerceIn(-1f, 1f)
        baseA = ba.coerceIn(-1f, 1f)
        baseD = bd.coerceIn(-1f, 1f)
        invalidate()
    }

    private fun norm(v: Float): Float = 0.18f + ((v.coerceIn(-1f, 1f) + 1f) / 2f) * 0.82f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dens = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f + 10f * dens
        val radius = min(width, height) * 0.34f
        if (radius <= 0f) return

        val accent = ThemeManager.accent()
        val divider = ContextCompat.getColor(context, R.color.wx_divider)
        val textPrimary = ContextCompat.getColor(context, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(context, R.color.wx_text_secondary)

        gridPaint.color = divider
        axisPaint.color = divider
        baseStrokePaint.color = textSecondary
        curFillPaint.color = (accent and 0x00FFFFFF) or 0x38000000
        curStrokePaint.color = accent
        dotPaint.color = accent
        labelPaint.color = textPrimary
        labelPaint.textSize = 13f * dens
        valPaint.color = accent
        valPaint.textSize = 11f * dens

        // 三个轴角度：-90° (愉悦 P), 30° (唤醒 A), 150° (支配 D)
        val angles = doubleArrayOf(-Math.PI / 2.0, Math.PI / 6.0, 5.0 * Math.PI / 6.0)

        fun pt(angle: Double, r: Float): Pair<Float, Float> =
            (cx + (cos(angle) * r).toFloat()) to (cy + (sin(angle) * r).toFloat())

        // 同心三角网格 (4 层)
        for (lvl in 1..4) {
            val r = radius * (lvl / 4f)
            val path = Path()
            for (i in 0..2) {
                val (x, y) = pt(angles[i], r)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            canvas.drawPath(path, gridPaint)
        }

        // 三条坐标轴
        for (i in 0..2) {
            val (x, y) = pt(angles[i], radius)
            canvas.drawLine(cx, cy, x, y, axisPaint)
        }

        // 性格基线虚线三角
        val baseVals = floatArrayOf(norm(baseP), norm(baseA), norm(baseD))
        val basePath = Path()
        for (i in 0..2) {
            val (x, y) = pt(angles[i], radius * baseVals[i])
            if (i == 0) basePath.moveTo(x, y) else basePath.lineTo(x, y)
        }
        basePath.close()
        canvas.drawPath(basePath, baseStrokePaint)

        // 当前实时情绪多边形
        val curVals = floatArrayOf(norm(curP), norm(curA), norm(curD))
        val curPath = Path()
        val pts = Array(3) { i -> pt(angles[i], radius * curVals[i]) }
        for (i in 0..2) {
            if (i == 0) curPath.moveTo(pts[i].first, pts[i].second)
            else curPath.lineTo(pts[i].first, pts[i].second)
        }
        curPath.close()
        canvas.drawPath(curPath, curFillPaint)
        canvas.drawPath(curPath, curStrokePaint)

        // 三个顶点圆点
        for ((x, y) in pts) {
            canvas.drawCircle(x, y, 6f * dens, dotPaint)
            canvas.drawCircle(x, y, 6f * dens, dotRingPaint)
        }

        // 顶点标签与实时数值
        val titles = arrayOf("愉悦度 P", "唤醒度 A", "支配度 D")
        val rawVals = floatArrayOf(curP, curA, curD)
        val labelOffsets = arrayOf(
            0f to (-radius - 28f * dens),
            (radius * 0.92f + 26f * dens) to (radius * 0.56f + 16f * dens),
            (-radius * 0.92f - 26f * dens) to (radius * 0.56f + 16f * dens)
        )
        for (i in 0..2) {
            val lx = cx + labelOffsets[i].first
            val ly = cy + labelOffsets[i].second
            canvas.drawText(titles[i], lx, ly, labelPaint)
            canvas.drawText(String.format("%+.2f", rawVals[i]), lx, ly + 15f * dens, valPaint)
        }
    }
}
