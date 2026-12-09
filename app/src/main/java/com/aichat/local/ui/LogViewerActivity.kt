package com.aichat.local.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.data.Prefs
import com.aichat.local.util.AppLogger

/**
 * 现代化本机运行日志中心：
 * - 7 日滚动自动清理旧日志
 * - 支持设置日志记录级别（DEBUG / INFO / WARN / ERROR / 关闭）
 * - 支持按日期切换、按级别筛选、关键词实时过滤、一键复制与清空
 */
class LogViewerActivity : AppCompatActivity() {

    private var selectedDate: String = ""
    private var filterLevel: String = "ALL" // ALL | INFO | WARN | ERROR | DEBUG
    private var filterKeyword: String = ""
    private var rawLines: List<String> = emptyList()
    private val shownLines = mutableListOf<String>()

    private lateinit var tvLevelBtn: TextView
    private lateinit var tvMetaInfo: TextView
    private lateinit var dateChipRow: LinearLayout
    private lateinit var levelChipRow: LinearLayout
    private lateinit var adapter: LogAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        reload()
    }

    private fun buildUi() {
        val d = resources.displayMetrics.density
        val bg = ContextCompat.getColor(this, R.color.wx_bg)
        val surface = ContextCompat.getColor(this, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val divider = ContextCompat.getColor(this, R.color.wx_divider)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        // 顶栏
        val topBar = RelativeLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt())
            setPadding((8 * d).toInt(), 0, (12 * d).toInt(), 0)
        }
        topBar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            layoutParams = RelativeLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()).apply {
                addRule(RelativeLayout.CENTER_VERTICAL)
            }
            setOnClickListener { finish() }
        })
        topBar.addView(TextView(this).apply {
            text = "运行日志"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.CENTER_IN_PARENT)
            }
        })
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.ALIGN_PARENT_END)
                addRule(RelativeLayout.CENTER_VERTICAL)
            }
        }
        actions.addView(TextView(this).apply {
            text = "复制"
            textSize = 13.5f
            setTextColor(ThemeManager.accent())
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            setOnClickListener {
                if (shownLines.isEmpty()) {
                    Toast.makeText(this@LogViewerActivity, "当前无日志可复制", Toast.LENGTH_SHORT).show()
                } else {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("xingyu_logs", shownLines.joinToString("\n")))
                    Toast.makeText(this@LogViewerActivity, "已复制 ${shownLines.size} 条日志", Toast.LENGTH_SHORT).show()
                }
            }
        })
        actions.addView(TextView(this).apply {
            text = "清空"
            textSize = 13.5f
            setTextColor(textSecondary)
            setPadding((6 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt())
            setOnClickListener {
                ModernSheet.showConfirm(
                    this@LogViewerActivity,
                    "清空全部日志",
                    "确定删除本地所有 7 天内的运行日志文件吗？",
                    positiveText = "清空",
                    destructive = true
                ) {
                    AppLogger.clearAllLogs(this@LogViewerActivity)
                    selectedDate = ""
                    reload()
                }
            }
        })
        topBar.addView(actions)
        root.addView(topBar)
        root.addView(View(this).apply {
            setBackgroundColor(divider)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.6f * d).toInt().coerceAtLeast(1))
        })

        // 顶部配置卡片（日志级别设置 + 7日滚动信息）
        val cfgCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 14 * d
            }
            setPadding((14 * d).toInt(), (11 * d).toInt(), (14 * d).toInt(), (11 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            }
        }
        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        infoCol.addView(TextView(this).apply {
            text = "日志记录级别（7 日自动滚动清理）"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        tvMetaInfo = TextView(this).apply {
            text = "占用 0 B"
            textSize = 11.5f
            setTextColor(textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (2 * d).toInt()
            }
        }
        infoCol.addView(tvMetaInfo)
        tvLevelBtn = TextView(this).apply {
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
            setOnClickListener {
                ModernSheet.showSingleChoice(
                    this@LogViewerActivity,
                    "设置日志记录级别",
                    AppLogger.LEVEL_LABELS,
                    Prefs.logLevel()
                ) { picked ->
                    Prefs.setLogLevel(picked)
                    AppLogger.i("LogViewer", "日志级别已切换为 ${AppLogger.levelShortName(picked)}")
                    reload()
                }
            }
        }
        cfgCard.addView(infoCol)
        cfgCard.addView(tvLevelBtn)
        root.addView(cfgCard)

        // 搜索框
        val etSearch = EditText(this).apply {
            hint = "按关键词过滤日志（如 MiMoTTS / LLM / 400）"
            textSize = 13.5f
            isSingleLine = true
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 12 * d
            }
            setPadding((14 * d).toInt(), (9 * d).toInt(), (14 * d).toInt(), (9 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins((12 * d).toInt(), 0, (12 * d).toInt(), (8 * d).toInt())
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    filterKeyword = s?.toString()?.trim().orEmpty()
                    applyFilter()
                }
            })
        }
        root.addView(etSearch)

        // 日期芯片横滑栏
        val dateScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), (6 * d).toInt())
        }
        dateChipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dateScroll.addView(dateChipRow)
        root.addView(dateScroll)

        // 级别筛选横滑栏
        val levelScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding((12 * d).toInt(), 0, (12 * d).toInt(), (8 * d).toInt())
        }
        levelChipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        levelScroll.addView(levelChipRow)
        root.addView(levelScroll)

        // 日志列表
        adapter = LogAdapter()
        val rv = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@LogViewerActivity).apply { stackFromEnd = true }
            this.adapter = this@LogViewerActivity.adapter
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (16 * d).toInt())
            clipToPadding = false
        }
        root.addView(rv)
        setContentView(root)
    }

    private fun reload() {
        val d = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        tvLevelBtn.text = AppLogger.levelShortName(Prefs.logLevel())
        tvLevelBtn.background = ThemeManager.pillDrawable(accent, 12f, d)

        val dates = AppLogger.listLogDates(this)
        if (selectedDate.isBlank() || selectedDate !in dates) {
            selectedDate = dates.firstOrNull().orEmpty()
        }
        tvMetaInfo.text = "共 ${dates.size} 天日志 · 占用 ${AppLogger.totalSizeText(this)}"

        rebuildChips(dates)
        rawLines = if (selectedDate.isNotBlank()) AppLogger.readLogLines(this, selectedDate) else emptyList()
        applyFilter()
    }

    private fun rebuildChips(dates: List<String>) {
        val d = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val surface = ContextCompat.getColor(this, R.color.wx_surface)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)

        fun makeChip(label: String, active: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            textSize = 12f
            setPadding((11 * d).toInt(), (5 * d).toInt(), (11 * d).toInt(), (5 * d).toInt())
            background = if (active) ThemeManager.pillDrawable(accent, 14f, d) else GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 14 * d
            }
            setTextColor(if (active) Color.WHITE else textSecondary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (6 * d).toInt()
            }
            setOnClickListener { onClick() }
        }

        dateChipRow.removeAllViews()
        if (dates.isEmpty()) {
            dateChipRow.addView(makeChip("暂无日志", false) {})
        } else {
            for (dt in dates) {
                dateChipRow.addView(makeChip(dt, dt == selectedDate) {
                    selectedDate = dt
                    reload()
                })
            }
        }

        levelChipRow.removeAllViews()
        for (lv in listOf("ALL", "ERROR", "WARN", "INFO", "DEBUG")) {
            val label = if (lv == "ALL") "全部级别" else lv
            levelChipRow.addView(makeChip(label, filterLevel == lv) {
                filterLevel = lv
                rebuildChips(dates)
                applyFilter()
            })
        }
    }

    private fun applyFilter() {
        shownLines.clear()
        val kw = filterKeyword.lowercase()
        for (line in rawLines) {
            val lvOk = filterLevel == "ALL" || line.contains("[$filterLevel]")
            val kwOk = kw.isEmpty() || line.lowercase().contains(kw)
            if (lvOk && kwOk) shownLines.add(line)
        }
        adapter.notifyDataSetChanged()
    }

    private inner class LogAdapter : RecyclerView.Adapter<LogVH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LogVH {
            val d = resources.displayMetrics.density
            val surface = ContextCompat.getColor(this@LogViewerActivity, R.color.wx_surface)
            val tv = TextView(parent.context).apply {
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setLineSpacing(2 * d, 1.05f)
                setTextIsSelectable(true)
                background = GradientDrawable().apply {
                    setColor(surface)
                    cornerRadius = 10 * d
                }
                setPadding((10 * d).toInt(), (7 * d).toInt(), (10 * d).toInt(), (7 * d).toInt())
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (5 * d).toInt() }
            }
            return LogVH(tv)
        }

        override fun getItemCount() = shownLines.size

        override fun onBindViewHolder(h: LogVH, pos: Int) {
            val line = shownLines[pos]
            h.tv.text = line
            val color = when {
                line.contains("[ERROR]") -> Color.parseColor("#E53935")
                line.contains("[WARN]") -> Color.parseColor("#D97706")
                line.contains("[INFO]") -> ContextCompat.getColor(this@LogViewerActivity, R.color.wx_text_primary)
                else -> ContextCompat.getColor(this@LogViewerActivity, R.color.wx_text_secondary)
            }
            h.tv.setTextColor(color)
        }
    }

    private class LogVH(val tv: TextView) : RecyclerView.ViewHolder(tv)
}
