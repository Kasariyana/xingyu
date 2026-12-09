package com.aichat.local.ai

import com.aichat.local.App
import com.aichat.local.model.ProviderConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.math.sqrt

object EmbeddingClient {

    fun embed(provider: ProviderConfig, input: String): Result<FloatArray> {
        if (provider.presetKey == "local_emb" || provider.baseUrl.startsWith("local://")) {
            return LocalEmbeddingManager.embed(App.ctx, input)
        }
        if (provider.baseUrl.isBlank() || provider.model.isBlank()) {
            return Result.failure(IllegalStateException("向量模型配置不完整"))
        }
        val base = provider.baseUrl.trimEnd('/')
        val url = if (base.endsWith("/embeddings")) base else "$base/embeddings"

        val body = JSONObject()
            .put("model", provider.model)
            .put("input", input.take(2000))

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
                    return Result.failure(RuntimeException("Embedding 错误 (${resp.code}): ${raw.take(180)}"))
                }
                val arr = JSONObject(raw)
                    .optJSONArray("data")
                    ?.optJSONObject(0)
                    ?.optJSONArray("embedding")
                    ?: return Result.failure(RuntimeException("未返回向量数组"))
                val out = FloatArray(arr.length())
                for (i in 0 until arr.length()) out[i] = arr.optDouble(i, 0.0).toFloat()
                if (out.isEmpty()) Result.failure(RuntimeException("向量为空")) else Result.success(out)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun cosineSim(a: FloatArray?, b: FloatArray?): Float {
        if (a == null || b == null || a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            na += av * av
            nb += bv * bv
        }
        val denom = sqrt(na) * sqrt(nb)
        if (denom <= 1e-12) return 0f
        return (dot / denom).toFloat().coerceIn(0f, 1f)
    }
}
