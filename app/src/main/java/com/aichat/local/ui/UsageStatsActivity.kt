package com.aichat.local.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.UsageBucket
import com.aichat.local.data.UsageGroupStat
import com.aichat.local.data.UsageRecord
import com.aichat.local.model.ProviderKind
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 现代化多维度用量统计仪表盘：
 * - 时间维度：24小时 / 近7天 / 近30天 / 总计
 * - 概览 KPI：总 Token（输入/输出）、总调用次数（成功率）、语音/生图次数、平均耗时
 * - 趋势柱状图（Canvas 自绘圆角渐变柱图）
 * - 拆分维度：按模型 / 按会话（带主题色占比进度条）
 */
class UsageStatsActivity : AppCompatActivity() {

    private var rangeMode = 0 // 0=24h, 1=7d, 2=30d, 3=all
    private var groupMode = 0 // 0=按模型, 1=按会话

    private val rangeButtons = mutableListOf<TextView>()
    private val groupButtons = mutableListOf<TextView>()

    private lateinit var tvKpiTokens: TextView
    private lateinit var tvKpiTokensSub: TextView
    private lateinit var tvKpiCalls: TextView
    private lateinit var tvKpiCallsSub: TextView
    private lateinit var tvKpiMedia: TextView
    private lateinit var tvKpiMediaSub: TextView
    private lateinit var tvKpiLatency: TextView
    private lateinit var tvKpiLatencySub: TextView
    private lateinit var tvChartTitle: TextView
    private lateinit var chartView: UsageChartView
    private lateinit var breakdownContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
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
        val btnBack = ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            layoutParams = RelativeLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt()).apply {
                addRule(RelativeLayout.CENTER_VERTICAL)
            }
            setOnClickListener { finish() }
        }
        val tvTitle = TextView(this).apply {
            text = "用量统计"
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.CENTER_IN_PARENT)
            }
        }
        val btnClear = TextView(this).apply {
            text = "清空"
            textSize = 13.5f
            setTextColor(textSecondary)
            setPadding((8 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt())
            layoutParams = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.ALIGN_PARENT_END)
                addRule(RelativeLayout.CENTER_VERTICAL)
            }
            setOnClickListener {
                ModernSheet.showConfirm(
                    this@UsageStatsActivity,
                    "清空用量统计",
                    "确定清空全部历史用量统计记录吗？不影响聊天记录与记忆。",
                    positiveText = "清空",
                    destructive = true
                ) {
                    AppDatabase.get(this@UsageStatsActivity).clearUsageLogs()
                    Toast.makeText(this@UsageStatsActivity, "已清空用量统计", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }
        }
        topBar.addView(btnBack); topBar.addView(tvTitle); topBar.addView(btnClear)
        root.addView(topBar)
        root.addView(View(this).apply {
            setBackgroundColor(divider)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.6f * d).toInt().coerceAtLeast(1))
        })

        val sv = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (24 * d).toInt())
        }

        // 1. 4 段时间分段胶囊栏（24h / 周 / 月 / 总）
        val rangeBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 14 * d
            }
            setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
        }
        val rangeNames = arrayOf("24小时", "近7天", "近30天", "总计")
        rangeNames.forEachIndexed { idx, label ->
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, (34 * d).toInt(), 1f)
                setOnClickListener {
                    rangeMode = idx
                    refresh()
                }
            }
            rangeButtons.add(tv)
            rangeBar.addView(tv)
        }
        content.addView(rangeBar)

        // 2. 2x2 KPI 指标卡片网格
        fun makeKpiCard(title: String): Triple<LinearLayout, TextView, TextView> {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(surface)
                    cornerRadius = 16 * d
                }
                setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            }
            card.addView(TextView(this).apply {
                text = title
                textSize = 12f
                setTextColor(textSecondary)
            })
            val tvVal = TextView(this).apply {
                text = "0"
                textSize = 21f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (6 * d).toInt()
                }
            }
            val tvSub = TextView(this).apply {
                text = "-"
                textSize = 11.5f
                setTextColor(textSecondary)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (3 * d).toInt()
                }
            }
            card.addView(tvVal); card.addView(tvSub)
            return Triple(card, tvVal, tvSub)
        }

        val kpiRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (12 * d).toInt()
            }
        }
        val (c1, v1, s1) = makeKpiCard("总 Token 消耗")
        val (c2, v2, s2) = makeKpiCard("API 调用次数")
        tvKpiTokens = v1; tvKpiTokensSub = s1
        tvKpiCalls = v2; tvKpiCallsSub = s2
        kpiRow1.addView(c1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (10 * d).toInt() })
        kpiRow1.addView(c2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(kpiRow1)

        val kpiRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * d).toInt()
            }
        }
        val (c3, v3, s3) = makeKpiCard("语音合成 / 生图")
        val (c4, v4, s4) = makeKpiCard("平均响应耗时")
        tvKpiMedia = v3; tvKpiMediaSub = s3
        tvKpiLatency = v4; tvKpiLatencySub = s4
        kpiRow2.addView(c3, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (10 * d).toInt() })
        kpiRow2.addView(c4, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(kpiRow2)

        // 3. 趋势柱状图卡片
        val chartCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 16 * d
            }
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (12 * d).toInt()
            }
        }
        tvChartTitle = TextView(this).apply {
            text = "近 24 小时用量趋势"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
        }
        chartView = UsageChartView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (165 * d).toInt()).apply {
                topMargin = (8 * d).toInt()
            }
        }
        chartCard.addView(tvChartTitle)
        chartCard.addView(chartView)
        content.addView(chartCard)

        // 4. 拆分维度卡片（按模型 / 按会话）
        val splitCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 16 * d
            }
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (12 * d).toInt()
            }
        }
        val groupBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply {
                setColor(bg)
                cornerRadius = 11 * d
            }
            setPadding((3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt())
        }
        arrayOf("按模型分布", "按会话分布").forEachIndexed { idx, label ->
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, (32 * d).toInt(), 1f)
                setOnClickListener {
                    groupMode = idx
                    refresh()
                }
            }
            groupButtons.add(tv)
            groupBar.addView(tv)
        }
        splitCard.addView(groupBar)

        breakdownContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * d).toInt()
            }
        }
        splitCard.addView(breakdownContainer)
        content.addView(splitCard)

        sv.addView(content)
        root.addView(sv)
        setContentView(root)
    }

    private fun refresh() {
        val d = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val bg = ContextCompat.getColor(this, R.color.wx_bg)

        rangeButtons.forEachIndexed { idx, tv ->
            val active = idx == rangeMode
            tv.background = if (active) ThemeManager.pillDrawable(accent, 11f, d) else null
            tv.setTextColor(if (active) Color.WHITE else textSecondary)
            tv.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
        groupButtons.forEachIndexed { idx, tv ->
            val active = idx == groupMode
            tv.background = if (active) ThemeManager.pillDrawable(accent, 9f, d) else null
            tv.setTextColor(if (active) Color.WHITE else textSecondary)
            tv.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }

        val now = System.currentTimeMillis()
        val sinceMs = when (rangeMode) {
            0 -> now - 24L * 3600L * 1000L
            1 -> now - 7L * 24L * 3600L * 1000L
            2 -> now - 30L * 24L * 3600L * 1000L
            else -> 0L
        }
        val records = AppDatabase.get(this).queryUsageLogs(sinceMs)

        val totalTokens = records.sumOf { it.totalTokens.toLong() }
        val inTokens = records.sumOf { it.promptTokens.toLong() }
        val outTokens = records.sumOf { it.completionTokens.toLong() }
        val totalCalls = records.size
        val okCalls = records.count { it.success }
        val okRate = if (totalCalls > 0) (okCalls * 100 / totalCalls) else 100
        val ttsCalls = records.count { it.kind == ProviderKind.TTS }
        val imgCalls = records.count { it.kind == ProviderKind.IMAGE }
        val ttsChars = records.filter { it.kind == ProviderKind.TTS }.sumOf { it.charsCount.toLong() }
        val avgMs = if (totalCalls > 0) records.sumOf { it.durationMs } / totalCalls else 0L

        tvKpiTokens.text = formatNum(totalTokens)
        tvKpiTokens.setTextColor(accent)
        tvKpiTokensSub.text = "输入 ${formatNum(inTokens)} · 输出 ${formatNum(outTokens)}"

        tvKpiCalls.text = totalCalls.toString()
        tvKpiCallsSub.text = "成功率 $okRate%（成功 $okCalls）"

        tvKpiMedia.text = "$ttsCalls / $imgCalls"
        tvKpiMediaSub.text = "语音 ${formatNum(ttsChars)} 字 · 生图 $imgCalls 张"

        tvKpiLatency.text = if (avgMs >= 1000) String.format("%.1fs", avgMs / 1000.0) else "${avgMs}ms"
        tvKpiLatencySub.text = "平均单次接口耗时"

        tvChartTitle.text = when (rangeMode) {
            0 -> "近 24 小时用量趋势（按小时）"
            1 -> "近 7 天用量趋势（按日）"
            2 -> "近 30 天用量趋势（按日）"
            else -> "历史累计用量趋势（按月）"
        }
        chartView.setData(buildBuckets(records, now))

        val groups = if (groupMode == 0) groupByModel(records) else groupBySession(records)
        renderBreakdown(groups, accent, textPrimary, textSecondary, bg, d)
    }

    private fun buildBuckets(records: List<UsageRecord>, now: Long): List<UsageBucket> {
        val cal = Calendar.getInstance()
        return when (rangeMode) {
            0 -> {
                val map = LinkedHashMap<String, Pair<Long, Int>>()
                val fmt = SimpleDateFormat("HH", Locale.US)
                for (i in 23 downTo 0) {
                    cal.timeInMillis = now - i * 3600_000L
                    val k = fmt.format(cal.time)
                    map[k] = 0L to 0
                }
                for (r in records) {
                    val k = fmt.format(Date(r.ts))
                    map[k]?.let { (t, c) -> map[k] = (t + r.totalTokens) to (c + 1) }
                }
                map.map { (k, v) -> UsageBucket("${k}h", v.first, v.second) }
            }
            1, 2 -> {
                val days = if (rangeMode == 1) 7 else 30
                val map = LinkedHashMap<String, Pair<Long, Int>>()
                val fmt = SimpleDateFormat("MM-dd", Locale.US)
                for (i in (days - 1) downTo 0) {
                    cal.timeInMillis = now - i * 24L * 3600_000L
                    map[fmt.format(cal.time)] = 0L to 0
                }
                for (r in records) {
                    val k = fmt.format(Date(r.ts))
                    map[k]?.let { (t, c) -> map[k] = (t + r.totalTokens) to (c + 1) }
                }
                map.map { (k, v) -> UsageBucket(k, v.first, v.second) }
            }
            else -> {
                val map = LinkedHashMap<String, Pair<Long, Int>>()
                val fmt = SimpleDateFormat("yy-MM", Locale.US)
                for (r in records) {
                    val k = fmt.format(Date(r.ts))
                    val cur = map[k] ?: (0L to 0)
                    map[k] = (cur.first + r.totalTokens) to (cur.second + 1)
                }
                map.map { (k, v) -> UsageBucket(k, v.first, v.second) }
            }
        }
    }

    private fun groupByModel(records: List<UsageRecord>): List<UsageGroupStat> {
        return records.groupBy { "${it.kind}|${it.providerName}|${it.model}" }.map { (k, list) ->
            val first = list.first()
            UsageGroupStat(
                key = k,
                title = first.model.ifBlank { first.providerName },
                subtitle = "${first.providerName} · ${first.kind}",
                calls = list.size,
                tokens = list.sumOf { it.totalTokens.toLong() },
                promptTokens = list.sumOf { it.promptTokens.toLong() },
                completionTokens = list.sumOf { it.completionTokens.toLong() },
                chars = list.sumOf { it.charsCount.toLong() },
                avgMs = if (list.isNotEmpty()) list.sumOf { it.durationMs } / list.size else 0L
            )
        }.sortedWith(compareByDescending<UsageGroupStat> { it.tokens }.thenByDescending { it.calls })
    }

    private fun groupBySession(records: List<UsageRecord>): List<UsageGroupStat> {
        return records.groupBy { it.characterId.ifBlank { "_global_" } }.map { (cid, list) ->
            val name = list.firstOrNull { it.characterName.isNotBlank() }?.characterName
                ?: if (cid == "_global_") "全局 / 探索与后台任务" else "已删除会话"
            val models = list.map { it.model }.distinct().take(2).joinToString(" · ")
            UsageGroupStat(
                key = cid,
                title = name,
                subtitle = models.ifBlank { "多模型" },
                calls = list.size,
                tokens = list.sumOf { it.totalTokens.toLong() },
                promptTokens = list.sumOf { it.promptTokens.toLong() },
                completionTokens = list.sumOf { it.completionTokens.toLong() },
                chars = list.sumOf { it.charsCount.toLong() },
                avgMs = if (list.isNotEmpty()) list.sumOf { it.durationMs } / list.size else 0L
            )
        }.sortedWith(compareByDescending<UsageGroupStat> { it.tokens }.thenByDescending { it.calls })
    }

    private fun renderBreakdown(
        list: List<UsageGroupStat>,
        accent: Int,
        textPrimary: Int,
        textSecondary: Int,
        trackBg: Int,
        d: Float
    ) {
        breakdownContainer.removeAllViews()
        if (list.isEmpty()) {
            breakdownContainer.addView(TextView(this).apply {
                text = "当前时段暂无统计记录"
                textSize = 13f
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                setPadding(0, (24 * d).toInt(), 0, (16 * d).toInt())
            })
            return
        }
        val totalMetric = list.sumOf { if (it.tokens > 0L) it.tokens else it.calls.toLong() }.coerceAtLeast(1L)

        for (g in list) {
            val metric = if (g.tokens > 0L) g.tokens else g.calls.toLong()
            val ratio = (metric.toFloat() / totalMetric.toFloat()).coerceIn(0.02f, 1f)
            val pct = (metric * 100L / totalMetric).toInt()

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            leftCol.addView(TextView(this).apply {
                text = g.title
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary)
            })
            leftCol.addView(TextView(this).apply {
                text = "${g.subtitle} · ${g.calls} 次 · 均耗 ${g.avgMs}ms"
                textSize = 11.5f
                setTextColor(textSecondary)
            })
            val rightText = if (g.tokens > 0L) "${formatNum(g.tokens)} tok ($pct%)" else "${g.calls} 次 (${formatNum(g.chars)} 字)"
            top.addView(leftCol)
            top.addView(TextView(this).apply {
                text = rightText
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(accent)
            })
            item.addView(top)

            // 主题色占比进度条
            val barTrack = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = GradientDrawable().apply {
                    setColor(trackBg)
                    cornerRadius = 4 * d
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (6 * d).toInt()).apply {
                    topMargin = (7 * d).toInt()
                }
            }
            barTrack.addView(View(this).apply {
                background = GradientDrawable().apply {
                    setColor(accent)
                    cornerRadius = 4 * d
                }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, ratio)
            })
            if (ratio < 1f) {
                barTrack.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - ratio)
                })
            }
            item.addView(barTrack)
            breakdownContainer.addView(item)
        }
    }

    private fun formatNum(v: Long): String = when {
        v >= 1_000_000L -> String.format("%.2fM", v / 1_000_000.0)
        v >= 10_000L -> String.format("%.1fK", v / 1_000.0)
        else -> v.toString()
    }
}
