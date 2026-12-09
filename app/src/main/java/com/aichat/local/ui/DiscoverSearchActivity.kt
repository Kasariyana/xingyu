package com.aichat.local.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.LlmClient
import com.aichat.local.ai.LlmMessage
import com.aichat.local.ai.SearchHit
import com.aichat.local.ai.WebSearchClient
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 发现页独立联网搜索：使用已配置的 Tavily / SearXNG 手动输入关键词搜索，并可选 AI 总结。
 */
class DiscoverSearchActivity : AppCompatActivity() {

    private lateinit var etQuery: EditText
    private lateinit var btnDoSearch: TextView
    private lateinit var barActions: View
    private lateinit var tvStatus: TextView
    private lateinit var btnAiSummary: TextView
    private lateinit var cardSummary: View
    private lateinit var tvSummary: TextView
    private lateinit var resultsContainer: LinearLayout
    private lateinit var emptyBox: View
    private lateinit var tvEmptyHint: TextView
    private lateinit var btnGoConfig: TextView

    private var lastHits: List<SearchHit> = emptyList()
    private var lastQuery: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_discover_search)

        etQuery = findViewById(R.id.etQuery)
        btnDoSearch = findViewById(R.id.btnDoSearch)
        barActions = findViewById(R.id.barActions)
        tvStatus = findViewById(R.id.tvStatus)
        btnAiSummary = findViewById(R.id.btnAiSummary)
        cardSummary = findViewById(R.id.cardSummary)
        tvSummary = findViewById(R.id.tvSummary)
        resultsContainer = findViewById(R.id.resultsContainer)
        emptyBox = findViewById(R.id.emptyBox)
        tvEmptyHint = findViewById(R.id.tvEmptyHint)
        btnGoConfig = findViewById(R.id.btnGoSearchConfig)

        ThemeManager.applyPrimaryButton(btnDoSearch, 8f)
        btnAiSummary.setTextColor(ThemeManager.accent())
        btnGoConfig.setTextColor(ThemeManager.accent())

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        btnDoSearch.setOnClickListener { runSearch() }
        btnAiSummary.setOnClickListener { runAiSummary() }
        btnGoConfig.setOnClickListener {
            startActivity(Intent(this, SearchConfigActivity::class.java))
        }
        etQuery.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch()
                true
            } else false
        }
    }

    override fun onResume() {
        super.onResume()
        val configured = WebSearchClient.isConfigured()
        val eng = if (Prefs.searchEngine() == "searxng") "SearXNG" else "Tavily"
        tvEmptyHint.text = if (configured) {
            "当前搜索引擎：$eng，输入关键词即可联网检索"
        } else {
            "尚未配置搜索引擎，请先前往配置 Tavily 或 SearXNG"
        }
        btnGoConfig.visibility = if (configured) View.GONE else View.VISIBLE
    }

    private fun runSearch() {
        val q = etQuery.text.toString().trim()
        if (q.isEmpty()) return
        if (!WebSearchClient.isConfigured()) {
            Toast.makeText(this, "请先配置联网搜索服务", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, SearchConfigActivity::class.java))
            return
        }
        btnDoSearch.isEnabled = false
        btnDoSearch.text = "搜索中"
        cardSummary.visibility = View.GONE
        emptyBox.visibility = View.GONE
        barActions.visibility = View.VISIBLE
        tvStatus.text = "正在检索「$q」..."
        btnAiSummary.visibility = View.GONE

        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { WebSearchClient.searchRaw(q, Prefs.searchMaxResults()) }
            btnDoSearch.isEnabled = true
            btnDoSearch.text = "搜索"
            res.onSuccess { hits ->
                lastHits = hits
                lastQuery = q
                tvStatus.text = "共找到 ${hits.size} 条结果"
                btnAiSummary.visibility = if (hits.isNotEmpty()) View.VISIBLE else View.GONE
                renderHits(hits)
            }.onFailure { err ->
                tvStatus.text = "搜索失败：${err.message}"
                resultsContainer.removeAllViews()
                Toast.makeText(this@DiscoverSearchActivity, err.message ?: "搜索失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun renderHits(hits: List<SearchHit>) {
        resultsContainer.removeAllViews()
        if (hits.isEmpty()) {
            emptyBox.visibility = View.VISIBLE
            tvEmptyHint.text = "未找到相关公开结果"
            return
        }
        val d = resources.displayMetrics.density
        for (h in hits) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_panel_item)
                setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (10 * d).toInt()
                }
                setOnClickListener {
                    if (h.url.startsWith("http://") || h.url.startsWith("https://")) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.url)))
                        } catch (_: Exception) {}
                    }
                }
            }
            val tvTitle = TextView(this).apply {
                text = h.title.ifBlank { h.url }
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(resources.getColor(R.color.wx_text_primary, theme))
            }
            val tvSnippet = TextView(this).apply {
                text = h.snippet
                textSize = 13.5f
                setLineSpacing(0f, 1.2f)
                setTextColor(resources.getColor(R.color.wx_text_secondary, theme))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (5 * d).toInt()
                }
            }
            val tvUrl = TextView(this).apply {
                text = h.url
                textSize = 11.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(ThemeManager.accent())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (6 * d).toInt()
                }
            }
            card.addView(tvTitle)
            if (h.snippet.isNotBlank()) card.addView(tvSnippet)
            if (h.url.isNotBlank()) card.addView(tvUrl)
            resultsContainer.addView(card)
        }
    }

    private fun runAiSummary() {
        if (lastHits.isEmpty()) return
        val db = AppDatabase.get(this)
        val llm = db.resolveProviderSpec(Prefs.searchSummaryProviderId(), ProviderKind.LLM)
        if (llm == null) {
            Toast.makeText(this, "请先配置至少一个 LLM 模型以使用 AI 总结", Toast.LENGTH_SHORT).show()
            return
        }
        btnAiSummary.isEnabled = false
        cardSummary.visibility = View.VISIBLE
        tvSummary.text = "正在用 ${llm.name} (${llm.model}) 提炼要点..."

        val raw = buildString {
            lastHits.forEachIndexed { idx, h -> append("${idx + 1}. ${h.title}\n${h.snippet}\n") }
        }
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                LlmClient.chat(
                    llm,
                    listOf(
                        LlmMessage("system", "你是信息整理助手。请根据以下搜索结果，用清晰简洁的中文提炼核心要点与结论（150~350字）。"),
                        LlmMessage("user", "搜索词：$lastQuery\n\n搜索结果：\n$raw")
                    ),
                    temperatureOverride = 0.2f,
                    maxTokensOverride = 600
                )
            }
            btnAiSummary.isEnabled = true
            tvSummary.text = res.getOrElse { "总结失败：${it.message}" }
        }
    }
}
