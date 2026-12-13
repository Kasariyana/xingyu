package com.aichat.local.ui

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.WebSearchClient
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SearchConfigActivity : AppCompatActivity() {

    private lateinit var tvEngine: TextView
    private lateinit var tvSummaryLlm: TextView
    private lateinit var boxTavily: View
    private lateinit var boxSearxng: View
    private lateinit var etTavilyUrl: EditText
    private lateinit var etTavilyKey: EditText
    private lateinit var etSearxngUrl: EditText
    private lateinit var etSearxngKey: EditText
    private lateinit var etMaxResults: EditText

    private var engine = "tavily"
    private var summaryProviderId = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search_config)

        tvEngine = findViewById(R.id.tvEngine)
        tvSummaryLlm = findViewById(R.id.tvSummaryLlm)
        boxTavily = findViewById(R.id.boxTavily)
        boxSearxng = findViewById(R.id.boxSearxng)
        etTavilyUrl = findViewById(R.id.etTavilyUrl)
        etTavilyKey = findViewById(R.id.etTavilyKey)
        etSearxngUrl = findViewById(R.id.etSearxngUrl)
        etSearxngKey = findViewById(R.id.etSearxngKey)
        etMaxResults = findViewById(R.id.etMaxResults)

        engine = Prefs.searchEngine()
        summaryProviderId = Prefs.searchSummaryProviderId()
        etTavilyUrl.setText(Prefs.tavilyBaseUrl())
        etTavilyKey.setText(Prefs.tavilyApiKey())
        etSearxngUrl.setText(Prefs.searxngUrl())
        etSearxngKey.setText(Prefs.searxngApiKey())
        etMaxResults.setText(Prefs.searchMaxResults().toString())

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnSave).setOnClickListener {
            val checkUrl = if (engine == "searxng") etSearxngUrl.text.toString() else etTavilyUrl.text.toString()
            val checkKey = if (engine == "searxng") etSearxngKey.text.toString() else etTavilyKey.text.toString()
            if (checkKey.isNotBlank() && com.aichat.local.util.KeyVault.isPublicCleartextHttp(checkUrl)) {
                ModernSheet.showConfirm(
                    this,
                    title = "明文 HTTP 安全提醒",
                    message = "当前搜索接口为公网明文 http:// 且填写了 API Key，建议改用 https://，确定仍要保存吗？",
                    positiveText = "仍要保存",
                    negativeText = "返回修改"
                ) {
                    applyToPrefs()
                    Toast.makeText(this, "已保存联网搜索配置", Toast.LENGTH_SHORT).show()
                    finish()
                }
                return@setOnClickListener
            }
            applyToPrefs()
            Toast.makeText(this, "已保存联网搜索配置", Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<View>(R.id.rowEngine).setOnClickListener {
            val opts = arrayOf("Tavily API", "SearXNG 自建/公共实例")
            ModernSheet.showSingleChoice(this, "选择搜索引擎", opts, if (engine == "searxng") 1 else 0) { w ->
                engine = if (w == 1) "searxng" else "tavily"
                refreshUi()
            }
        }
        findViewById<View>(R.id.rowSummaryLlm).setOnClickListener { pickSummaryLlm() }
        findViewById<View>(R.id.btnTestSearch).setOnClickListener { testSearch() }
        refreshUi()
    }

    private fun applyToPrefs() {
        Prefs.setSearchEngine(engine)
        Prefs.setTavilyBaseUrl(etTavilyUrl.text.toString())
        Prefs.setTavilyApiKey(etTavilyKey.text.toString())
        Prefs.setSearxngUrl(etSearxngUrl.text.toString())
        Prefs.setSearxngApiKey(etSearxngKey.text.toString())
        Prefs.setSearchMaxResults(etMaxResults.text.toString().toIntOrNull() ?: 5)
        Prefs.setSearchSummaryProviderId(summaryProviderId)
    }

    private fun refreshUi() {
        tvEngine.text = if (engine == "searxng") "SearXNG" else "Tavily"
        boxTavily.visibility = if (engine == "searxng") View.GONE else View.VISIBLE
        boxSearxng.visibility = if (engine == "searxng") View.VISIBLE else View.GONE
        tvSummaryLlm.text = AppDatabase.get(this).formatProviderSpec(summaryProviderId, "跟随当前角色 LLM")
    }

    private fun pickSummaryLlm() {
        val labels = mutableListOf("跟随当前角色 LLM")
        val ids = mutableListOf("")
        for ((spec, label) in AppDatabase.get(this).listSelectableModels(ProviderKind.LLM)) {
            ids.add(spec)
            labels.add(label)
        }
        val cur = ids.indexOf(summaryProviderId).coerceAtLeast(0)
        ModernSheet.showSingleChoice(this, "选择搜索结果总结模型", labels.toTypedArray(), cur) { w ->
            summaryProviderId = ids[w]
            refreshUi()
        }
    }

    private fun testSearch() {
        applyToPrefs()
        Toast.makeText(this, "正在测试搜索...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val msg = withContext(Dispatchers.IO) {
                WebSearchClient.searchRaw("今日天气", 2).fold(
                    { hits -> "搜索成功，返回 ${hits.size} 条结果" },
                    { err -> "失败：${err.message}" }
                )
            }
            Toast.makeText(this@SearchConfigActivity, msg, Toast.LENGTH_LONG).show()
        }
    }
}
