package com.aichat.local.ai

import android.content.Context
import com.aichat.local.App
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

data class SearchHit(val title: String, val url: String, val snippet: String)

/**
 * 联网搜索工具客户端：兼容 Tavily（支持多 Key 轮询与容错切换）与 SearXNG（支持 API Key），
 * 并支持用 LLM 将检索结果总结为精炼信息注入提示词。
 */
object WebSearchClient {

    private val tavilyCursor = AtomicInteger(0)

    fun isConfigured(): Boolean {
        return if (Prefs.searchEngine() == "searxng") {
            Prefs.searxngUrl().isNotBlank()
        } else {
            Prefs.tavilyApiKeysList().isNotEmpty()
        }
    }

    fun searchRaw(query: String, maxResults: Int = Prefs.searchMaxResults()): Result<List<SearchHit>> {
        val q = query.trim()
        if (q.isEmpty()) return Result.failure(IllegalArgumentException("搜索词为空"))
        return if (Prefs.searchEngine() == "searxng") {
            searchSearxng(q, maxResults)
        } else {
            searchTavily(q, maxResults)
        }
    }

    private fun searchSearxng(query: String, maxResults: Int): Result<List<SearchHit>> {
        val base = Prefs.searxngUrl().trim().trimEnd('/')
        if (base.isBlank()) return Result.failure(IllegalStateException("请先配置 SearXNG 地址"))
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = if (base.endsWith("/search")) "$base?q=$encoded&format=json" else "$base/search?q=$encoded&format=json"
        val rb = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
        val sKey = Prefs.searxngApiKey().trim()
        if (sKey.isNotBlank()) {
            rb.header("Authorization", "Bearer $sKey")
            rb.header("X-API-Key", sKey)
        }
        val req = rb.build()
        return try {
            App.http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return Result.failure(RuntimeException("SearXNG 错误 (${resp.code}): ${raw.take(160)}"))
                val arr = JSONObject(raw).optJSONArray("results")
                val out = mutableListOf<SearchHit>()
                if (arr != null) {
                    for (i in 0 until minOf(arr.length(), maxResults)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val title = o.optString("title").trim()
                        val link = o.optString("url").trim()
                        val content = o.optString("content").ifBlank { o.optString("snippet") }.trim()
                        if (title.isNotEmpty() || content.isNotEmpty()) {
                            out.add(SearchHit(title, link, content.take(360)))
                        }
                    }
                }
                Result.success(out)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun searchTavily(query: String, maxResults: Int): Result<List<SearchHit>> {
        val keys = Prefs.tavilyApiKeysList()
        if (keys.isEmpty()) return Result.failure(IllegalStateException("请先配置 Tavily API Key"))
        val url = Prefs.tavilyBaseUrl().trim().ifBlank { "https://api.tavily.com/search" }
        val startIdx = (tavilyCursor.getAndIncrement() and 0x7FFFFFFF) % keys.size
        var lastErr: Exception? = null

        for (attempt in keys.indices) {
            val apiKey = keys[(startIdx + attempt) % keys.size]
            val body = JSONObject()
                .put("api_key", apiKey)
                .put("query", query)
                .put("max_results", maxResults.coerceIn(1, 15))
                .put("search_depth", "basic")
                .put("include_answer", false)

            val req = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            try {
                App.http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        lastErr = RuntimeException("Tavily 错误 (${resp.code}): ${raw.take(160)}")
                        // 遇到限流/鉴权/服务端异常且还有备用 Key 时自动轮询下一个
                        if (attempt + 1 < keys.size) return@use
                        return Result.failure(lastErr!!)
                    }
                    val arr = JSONObject(raw).optJSONArray("results")
                    val out = mutableListOf<SearchHit>()
                    if (arr != null) {
                        for (i in 0 until minOf(arr.length(), maxResults)) {
                            val o = arr.optJSONObject(i) ?: continue
                            val title = o.optString("title").trim()
                            val link = o.optString("url").trim()
                            val content = o.optString("content").trim()
                            if (title.isNotEmpty() || content.isNotEmpty()) {
                                out.add(SearchHit(title, link, content.take(400)))
                            }
                        }
                    }
                    return Result.success(out)
                }
            } catch (e: Exception) {
                lastErr = e
            }
        }
        return Result.failure(lastErr ?: RuntimeException("Tavily 搜索失败"))
    }

    /**
     * 执行搜索并用 LLM 将原始结果提炼为干净、简洁的事实摘要，便于注入对话提示词。
     */
    fun searchAndSummarize(ctx: Context, query: String, fallbackLlm: ProviderConfig?): Result<String> {
        val hits = searchRaw(query).getOrElse { return Result.failure(it) }
        if (hits.isEmpty()) return Result.success("未检索到与「$query」相关的有效公开信息。")

        val rawText = buildString {
            hits.forEachIndexed { idx, h ->
                append("${idx + 1}. ${h.title}\n${h.snippet}\n")
            }
        }

        val db = AppDatabase.get(ctx)
        val sumPid = Prefs.searchSummaryProviderId()
        val sumLlm = (if (sumPid.isNotBlank()) db.resolveProviderSpec(sumPid) else null)
            ?: fallbackLlm
            ?: db.getDefaultProvider(ProviderKind.LLM)

        if (sumLlm == null) return Result.success(rawText.take(1000))

        val msgs = listOf(
            LlmMessage("system", "你是信息整理助手。请根据以下网页搜索结果，提炼出客观、准确、简洁的中文要点摘要（150~300字以内），去除广告与无关噪音，保留关键数字、日期与事实。"),
            LlmMessage("user", "搜索词：$query\n\n搜索结果：\n$rawText")
        )
        return LlmClient.chat(sumLlm, msgs, temperatureOverride = 0.2f, maxTokensOverride = 512)
            .recover { rawText.take(900) }
    }
}
