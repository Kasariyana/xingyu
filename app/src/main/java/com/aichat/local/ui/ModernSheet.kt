package com.aichat.local.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.aichat.local.R

/**
 * 统一主题风格现代化弹窗与底部菜单组件（完全替代原生安卓 AlertDialog）：
 * - 自适应日/夜间模式与当前 ThemeManager 强调色
 * - 20dp 圆角卡片 / 底部 Sheet + 柔和拉条 + 主题色选中微光与对勾
 */
object ModernSheet {

    fun showSingleChoice(
        ctx: Context,
        title: String,
        items: Array<String>,
        checkedIndex: Int,
        onPick: (Int) -> Unit
    ) {
        val d = ctx.resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val sheetBg = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val dividerColor = ContextCompat.getColor(ctx, R.color.wx_divider)
        val selectedBg = blendColor(accent, sheetBg, 0.12f)

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(sheetBg)
                cornerRadii = floatArrayOf(20 * d, 20 * d, 20 * d, 20 * d, 0f, 0f, 0f, 0f)
            }
            setPadding(0, (10 * d).toInt(), 0, (14 * d).toInt())
        }

        addHandle(ctx, root, dividerColor, d)
        root.addView(TextView(ctx).apply {
            text = title
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            setPadding((20 * d).toInt(), (2 * d).toInt(), (20 * d).toInt(), (12 * d).toInt())
        })

        val listCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), 0, (14 * d).toInt(), (8 * d).toInt())
        }
        items.forEachIndexed { idx, label ->
            val selected = idx == checkedIndex
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((14 * d).toInt(), (13 * d).toInt(), (14 * d).toInt(), (13 * d).toInt())
                background = GradientDrawable().apply {
                    setColor(if (selected) selectedBg else Color.TRANSPARENT)
                    cornerRadius = 12 * d
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (4 * d).toInt() }
                setOnClickListener {
                    dlg.dismiss()
                    onPick(idx)
                }
            }
            row.addView(TextView(ctx).apply {
                text = label
                textSize = 14.5f
                setTextColor(if (selected) accent else textPrimary)
                if (selected) setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (selected) {
                row.addView(TextView(ctx).apply {
                    text = "✓"
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(accent)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginStart = (8 * d).toInt() }
                })
            }
            listCol.addView(row)
        }

        val maxListH = (ctx.resources.displayMetrics.heightPixels * 0.56f).toInt()
        if (items.size > 7) {
            val sv = ScrollView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxListH)
            }
            sv.addView(listCol)
            root.addView(sv)
        } else {
            root.addView(listCol)
        }

        addSheetCancel(ctx, root, dividerColor, textSecondary, d) { dlg.dismiss() }

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    fun showActionMenu(
        ctx: Context,
        title: String? = null,
        items: Array<String>,
        destructiveIndices: Set<Int> = emptySet(),
        onPick: (Int) -> Unit
    ) {
        val d = ctx.resources.displayMetrics.density
        val sheetBg = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val dividerColor = ContextCompat.getColor(ctx, R.color.wx_divider)
        val red = ContextCompat.getColor(ctx, R.color.wx_red)

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(sheetBg)
                cornerRadii = floatArrayOf(20 * d, 20 * d, 20 * d, 20 * d, 0f, 0f, 0f, 0f)
            }
            setPadding(0, (10 * d).toInt(), 0, (14 * d).toInt())
        }
        addHandle(ctx, root, dividerColor, d)
        if (!title.isNullOrBlank()) {
            root.addView(TextView(ctx).apply {
                text = title
                textSize = 13.5f
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                setPadding((20 * d).toInt(), (2 * d).toInt(), (20 * d).toInt(), (10 * d).toInt())
            })
        }

        val listCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        items.forEachIndexed { idx, label ->
            if (idx > 0 || !title.isNullOrBlank()) {
                listCol.addView(View(ctx).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.5f * d).toInt().coerceAtLeast(1)).apply {
                        marginStart = (18 * d).toInt()
                        marginEnd = (18 * d).toInt()
                    }
                })
            }
            val isDestructive = idx in destructiveIndices
            listCol.addView(TextView(ctx).apply {
                text = label
                textSize = 15.5f
                setTextColor(if (isDestructive) red else textPrimary)
                gravity = Gravity.CENTER
                setPadding((18 * d).toInt(), (15 * d).toInt(), (18 * d).toInt(), (15 * d).toInt())
                setOnClickListener {
                    dlg.dismiss()
                    onPick(idx)
                }
            })
        }
        val maxListH = (ctx.resources.displayMetrics.heightPixels * 0.58f).toInt()
        if (items.size > 8) {
            val sv = ScrollView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxListH)
            }
            sv.addView(listCol)
            root.addView(sv)
        } else {
            root.addView(listCol)
        }

        addSheetCancel(ctx, root, dividerColor, textSecondary, d) { dlg.dismiss() }

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    fun showConfirm(
        ctx: Context,
        title: String,
        message: String,
        positiveText: String = "确定",
        negativeText: String? = "取消",
        destructive: Boolean = false,
        onConfirm: () -> Unit
    ) {
        val d = ctx.resources.displayMetrics.density
        val accent = if (destructive) ContextCompat.getColor(ctx, R.color.wx_red) else ThemeManager.accent()
        val cardBg = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val cancelBg = ContextCompat.getColor(ctx, R.color.wx_bg)

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(cardBg)
                cornerRadius = 20 * d
            }
            setPadding((22 * d).toInt(), (22 * d).toInt(), (22 * d).toInt(), (18 * d).toInt())
        }
        root.addView(TextView(ctx).apply {
            text = title
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        root.addView(TextView(ctx).apply {
            text = message
            textSize = 14f
            setTextColor(textSecondary)
            setLineSpacing(3 * d, 1.05f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * d).toInt() }
        })

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (20 * d).toInt() }
        }
        if (!negativeText.isNullOrBlank()) {
            btnRow.addView(TextView(ctx).apply {
                text = negativeText
                textSize = 14f
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(cancelBg)
                    cornerRadius = 11 * d
                }
                layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                    marginEnd = (10 * d).toInt()
                }
                setOnClickListener { dlg.dismiss() }
            })
        }
        btnRow.addView(TextView(ctx).apply {
            text = positiveText
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = ThemeManager.pillDrawable(accent, 11f, d)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f)
            setOnClickListener {
                dlg.dismiss()
                onConfirm()
            }
        })
        root.addView(btnRow)
        ThemeManager.applyToView(root)

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((ctx.resources.displayMetrics.widthPixels * 0.86f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    fun showCustomView(
        ctx: Context,
        title: String,
        contentView: View,
        positiveText: String = "保存",
        negativeText: String? = "取消",
        neutralText: String? = null,
        onNeutral: (() -> Unit)? = null,
        onConfirm: () -> Unit
    ): Dialog {
        val d = ctx.resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val cardBg = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val cancelBg = ContextCompat.getColor(ctx, R.color.wx_bg)

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(cardBg)
                cornerRadius = 20 * d
            }
            setPadding((20 * d).toInt(), (20 * d).toInt(), (20 * d).toInt(), (18 * d).toInt())
        }
        root.addView(TextView(ctx).apply {
            text = title
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        })
        val maxContentH = (ctx.resources.displayMetrics.heightPixels * 0.55f).toInt()
        val contentSlot = object : android.widget.FrameLayout(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val mode = View.MeasureSpec.getMode(heightMeasureSpec)
                val size = View.MeasureSpec.getSize(heightMeasureSpec)
                val cappedH = if (mode == View.MeasureSpec.UNSPECIFIED) {
                    View.MeasureSpec.makeMeasureSpec(maxContentH, View.MeasureSpec.AT_MOST)
                } else {
                    View.MeasureSpec.makeMeasureSpec(minOf(size, maxContentH), mode)
                }
                super.onMeasure(widthMeasureSpec, cappedH)
            }
        }
        val childLp = contentView.layoutParams ?: ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        contentSlot.addView(contentView, android.widget.FrameLayout.LayoutParams(childLp.width, childLp.height))
        root.addView(
            contentSlot,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (18 * d).toInt() }
        }
        if (!neutralText.isNullOrBlank()) {
            btnRow.addView(TextView(ctx).apply {
                text = neutralText
                textSize = 13.5f
                setTextColor(accent)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(blendColor(accent, cardBg, 0.12f))
                    cornerRadius = 11 * d
                }
                layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                    marginEnd = (8 * d).toInt()
                }
                setOnClickListener {
                    dlg.dismiss()
                    onNeutral?.invoke()
                }
            })
        }
        if (!negativeText.isNullOrBlank()) {
            btnRow.addView(TextView(ctx).apply {
                text = negativeText
                textSize = 14f
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(cancelBg)
                    cornerRadius = 11 * d
                }
                layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                    marginEnd = (8 * d).toInt()
                }
                setOnClickListener { dlg.dismiss() }
            })
        }
        btnRow.addView(TextView(ctx).apply {
            text = positiveText
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = ThemeManager.pillDrawable(accent, 11f, d)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f)
            setOnClickListener {
                dlg.dismiss()
                onConfirm()
            }
        })
        root.addView(btnRow)
        ThemeManager.applyToView(root)

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((ctx.resources.displayMetrics.widthPixels * 0.88f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dlg.show()
        return dlg
    }

    /**
     * 统一主题风格的多行提示词编辑弹窗（支持恢复默认）。
     */
    fun showPromptEditor(
        ctx: Context,
        title: String,
        currentText: String,
        defaultText: String,
        hint: String = "输入自定义提示词...",
        onSave: (String) -> Unit
    ) {
        val d = ctx.resources.displayMetrics.density
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val et = android.widget.EditText(ctx).apply {
            setText(currentText)
            this.hint = hint
            gravity = Gravity.TOP or Gravity.START
            setBackgroundResource(R.drawable.bg_input_box)
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            textSize = 13f
            setLineSpacing(3 * d, 1.05f)
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_ALWAYS
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (ctx.resources.displayMetrics.heightPixels * 0.42f).toInt()
            )
        }
        showCustomView(
            ctx = ctx,
            title = title,
            contentView = et,
            positiveText = "保存",
            negativeText = "取消",
            neutralText = "恢复默认",
            onNeutral = { onSave(defaultText) }
        ) {
            onSave(et.text.toString().trim().ifEmpty { defaultText })
        }
    }

    private fun addHandle(ctx: Context, root: LinearLayout, dividerColor: Int, d: Float) {
        root.addView(View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(dividerColor)
                cornerRadius = 2 * d
            }
            layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (4 * d).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (12 * d).toInt()
            }
        })
    }

    private fun addSheetCancel(
        ctx: Context,
        root: LinearLayout,
        dividerColor: Int,
        textSecondary: Int,
        d: Float,
        onClick: () -> Unit
    ) {
        root.addView(View(ctx).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.6f * d).toInt().coerceAtLeast(1)).apply {
                topMargin = (4 * d).toInt()
            }
        })
        root.addView(TextView(ctx).apply {
            text = "取消"
            textSize = 15f
            setTextColor(textSecondary)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (46 * d).toInt())
            setOnClickListener { onClick() }
        })
    }

    private fun blendColor(fg: Int, bg: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(fg) * ratio + Color.red(bg) * inv).toInt().coerceIn(0, 255)
        val g = (Color.green(fg) * ratio + Color.green(bg) * inv).toInt().coerceIn(0, 255)
        val b = (Color.blue(fg) * ratio + Color.blue(bg) * inv).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}
