package com.aichat.local.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.aichat.local.R
import java.util.Calendar
import java.util.Locale

/**
 * 现代化主题配色日历选择器：
 * - 头部、选中圆点、今日边框、有数据日期指示点均严格跟随 ThemeManager 当前主题色
 * - 适配浅色与深色模式，替代生硬的原生 DatePickerDialog
 */
object ThemedDatePicker {

    fun show(
        ctx: Context,
        initialDate: String? = null,
        markedDates: Set<String> = emptySet(),
        onDateSelected: (String) -> Unit
    ) {
        val d = ctx.resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val accentSoft = ThemeManager.accentSoft()
        val surface = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)

        val cal = Calendar.getInstance()
        val todayStr = String.format(Locale.US, "%04d-%02d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
        var selectedStr = initialDate ?: todayStr
        initialDate?.split("-")?.takeIf { it.size == 3 }?.let { p ->
            val y = p[0].toIntOrNull()
            val m = p[1].toIntOrNull()
            if (y != null && m != null) {
                cal.set(Calendar.YEAR, y)
                cal.set(Calendar.MONTH, (m - 1).coerceIn(0, 11))
            }
        }
        cal.set(Calendar.DAY_OF_MONTH, 1)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 16f * d
                setColor(surface)
            }
            clipToOutline = true
        }

        // 顶部主题色头栏
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(accent)
            setPadding((20 * d).toInt(), (18 * d).toInt(), (20 * d).toInt(), (16 * d).toInt())
        }
        val tvHeaderSub = TextView(ctx).apply {
            text = "选择日期"
            textSize = 12f
            setTextColor(Color.parseColor("#CCFFFFFF"))
        }
        val tvHeaderDate = TextView(ctx).apply {
            text = selectedStr
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        header.addView(tvHeaderSub)
        header.addView(tvHeaderDate)
        root.addView(header)

        // 月份切换行
        val navRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
        }
        val btnPrev = TextView(ctx).apply {
            text = "‹"
            textSize = 22f
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            setPadding((14 * d).toInt(), (4 * d).toInt(), (14 * d).toInt(), (4 * d).toInt())
        }
        val tvMonth = TextView(ctx).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnNext = TextView(ctx).apply {
            text = "›"
            textSize = 22f
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            setPadding((14 * d).toInt(), (4 * d).toInt(), (14 * d).toInt(), (4 * d).toInt())
        }
        navRow.addView(btnPrev)
        navRow.addView(tvMonth)
        navRow.addView(btnNext)
        root.addView(navRow)

        // 星期头
        val weekRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
        }
        for (w in arrayOf("日", "一", "二", "三", "四", "五", "六")) {
            weekRow.addView(TextView(ctx).apply {
                text = w
                textSize = 12f
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        root.addView(weekRow)

        val grid = GridLayout(ctx).apply {
            columnCount = 7
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), (10 * d).toInt())
        }
        root.addView(grid)

        // 底部操作条
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding((16 * d).toInt(), (6 * d).toInt(), (16 * d).toInt(), (14 * d).toInt())
        }
        val btnToday = TextView(ctx).apply {
            text = "今天"
            textSize = 14f
            setTextColor(accent)
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
        }
        val btnCancel = TextView(ctx).apply {
            text = "取消"
            textSize = 14f
            setTextColor(textSecondary)
            setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
        }
        val btnOk = TextView(ctx).apply {
            text = "确定"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = ThemeManager.pillDrawable(accent, 18f, d)
            setPadding((18 * d).toInt(), (8 * d).toInt(), (18 * d).toInt(), (8 * d).toInt())
        }
        footer.addView(btnToday)
        footer.addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        footer.addView(btnCancel)
        footer.addView(btnOk)
        root.addView(footer)

        val dialog = AlertDialog.Builder(ctx).setView(root).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        fun renderMonth() {
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            tvMonth.text = "${year}年 ${month}月"
            grid.removeAllViews()

            val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1 // 0=Sun
            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            val cellH = (42 * d).toInt()

            for (i in 0 until firstDow) {
                grid.addView(View(ctx).apply {
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0
                        height = cellH
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    }
                })
            }
            for (day in 1..maxDay) {
                val dateKey = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
                val isSelected = dateKey == selectedStr
                val isToday = dateKey == todayStr
                val isMarked = dateKey in markedDates

                val cell = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = GridLayout.LayoutParams().apply {
                        width = 0
                        height = cellH
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    }
                }
                val tvDay = TextView(ctx).apply {
                    text = day.toString()
                    textSize = 14f
                    gravity = Gravity.CENTER
                    val sz = (32 * d).toInt()
                    layoutParams = LinearLayout.LayoutParams(sz, sz)
                    when {
                        isSelected -> {
                            setTextColor(Color.WHITE)
                            setTypeface(null, Typeface.BOLD)
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(accent)
                            }
                        }
                        isToday -> {
                            setTextColor(accent)
                            setTypeface(null, Typeface.BOLD)
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(accentSoft)
                            }
                        }
                        else -> setTextColor(textPrimary)
                    }
                }
                val dot = View(ctx).apply {
                    val ds = (4 * d).toInt()
                    layoutParams = LinearLayout.LayoutParams(ds, ds).apply { topMargin = (2 * d).toInt() }
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (isSelected) Color.WHITE else accent)
                    }
                    visibility = if (isMarked) View.VISIBLE else View.INVISIBLE
                }
                cell.addView(tvDay)
                cell.addView(dot)
                cell.setOnClickListener {
                    selectedStr = dateKey
                    tvHeaderDate.text = selectedStr
                    renderMonth()
                }
                grid.addView(cell)
            }
        }

        btnPrev.setOnClickListener { cal.add(Calendar.MONTH, -1); renderMonth() }
        btnNext.setOnClickListener { cal.add(Calendar.MONTH, 1); renderMonth() }
        btnToday.setOnClickListener {
            selectedStr = todayStr
            tvHeaderDate.text = selectedStr
            val now = Calendar.getInstance()
            cal.set(Calendar.YEAR, now.get(Calendar.YEAR))
            cal.set(Calendar.MONTH, now.get(Calendar.MONTH))
            cal.set(Calendar.DAY_OF_MONTH, 1)
            renderMonth()
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnOk.setOnClickListener {
            dialog.dismiss()
            onDateSelected(selectedStr)
        }

        renderMonth()
        dialog.show()
    }
}
