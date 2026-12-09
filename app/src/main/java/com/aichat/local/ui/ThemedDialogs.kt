package com.aichat.local.ui

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.aichat.local.R
import com.aichat.local.ai.LlmClient
import com.aichat.local.ai.LlmMessage
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.Character
import com.aichat.local.model.ProviderKind
import io.noties.markwon.Markwon
import java.io.File
import java.util.concurrent.Executors

/**
 * 统一主题风格现代化弹窗（自适应日/夜间模式与当前 ThemeManager 主题强调色）
 */
object ThemedDialogs {

    const val GITHUB_REPO_URL = "https://github.com/kasariyana/xingyu"

    fun showAboutDialog(ctx: Context) {
        val d = ctx.resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val cardBg = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val softBoxBg = blendColor(accent, cardBg, 0.10f)
        val headerBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(accent, darkenColor(accent, 0.82f))
        ).apply {
            cornerRadii = floatArrayOf(20 * d, 20 * d, 20 * d, 20 * d, 0f, 0f, 0f, 0f)
        }

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(cardBg)
                cornerRadius = 20 * d
            }
            clipToOutline = true
        }

        // 顶部主题色渐变头图
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = headerBg
            setPadding((22 * d).toInt(), (24 * d).toInt(), (22 * d).toInt(), (20 * d).toInt())
        }
        val iconFrame = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams((62 * d).toInt(), (62 * d).toInt())
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 16 * d
            }
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            elevation = 4 * d
            val pad = (2.5f * d).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val icon = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_launcher_app)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 13.5f * d
            }
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }
        iconFrame.addView(icon)
        val titleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * d).toInt() }
        }
        val tvTitle = TextView(ctx).apply {
            text = "星语"
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        }
        val tvVer = TextView(ctx).apply {
            text = "v1.4.0"
            setTextColor(Color.WHITE)
            textSize = 11f
            setPadding((8 * d).toInt(), (2 * d).toInt(), (8 * d).toInt(), (2 * d).toInt())
            background = GradientDrawable().apply {
                setColor(0x38FFFFFF)
                cornerRadius = 10 * d
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (8 * d).toInt() }
        }
        titleRow.addView(tvTitle)
        titleRow.addView(tvVer)

        val tvSlogan = TextView(ctx).apply {
            text = "住在你手机里的温柔陪伴"
            setTextColor(0xE6FFFFFF.toInt())
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4 * d).toInt() }
        }
        header.addView(iconFrame)
        header.addView(titleRow)
        header.addView(tvSlogan)
        root.addView(header)

        // 正文内容区
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((22 * d).toInt(), (18 * d).toInt(), (22 * d).toInt(), (18 * d).toInt())
        }
        val tvDesc = TextView(ctx).apply {
            text = "在这里，每一位伙伴都有自己的性格、心情、每日作息与星圈日常。TA 会记住你提过的小事，在忙碌后给你回信，在安静的夜里陪你聊聊心事，也会用声音和画面和你分享生活中的点滴瞬间。\n\n所有对话与回忆都安静地保存在你的手机本地，只属于你和 TA。"
            setTextColor(textPrimary)
            textSize = 13.5f
            setLineSpacing(4 * d, 1.0f)
        }
        body.addView(tvDesc)

        // 署名与 GitHub 卡片
        val metaCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(softBoxBg)
                cornerRadius = 12 * d
            }
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (14 * d).toInt() }
        }
        val tvAuthor = TextView(ctx).apply {
            text = "作者  ·  kasariyana"
            setTextColor(textPrimary)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        }
        val tvRepo = TextView(ctx).apply {
            text = "GitHub：$GITHUB_REPO_URL"
            setTextColor(accent)
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * d).toInt() }
            setOnClickListener {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_REPO_URL)))
                } catch (_: Exception) {
                    Toast.makeText(ctx, "无法打开浏览器，已复制仓库链接", Toast.LENGTH_SHORT).show()
                    copyText(ctx, GITHUB_REPO_URL)
                }
            }
            setOnLongClickListener {
                copyText(ctx, GITHUB_REPO_URL)
                Toast.makeText(ctx, "已复制 GitHub 链接", Toast.LENGTH_SHORT).show()
                true
            }
        }
        val tvRepoTip = TextView(ctx).apply {
            text = "点击访问开源仓库，长按可复制链接"
            setTextColor(textSecondary)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (2 * d).toInt() }
        }
        metaCard.addView(tvAuthor)
        metaCard.addView(tvRepo)
        metaCard.addView(tvRepoTip)
        body.addView(metaCard)

        // 底部关闭按钮
        val btnOk = TextView(ctx).apply {
            text = "我知道了"
            setTextColor(Color.WHITE)
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = ThemeManager.pillDrawable(accent, 12f, d)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (44 * d).toInt()
            ).apply { topMargin = (16 * d).toInt() }
            setOnClickListener { dlg.dismiss() }
        }
        body.addView(btnOk)
        root.addView(body)

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((ctx.resources.displayMetrics.widthPixels * 0.86f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    fun showImageProviderMissingDialog(
        ctx: Context,
        message: String = "开启图片生成功能需要先配置一个图像 API 供应商，配置完成后即可随时生成画面。",
        onGoConfig: () -> Unit
    ) {
        val d = ctx.resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val cardBg = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val softCircleBg = blendColor(accent, cardBg, 0.14f)
        val cancelBg = ContextCompat.getColor(ctx, R.color.wx_bg)

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(cardBg)
                cornerRadius = 20 * d
            }
            setPadding((22 * d).toInt(), (24 * d).toInt(), (22 * d).toInt(), (20 * d).toInt())
        }

        // 顶部主题色圆形图标徽章
        val iconBadge = TextView(ctx).apply {
            text = "🎨"
            textSize = 26f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(softCircleBg)
            }
            layoutParams = LinearLayout.LayoutParams((56 * d).toInt(), (56 * d).toInt())
        }
        val tvTitle = TextView(ctx).apply {
            text = "尚未配置生图服务"
            setTextColor(textPrimary)
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (14 * d).toInt() }
        }
        val tvMsg = TextView(ctx).apply {
            text = message
            setTextColor(textSecondary)
            textSize = 13.5f
            gravity = Gravity.CENTER
            setLineSpacing(3 * d, 1.0f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * d).toInt() }
        }

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (20 * d).toInt() }
        }
        val btnCancel = TextView(ctx).apply {
            text = "暂不配置"
            setTextColor(textSecondary)
            textSize = 14f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(cancelBg)
                cornerRadius = 11 * d
            }
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply {
                marginEnd = (10 * d).toInt()
            }
            setOnClickListener { dlg.dismiss() }
        }
        val btnGo = TextView(ctx).apply {
            text = "前去配置"
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = ThemeManager.pillDrawable(accent, 11f, d)
            layoutParams = LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f)
            setOnClickListener {
                dlg.dismiss()
                onGoConfig()
            }
        }
        btnRow.addView(btnCancel)
        btnRow.addView(btnGo)

        root.addView(iconBadge)
        root.addView(tvTitle)
        root.addView(tvMsg)
        root.addView(btnRow)

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((ctx.resources.displayMetrics.widthPixels * 0.84f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    private fun copyText(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("text", text))
    }

    private val ioExec = Executors.newSingleThreadExecutor()

    /**
     * 超长文本全文阅读弹窗：
     * - 自适应日/夜间模式与主题配色，Markdown 渲染 + 自由选中复制
     * - 右下角三点小图标，点击弹出仿聊天「+」面板风格菜单：保存为文本文件（LLM 自动总结文件名）/ 复制全文
     */
    fun showLongTextReaderDialog(
        ctx: Context,
        fullText: String,
        character: Character?,
        markwon: Markwon
    ) {
        val d = ctx.resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val cardBg = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val dividerColor = ContextCompat.getColor(ctx, R.color.wx_divider)
        val softChipBg = blendColor(accent, cardBg, 0.12f)

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val frame = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                setColor(cardBg)
                cornerRadius = 20 * d
            }
            clipToOutline = true
        }

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((18 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        }
        topBar.addView(TextView(ctx).apply {
            text = "全文阅读"
            textSize = 16.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        topBar.addView(TextView(ctx).apply {
            text = "${fullText.length} 字"
            textSize = 11.5f
            setTextColor(accent)
            setPadding((8 * d).toInt(), (2 * d).toInt(), (8 * d).toInt(), (2 * d).toInt())
            background = GradientDrawable().apply {
                setColor(softChipBg)
                cornerRadius = 10 * d
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (8 * d).toInt() }
        })
        topBar.addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        topBar.addView(TextView(ctx).apply {
            text = "关闭"
            textSize = 14f
            setTextColor(textSecondary)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
            setOnClickListener { dlg.dismiss() }
        })
        col.addView(topBar)

        col.addView(View(ctx).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.6f * d).toInt().coerceAtLeast(1))
        })

        val sv = ScrollView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isVerticalScrollBarEnabled = true
        }
        val tvBody = TextView(ctx).apply {
            textSize = 15f
            setTextColor(textPrimary)
            setLineSpacing(5 * d, 1.08f)
            setTextIsSelectable(true)
            setPadding((18 * d).toInt(), (14 * d).toInt(), (18 * d).toInt(), (68 * d).toInt())
        }
        markwon.setMarkdown(tvBody, fullText)
        sv.addView(tvBody)
        col.addView(sv)
        frame.addView(col)

        val btnMore = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_more)
            setColorFilter(Color.WHITE)
            setPadding((9 * d).toInt(), (9 * d).toInt(), (9 * d).toInt(), (9 * d).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accent)
            }
            elevation = 4 * d
            layoutParams = FrameLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt(), Gravity.BOTTOM or Gravity.END).apply {
                marginEnd = (16 * d).toInt()
                bottomMargin = (16 * d).toInt()
            }
            setOnClickListener {
                showLongTextActionSheet(ctx, fullText, character)
            }
        }
        frame.addView(btnMore)

        dlg.setContentView(frame)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                (ctx.resources.displayMetrics.widthPixels * 0.92f).toInt(),
                (ctx.resources.displayMetrics.heightPixels * 0.80f).toInt()
            )
        }
        dlg.show()
    }

    private fun showLongTextActionSheet(ctx: Context, fullText: String, character: Character?) {
        val d = ctx.resources.displayMetrics.density
        val sheetBg = ContextCompat.getColor(ctx, R.color.wx_input_bar_bg)
        val itemBg = ContextCompat.getColor(ctx, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(ctx, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(ctx, R.color.wx_text_secondary)
        val iconTint = ContextCompat.getColor(ctx, R.color.wx_icon_tint)
        val dividerColor = ContextCompat.getColor(ctx, R.color.wx_divider)

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(sheetBg)
                cornerRadii = floatArrayOf(20 * d, 20 * d, 20 * d, 20 * d, 0f, 0f, 0f, 0f)
            }
            setPadding(0, (10 * d).toInt(), 0, (16 * d).toInt())
        }

        val handle = View(ctx).apply {
            background = GradientDrawable().apply {
                setColor(dividerColor)
                cornerRadius = 2 * d
            }
            layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (4 * d).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (14 * d).toInt()
            }
        }
        root.addView(handle)

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding((16 * d).toInt(), (4 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
        }

        fun addGridAction(iconRes: Int, label: String, onClick: () -> Unit) {
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    dlg.dismiss()
                    onClick()
                }
            }
            val tile = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams((58 * d).toInt(), (58 * d).toInt())
                background = GradientDrawable().apply {
                    setColor(itemBg)
                    cornerRadius = 14 * d
                }
            }
            val iv = ImageView(ctx).apply {
                setImageResource(iconRes)
                setColorFilter(iconTint)
                layoutParams = FrameLayout.LayoutParams((26 * d).toInt(), (26 * d).toInt(), Gravity.CENTER)
            }
            tile.addView(iv)
            val tv = TextView(ctx).apply {
                text = label
                textSize = 12f
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (8 * d).toInt() }
            }
            col.addView(tile)
            col.addView(tv)
            row.addView(col)
        }

        addGridAction(R.drawable.ic_save_local, "保存为文本文件") {
            saveLongTextWithAutoTitle(ctx.applicationContext, fullText, character)
        }
        addGridAction(R.drawable.ic_file, "复制全文") {
            copyText(ctx, fullText)
            Toast.makeText(ctx, "已复制全文", Toast.LENGTH_SHORT).show()
        }

        root.addView(row)
        root.addView(View(ctx).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.6f * d).toInt().coerceAtLeast(1))
        })
        root.addView(TextView(ctx).apply {
            text = "取消"
            textSize = 15f
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * d).toInt())
            setOnClickListener { dlg.dismiss() }
        })

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    private fun saveLongTextWithAutoTitle(appCtx: Context, fullText: String, character: Character?) {
        val main = Handler(Looper.getMainLooper())
        Toast.makeText(appCtx, "正在自动生成标题并保存...", Toast.LENGTH_SHORT).show()
        ioExec.execute {
            val title = generateAutoTitle(appCtx, fullText, character)
            val fileName = "$title.txt"
            val resultMsg = try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val cv = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/XingYu")
                    }
                    val uri = appCtx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                        ?: throw RuntimeException("无法创建下载文件")
                    appCtx.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(fullText.toByteArray(Charsets.UTF_8))
                    }
                    "已保存：$fileName（下载/XingYu）"
                } else {
                    val dir = File(appCtx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "XingYu").apply { mkdirs() }
                    val f = File(dir, fileName)
                    f.writeText(fullText, Charsets.UTF_8)
                    "已保存：${f.name}"
                }
            } catch (e: Exception) {
                "保存失败：${e.message}"
            }
            main.post {
                Toast.makeText(appCtx, resultMsg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun generateAutoTitle(ctx: Context, fullText: String, character: Character?): String {
        val db = AppDatabase.get(ctx)
        val llm = if (character != null) {
            db.resolveProviderSpec(character.llmProviderId, ProviderKind.LLM)
        } else {
            db.getDefaultProvider(ProviderKind.LLM)
        }
        val rawTitle = if (llm != null && llm.baseUrl.isNotBlank()) {
            val prompt = "请为下面这段文本提炼一个简短准确的文件名标题（4~16字，不要书名号、不要标点符号、不要扩展名，只直接输出标题文本）：\n\n${fullText.take(1500)}"
            LlmClient.chat(
                llm,
                listOf(LlmMessage("user", prompt)),
                temperatureOverride = 0.2f,
                maxTokensOverride = 48
            ).getOrNull()?.trim()
        } else null

        val cleaned = sanitizeFileName(rawTitle.orEmpty())
        if (cleaned.length >= 2) return cleaned

        val firstLine = fullText.lineSequence()
            .map { it.trim().trimStart('#', '*', '-', '>', ' ') }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        return sanitizeFileName(firstLine).take(16).ifBlank { "星语长文_${System.currentTimeMillis() % 100000}" }
    }

    private fun sanitizeFileName(s: String): String {
        return s.replace(Regex("[\\\\/:*?\"<>|\\r\\n《》【】「」『』#`]+"), "")
            .replace(Regex("\\.txt$", RegexOption.IGNORE_CASE), "")
            .trim()
            .take(24)
    }

    private fun blendColor(fg: Int, bg: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(fg) * ratio + Color.red(bg) * inv).toInt().coerceIn(0, 255)
        val g = (Color.green(fg) * ratio + Color.green(bg) * inv).toInt().coerceIn(0, 255)
        val b = (Color.blue(fg) * ratio + Color.blue(bg) * inv).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun darkenColor(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }
}
