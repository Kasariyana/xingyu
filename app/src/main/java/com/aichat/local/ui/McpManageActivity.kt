package com.aichat.local.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.mcp.McpClient
import com.aichat.local.mcp.McpServerConfig
import com.aichat.local.mcp.McpStore
import com.aichat.local.util.KeyVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * MCP (Model Context Protocol) 服务管理页：
 * - 新增/编辑/删除远程 Streamable HTTP MCP 服务
 * - 一键连接握手并拉取服务端工具列表（tools/list）
 * - 查看已发现的工具清单，控制各服务启用开关
 */
class McpManageActivity : AppCompatActivity() {

    private lateinit var listContainer: LinearLayout
    private lateinit var tvEmpty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        reload()
    }

    private fun buildUi(): View {
        val d = resources.displayMetrics.density
        val bg = ContextCompat.getColor(this, R.color.wx_bg)
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val divider = ContextCompat.getColor(this, R.color.wx_divider)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val topBar = RelativeLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (52 * d).toInt())
            setBackgroundColor(bg)
        }
        val btnBack = ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(ContextCompat.getColor(this@McpManageActivity, R.color.wx_icon_tint))
            setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
            layoutParams = RelativeLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt()).apply {
                addRule(RelativeLayout.ALIGN_PARENT_START)
                addRule(RelativeLayout.CENTER_VERTICAL)
            }
            setOnClickListener { finish() }
        }
        val tvTitle = TextView(this).apply {
            text = "MCP 服务"
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.CENTER_IN_PARENT)
            }
        }
        val btnAdd = TextView(this).apply {
            text = "+ 添加"
            textSize = 14.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ThemeManager.accent())
            setPadding((14 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
            layoutParams = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.ALIGN_PARENT_END)
                addRule(RelativeLayout.CENTER_VERTICAL)
            }
            setOnClickListener { showEditDialog(null) }
        }
        topBar.addView(btnBack)
        topBar.addView(tvTitle)
        topBar.addView(btnAdd)
        root.addView(topBar)

        root.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            setBackgroundColor(divider)
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (24 * d).toInt())
        }

        val banner = TextView(this).apply {
            text = "支持标准 MCP Streamable HTTP (JSON-RPC 2.0) 服务。添加后点击「拉取工具」即可自动同步工具列表并供角色在对话中调用。"
            textSize = 12.5f
            setTextColor(textSecondary)
            setPadding((6 * d).toInt(), 0, (6 * d).toInt(), (12 * d).toInt())
        }
        body.addView(banner)

        tvEmpty = TextView(this).apply {
            text = "暂未添加 MCP 服务，点击右上角「+ 添加」配置你的第一个 MCP 端点。"
            textSize = 13.5f
            setTextColor(textSecondary)
            gravity = Gravity.CENTER
            setPadding((16 * d).toInt(), (48 * d).toInt(), (16 * d).toInt(), (24 * d).toInt())
        }
        body.addView(tvEmpty)

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(listContainer)

        scroll.addView(body)
        root.addView(scroll)
        return root
    }

    private fun reload() {
        lifecycleScope.launch {
            val servers = withContext(Dispatchers.IO) { McpStore.listServers(this@McpManageActivity) }
            if (isFinishing || isDestroyed) return@launch
            listContainer.removeAllViews()
            tvEmpty.visibility = if (servers.isEmpty()) View.VISIBLE else View.GONE
            for (s in servers) {
                listContainer.addView(buildServerCard(s))
            }
        }
    }

    private fun buildServerCard(s: McpServerConfig): View {
        val d = resources.displayMetrics.density
        val surface = ContextCompat.getColor(this, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val accent = ThemeManager.accent()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 14f * d
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (10 * d).toInt()
            }
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (8 * d).toInt()
            }
        }
        val tvName = TextView(this).apply {
            text = s.name
            textSize = 15.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(textPrimary)
        }
        val tvUrl = TextView(this).apply {
            text = s.url
            textSize = 12f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(textSecondary)
            setPadding(0, (2 * d).toInt(), 0, 0)
        }
        titleCol.addView(tvName)
        titleCol.addView(tvUrl)

        val sw = SwitchCompat(this).apply {
            isChecked = s.enabled
            ThemeManager.applySwitch(this)
            setOnCheckedChangeListener { _, checked ->
                lifecycleScope.launch(Dispatchers.IO) {
                    McpStore.setEnabled(s.id, checked, this@McpManageActivity)
                }
            }
        }
        topRow.addView(titleCol)
        topRow.addView(sw)
        card.addView(topRow)

        val tvToolsStatus = TextView(this).apply {
            text = if (s.tools.isEmpty()) {
                "尚未拉取工具列表"
            } else {
                "已同步 ${s.tools.size} 个工具：${s.tools.take(4).joinToString("、") { it.name }}${if (s.tools.size > 4) "…" else ""}"
            }
            textSize = 12f
            setTextColor(if (s.tools.isEmpty()) textSecondary else accent)
            setPadding(0, (8 * d).toInt(), 0, (10 * d).toInt())
        }
        card.addView(tvToolsStatus)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val btnSync = buildPillButton("拉取工具", accent, d) {
            syncServerTools(s, tvToolsStatus)
        }
        val btnTools = buildPillButton("查看工具 (${s.tools.size})", textSecondary, d) {
            showToolsListSheet(s)
        }
        val btnEdit = buildPillButton("编辑", textSecondary, d) {
            showEditDialog(s)
        }
        val btnDel = buildPillButton("删除", ContextCompat.getColor(this, R.color.wx_red), d) {
            ModernSheet.showConfirm(
                this,
                title = "删除 MCP 服务",
                message = "确定删除「${s.name}」？",
                positiveText = "删除",
                destructive = true
            ) {
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { McpStore.deleteServer(s.id, this@McpManageActivity) }
                    reload()
                }
            }
        }
        btnRow.addView(btnSync)
        btnRow.addView(btnTools)
        btnRow.addView(btnEdit)
        btnRow.addView(btnDel)
        card.addView(btnRow)
        return card
    }

    private fun buildPillButton(label: String, textColor: Int, d: Float, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12.5f
            setTextColor(textColor)
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(this@McpManageActivity, R.color.wx_bg))
                cornerRadius = 8f * d
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = (6 * d).toInt()
            }
            setOnClickListener { onClick() }
        }
    }

    private fun syncServerTools(server: McpServerConfig, statusView: TextView) {
        statusView.text = "正在连接并拉取工具..."
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { McpClient.initializeAndListTools(server) }
            if (isFinishing || isDestroyed) return@launch
            res.onSuccess { tools ->
                withContext(Dispatchers.IO) {
                    McpStore.upsertServer(
                        server.copy(tools = tools, lastSyncedAt = System.currentTimeMillis()),
                        this@McpManageActivity
                    )
                }
                Toast.makeText(this@McpManageActivity, "同步成功，发现 ${tools.size} 个工具", Toast.LENGTH_SHORT).show()
                reload()
            }.onFailure { err ->
                statusView.text = "同步失败：${err.message}"
                Toast.makeText(this@McpManageActivity, "连接失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showToolsListSheet(server: McpServerConfig) {
        if (server.tools.isEmpty()) {
            Toast.makeText(this, "暂未拉取到工具，请先点击「拉取工具」", Toast.LENGTH_SHORT).show()
            return
        }
        val d = resources.displayMetrics.density
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
        }
        for (t in server.tools) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            }
            item.addView(TextView(this).apply {
                text = t.name
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(textPrimary)
            })
            if (t.description.isNotBlank()) {
                item.addView(TextView(this).apply {
                    text = t.description
                    textSize = 12f
                    setTextColor(textSecondary)
                    setPadding(0, (2 * d).toInt(), 0, 0)
                })
            }
            box.addView(item)
        }
        ModernSheet.showCustomView(
            this,
            title = "${server.name} · 工具列表 (${server.tools.size})",
            contentView = box,
            positiveText = "关闭",
            negativeText = null
        ) {}
    }

    private fun showEditDialog(existing: McpServerConfig?) {
        val d = resources.displayMetrics.density
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
        }

        fun makeField(label: String, hintStr: String, initVal: String, isMulti: Boolean = false): EditText {
            box.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(textSecondary)
                setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
            })
            return EditText(this).apply {
                hint = hintStr
                setText(initVal)
                setBackgroundResource(R.drawable.bg_input_box)
                setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                textSize = 14f
                if (isMulti) {
                    minLines = 2
                    maxLines = 4
                } else {
                    isSingleLine = true
                    inputType = InputType.TYPE_CLASS_TEXT
                }
            }.also { box.addView(it) }
        }

        val etName = makeField("服务名称", "例如：高德地图 / GitHub / 本地工具", existing?.name.orEmpty())
        val etUrl = makeField("MCP 端点地址 (Streamable HTTP)", "https://example.com/mcp", existing?.url.orEmpty())
        val etKey = makeField("API Key / Bearer Token（可选，本地加密存储）", "sk-... 或留空", existing?.apiKey.orEmpty())
        val etHeaders = makeField("自定义请求头 JSON（可选）", "{\"X-Custom\":\"value\"}", existing?.headersJson.orEmpty(), isMulti = true)

        ModernSheet.showCustomView(
            this,
            title = if (existing == null) "添加 MCP 服务" else "编辑 MCP 服务",
            contentView = box,
            positiveText = "保存"
        ) {
            val name = etName.text.toString().trim()
            val url = etUrl.text.toString().trim()
            val key = etKey.text.toString().trim()
            val headers = etHeaders.text.toString().trim()
            if (name.isEmpty() || url.isEmpty()) {
                Toast.makeText(this, "请填写服务名称和端点地址", Toast.LENGTH_SHORT).show()
                return@showCustomView
            }
            val commitSave = {
                val cfg = (existing ?: McpServerConfig(name = name, url = url)).copy(
                    name = name,
                    url = url,
                    apiKey = key,
                    headersJson = headers
                )
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { McpStore.upsertServer(cfg, this@McpManageActivity) }
                    reload()
                    Toast.makeText(this@McpManageActivity, "已保存，可点击「拉取工具」同步", Toast.LENGTH_SHORT).show()
                }
            }
            if (key.isNotEmpty() && KeyVault.isPublicCleartextHttp(url)) {
                ModernSheet.showConfirm(
                    this,
                    title = "公网明文 HTTP 风险提醒",
                    message = "当前 MCP 地址使用未加密的公网 http://，携带 API Key 存在泄露风险。建议使用 https://，确定仍要保存吗？",
                    positiveText = "仍要保存",
                    destructive = true
                ) { commitSave() }
            } else {
                commitSave()
            }
        }
    }
}
