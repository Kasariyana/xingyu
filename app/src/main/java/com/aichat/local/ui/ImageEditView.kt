package com.aichat.local.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * 微信风格图片编辑视图：
 * - 支持双指缩放与单指拖动
 * - 支持 1:1 头像裁剪框（暗色遮罩 + 九宫格 + 四角高亮）
 * - 支持多色画笔涂鸦与撤销、90°旋转
 */
class ImageEditView @JvmOverloads constructor(
    ctx: Context,
    attrs: AttributeSet? = null
) : View(ctx, attrs) {

    data class Stroke(val path: Path, val color: Int, val width: Float)

    private var srcBitmap: Bitmap? = null
    private val imgMatrix = Matrix()
    private val invMatrix = Matrix()
    private val strokes = mutableListOf<Stroke>()
    private var curStroke: Stroke? = null

    var cropSquareEnabled: Boolean = false
        set(value) {
            field = value
            fitImage()
            invalidate()
        }

    var doodleEnabled: Boolean = false
    var doodleColor: Int = Color.parseColor("#FA5151")
    var doodleWidth: Float = 12f

    private val cropRect = RectF()
    private val lastTouch = PointF()
    private var isDragging = false

    private val dimPaint = Paint().apply { color = Color.parseColor("#AA000000") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 7f
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 1.2f
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val scaleDetector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (doodleEnabled) return false
            val f = detector.scaleFactor.coerceIn(0.8f, 1.25f)
            imgMatrix.postScale(f, f, detector.focusX, detector.focusY)
            invalidate()
            return true
        }
    })

    private var originalBitmap: Bitmap? = null

    fun setBitmap(bmp: Bitmap) {
        originalBitmap = bmp
        srcBitmap = bmp
        strokes.clear()
        fitImage()
        invalidate()
    }

    fun rotate90() {
        val bmp = srcBitmap ?: return
        val m = Matrix().apply { postRotate(90f) }
        srcBitmap = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        strokes.clear()
        fitImage()
        invalidate()
    }

    fun flipHorizontal() {
        val bmp = srcBitmap ?: return
        val m = Matrix().apply { postScale(-1f, 1f, bmp.width / 2f, bmp.height / 2f) }
        srcBitmap = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        strokes.clear()
        fitImage()
        invalidate()
    }

    fun undoStroke(): Boolean {
        if (strokes.isEmpty()) return false
        strokes.removeAt(strokes.lastIndex)
        invalidate()
        return true
    }

    fun resetAll() {
        originalBitmap?.let { srcBitmap = it }
        strokes.clear()
        fitImage()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val side = min(w, h) * 0.82f
        val left = (w - side) / 2f
        val top = (h - side) / 2f
        cropRect.set(left, top, left + side, top + side)
        fitImage()
    }

    private fun fitImage() {
        val bmp = srcBitmap ?: return
        if (width == 0 || height == 0) return
        imgMatrix.reset()
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val scale = if (cropSquareEnabled && cropRect.width() > 0f) {
            max(cropRect.width() / bw, cropRect.height() / bh)
        } else {
            min(width / bw, height / bh)
        }
        val dx = (width - bw * scale) / 2f
        val dy = (height - bh * scale) / 2f
        imgMatrix.postScale(scale, scale)
        imgMatrix.postTranslate(dx, dy)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (doodleEnabled) {
            imgMatrix.invert(invMatrix)
            val pt = floatArrayOf(event.x, event.y)
            invMatrix.mapPoints(pt)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val values = FloatArray(9)
                    imgMatrix.getValues(values)
                    val curScale = max(0.2f, values[Matrix.MSCALE_X])
                    val p = Path().apply { moveTo(pt[0], pt[1]) }
                    curStroke = Stroke(p, doodleColor, doodleWidth / curScale).also { strokes.add(it) }
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> {
                    curStroke?.path?.lineTo(pt[0], pt[1])
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    curStroke = null
                }
            }
            return true
        }

        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouch.set(event.x, event.y)
                isDragging = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    imgMatrix.postTranslate(event.x - lastTouch.x, event.y - lastTouch.y)
                    lastTouch.set(event.x, event.y)
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        val bmp = srcBitmap ?: return

        canvas.save()
        canvas.concat(imgMatrix)
        canvas.drawBitmap(bmp, 0f, 0f, null)
        for (s in strokes) {
            strokePaint.color = s.color
            strokePaint.strokeWidth = s.width
            canvas.drawPath(s.path, strokePaint)
        }
        canvas.restore()

        if (cropSquareEnabled && cropRect.width() > 0f) {
            // 暗色遮罩
            canvas.drawRect(0f, 0f, width.toFloat(), cropRect.top, dimPaint)
            canvas.drawRect(0f, cropRect.bottom, width.toFloat(), height.toFloat(), dimPaint)
            canvas.drawRect(0f, cropRect.top, cropRect.left, cropRect.bottom, dimPaint)
            canvas.drawRect(cropRect.right, cropRect.top, width.toFloat(), cropRect.bottom, dimPaint)

            // 框线与九宫格
            canvas.drawRect(cropRect, borderPaint)
            val thirdW = cropRect.width() / 3f
            val thirdH = cropRect.height() / 3f
            for (i in 1..2) {
                canvas.drawLine(cropRect.left + thirdW * i, cropRect.top, cropRect.left + thirdW * i, cropRect.bottom, gridPaint)
                canvas.drawLine(cropRect.left, cropRect.top + thirdH * i, cropRect.right, cropRect.top + thirdH * i, gridPaint)
            }
            // 四角加粗角标
            val cLen = 36f
            canvas.drawLine(cropRect.left, cropRect.top, cropRect.left + cLen, cropRect.top, cornerPaint)
            canvas.drawLine(cropRect.left, cropRect.top, cropRect.left, cropRect.top + cLen, cornerPaint)
            canvas.drawLine(cropRect.right - cLen, cropRect.top, cropRect.right, cropRect.top, cornerPaint)
            canvas.drawLine(cropRect.right, cropRect.top, cropRect.right, cropRect.top + cLen, cornerPaint)
            canvas.drawLine(cropRect.left, cropRect.bottom, cropRect.left + cLen, cropRect.bottom, cornerPaint)
            canvas.drawLine(cropRect.left, cropRect.bottom - cLen, cropRect.left, cropRect.bottom, cornerPaint)
            canvas.drawLine(cropRect.right - cLen, cropRect.bottom, cropRect.right, cropRect.bottom, cornerPaint)
            canvas.drawLine(cropRect.right, cropRect.bottom - cLen, cropRect.right, cropRect.bottom, cornerPaint)
        }
    }

    /**
     * 导出最终结果图：
     * - 1:1 裁剪模式：按裁剪框输出高清正方形图（最大 768x768）
     * - 原图编辑模式：在原图上叠加所有涂鸦并输出（最长边限制 1600px）
     */
    fun exportResult(): Bitmap? {
        val bmp = srcBitmap ?: return null
        if (cropSquareEnabled && cropRect.width() > 0f) {
            val outSize = 768
            val out = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawColor(Color.BLACK)
            val scaleToOut = outSize / cropRect.width()
            val m = Matrix(imgMatrix)
            m.postTranslate(-cropRect.left, -cropRect.top)
            m.postScale(scaleToOut, scaleToOut)
            c.concat(m)
            c.drawBitmap(bmp, 0f, 0f, null)
            for (s in strokes) {
                strokePaint.color = s.color
                strokePaint.strokeWidth = s.width
                c.drawPath(s.path, strokePaint)
            }
            return out
        }

        val maxSide = 1600f
        val scale = min(1f, maxSide / max(bmp.width, bmp.height).toFloat())
        val outW = (bmp.width * scale).toInt().coerceAtLeast(1)
        val outH = (bmp.height * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.scale(scale, scale)
        c.drawBitmap(bmp, 0f, 0f, null)
        for (s in strokes) {
            strokePaint.color = s.color
            strokePaint.strokeWidth = s.width
            c.drawPath(s.path, strokePaint)
        }
        return out
    }
}
