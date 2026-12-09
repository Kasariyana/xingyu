package com.aichat.local.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import java.io.File
import kotlin.math.abs

object AvatarHelper {
    private val PALETTE = intArrayOf(
        0xFF4F46E5.toInt(), 0xFF06B6D4.toInt(), 0xFF07C160.toInt(),
        0xFFFA9D3B.toInt(), 0xFF9C27B0.toInt(), 0xFF009688.toInt(),
        0xFFE91E63.toInt(), 0xFF3B82F6.toInt()
    )

    fun load(iv: ImageView, seed: String, name: String, path: String?, radiusDp: Int = 6) {
        val radiusPx = (radiusDp * iv.resources.displayMetrics.density).toInt()
        if (!path.isNullOrBlank() && File(path).exists()) {
            Glide.with(iv)
                .load(File(path))
                .transform(CenterCrop(), RoundedCorners(radiusPx))
                .into(iv)
            return
        }
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = PALETTE[abs(seed.hashCode()) % PALETTE.size]
        }
        val r = size * 0.14f
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), r, r, bg)
        val label = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "A"
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 0.48f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val fm = tp.fontMetrics
        val cy = size / 2f - (fm.ascent + fm.descent) / 2f
        c.drawText(label, size / 2f, cy, tp)
        iv.setImageBitmap(bmp)
    }
}
