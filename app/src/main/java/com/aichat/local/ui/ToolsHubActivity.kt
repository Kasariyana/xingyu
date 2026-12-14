package com.aichat.local.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.mcp.McpStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「工具」总控中心：
 * - 统一收口 AI 可扩展能力入口（技能 Skills、MCP 服务等），后续扩展工具以独立模块直接挂载到此目录
 */
class ToolsHubActivity : AppCompatActivity() {

    private lateinit var tvSkillsSub: TextView
    private lateinit var tvMcpSub: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        refreshCounts()
    }

    private fun refreshCounts() {
        lifecycleScope.launch {
            val (skillCount, mcpSummary) = withContext(Dispatchers.IO) {
                val customSkills = AppDatabase.get(this@ToolsHubActivity).getSkills().count { it.enabled }
                val servers = McpStore.listServers(this@ToolsHubActivity)
                val enabledServers = servers.count { it.enabled }
                val totalTools = servers.filter { it.enabled }.sumOf { it.tools.size }
                val mcpTxt = if (servers.isEmpty()) {
                    "连接远程 MCP 服务，自动发现并调用外部工具"
                } else {
                    "已启用 $enabledServers/${servers.size} 个服务 · 共 $totalTools 个可用工具"
                }
                customSkills to mcpTxt
            }
            if (!isFinishing && !isDestroyed) {
                tvSkillsSub.text = "内置原生技能 + $skillCount 个已启用自定义技能"
                tvMcpSub.text = mcpSummary
            }
        }
    }

    private fun buildUi(): View {
        val d = resources.displayMetrics.density
        val bg = ContextCompat.getColor(this, R.color.wx_bg)
        val surface = ContextCompat.getColor(this, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val divider = ContextCompat.getColor(this, R.color.wx_divider)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // 顶部栏
        val topBar = android.widget.RelativeLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt())
            setBackgroundColor(bg)
        }
        val btnBack = ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(ContextCompat.getColor(this@ToolsHubActivity, R.color.wx_icon_tint))
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = android.widget.RelativeLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
                addRule(android.widget.RelativeLayout.ALIGN_PARENT_START)
                addRule(android.widget.RelativeLayout.CENTER_VERTICAL)
            }
            setOnClickListener { finish() }
        }
        val tvTitle = TextView(this).apply {
            text = "工具"
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = android.widget.RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                addRule(android.widget.RelativeLayout.CENTER_IN_PARENT)
            }
        }
        topBar.addView(btnBack)
        topBar.addView(tvTitle)
        root.addView(topBar)

        val topDiv = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            setBackgroundColor(divider)
        }
        root.addView(topDiv)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (24 * d).toInt())
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 14f * d
            }
        }

        // 子目录 1：技能 (Skills)
        val (skillsRow, skillsSubView) = buildEntryRow(
            iconRes = R.drawable.ic_me_services,
            iconTint = Color.parseColor("#3B82F6"),
            title = "技能 (Skills)",
            subtitle = "内置原生技能与自定义 SKILL.md / HTTP 技能",
            d = d,
            textPrimary = textPrimary,
            textSecondary = textSecondary
        ) {
            startActivity(Intent(this, ServicesActivity::class.java))
        }
        tvSkillsSub = skillsSubView
        card.addView(skillsRow)

        card.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                marginStart = (56 * d).toInt()
            }
            setBackgroundColor(divider)
        })

        // 子目录 2：MCP 服务
        val (mcpRow, mcpSubView) = buildEntryRow(
            iconRes = R.drawable.ic_cap_tools,
            iconTint = Color.parseColor("#8B5CF6"),
            title = "MCP 服务",
            subtitle = "连接远程 MCP 服务，自动发现并调用外部工具",
            d = d,
            textPrimary = textPrimary,
            textSecondary = textSecondary
        ) {
            startActivity(Intent(this, McpManageActivity::class.java))
        }
        tvMcpSub = mcpSubView
        card.addView(mcpRow)

        content.addView(card)

        val tip = TextView(this).apply {
            text = "提示：启用后的技能与 MCP 工具可在「聊天设置 → 回复与工具」中按角色控制开关。"
            textSize = 12f
            setTextColor(textSecondary)
            setPadding((8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt(), 0)
        }
        content.addView(tip)

        scroll.addView(content)
        root.addView(scroll)
        return root
    }

    private fun buildEntryRow(
        iconRes: Int,
        iconTint: Int,
        title: String,
        subtitle: String,
        d: Float,
        textPrimary: Int,
        textSecondary: Int,
        onClick: () -> Unit
    ): Pair<View, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val iconBox = android.widget.FrameLayout(this).apply {
            val sz = (36 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            background = GradientDrawable().apply {
                setColor(Color.argb(26, Color.red(iconTint), Color.green(iconTint), Color.blue(iconTint)))
                cornerRadius = 10f * d
            }
        }
        val iv = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(iconTint)
            layoutParams = android.widget.FrameLayout.LayoutParams((20 * d).toInt(), (20 * d).toInt(), Gravity.CENTER)
        }
        iconBox.addView(iv)
        row.addView(iconBox)

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (12 * d).toInt()
                marginEnd = (8 * d).toInt()
            }
        }
        val tvTitle = TextView(this).apply {
            text = title
            textSize = 15.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(textPrimary)
        }
        val tvSub = TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(textSecondary)
            setPadding(0, (3 * d).toInt(), 0, 0)
        }
        textCol.addView(tvTitle)
        textCol.addView(tvSub)
        row.addView(textCol)

        val chevron = ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron)
            layoutParams = LinearLayout.LayoutParams((16 * d).toInt(), (16 * d).toInt())
        }
        row.addView(chevron)
        return row to tvSub
    }
}
