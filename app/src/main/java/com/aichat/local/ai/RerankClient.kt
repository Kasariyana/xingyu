package com.aichat.local.ai

import com.aichat.local.App
import com.aichat.local.model.ProviderConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class RerankHit(val index: Int, val score: Float)

object RerankClient {

    /**
     * 兼容硅基流动 / Jina / Cohere 标准 POST {baseUrl}/rerank 接口。
     */
    fun rerank(provider: ProviderConfig, query: String, documents: List<String>, topN: Int): Result<List<RerankHit>> {
        if (documents.isEmpty()) return Result.success(emptyList())
        if (provider.presetKey == "local_rerank" || provider.baseUrl.startsWith("local://")) {
            return LocalRerankManager.rerank(App.ctx, query, documents, topN).map { list ->
                list.map { RerankHit(it.first, it.second) }
            }
        }
        if (provider.baseUrl.isBlank() || provider.model.isBlank()) {
            return Result.failure(IllegalStateException("重排序模型配置不完整"))
        }
        val base = provider.baseUrl.trimEnd('/')
        val url = if (base.endsWith("/rerank")) base else "$base/rerank"

        val docs = JSONArray()
        for (d in documents) docs.put(d)

        val body = JSONObject()
            .put("model", provider.model)
            .put("query", query)
            .put("documents", docs)
            .put("top_n", topN.coerceAtMost(documents.size))

        val rb = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (provider.apiKey.isNotBlank()) {
            rb.header("Authorization", "Bearer ${provider.apiKey}")
        }

        return try {
            App.http.newCall(rb.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(RuntimeException("Rerank 错误 (${resp.code}): ${raw.take(180)}"))
                }
                val arr = JSONObject(raw).optJSONArray("results")
                    ?: return Result.failure(RuntimeException("Rerank 未返回 results"))
                val out = mutableListOf<RerankHit>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val idx = o.optInt("index", -1)
                    val score = o.optDouble("relevance_score", o.optDouble("score", 0.0)).toFloat()
                    if (idx in documents.indices) out.add(RerankHit(idx, score))
                }
                Result.success(out)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
