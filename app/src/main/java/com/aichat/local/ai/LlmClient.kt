package com.aichat.local.ai

import android.util.Base64
import com.aichat.local.App
import com.aichat.local.data.UsageTracker
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.util.AppLogger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class LlmMessage(
    val role: String,       // "system" | "user" | "assistant"
    val text: String,
    val imagePath: String? = null
)

object LlmClient {

    private fun buildMessagesJson(provider: ProviderConfig, messages: List<LlmMessage>): JSONArray {
        val arr = JSONArray()
        for (m in messages) {
            if (m.imagePath != null && provider.supportVision && File(m.imagePath).exists()) {
                val b64 = try {
                    Base64.encodeToString(File(m.imagePath).readBytes(), Base64.NO_WRAP)
                } catch (_: Exception) {
                    null
                }
                if (b64 != null) {
                    val parts = JSONArray()
                    if (m.text.isNotBlank()) {
                        parts.put(JSONObject().put("type", "text").put("text", m.text))
                    }
                    parts.put(
                        JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                    )
                    arr.put(JSONObject().put("role", m.role).put("content", parts))
                    continue
                }
            }
            arr.put(JSONObject().put("role", m.role).put("content", m.text))
        }
        return arr
    }

    private fun buildRequest(
        provider: ProviderConfig,
        messages: List<LlmMessage>,
        stream: Boolean,
        temperatureOverride: Float?,
        maxTokensOverride: Int?
    ): Request {
        val base = provider.baseUrl.trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val body = JSONObject()
            .put("model", provider.model)
            .put("messages", buildMessagesJson(provider, messages))
            .put("stream", stream)
            .put("temperature", (temperatureOverride ?: provider.temperature).toDouble())
            .put("max_tokens", maxTokensOverride ?: provider.maxTokens)
        if (provider.topP in 0.05f..0.999f) {
            body.put("top_p", provider.topP.toDouble())
        }
        if (provider.presencePenalty != 0f) {
            body.put("presence_penalty", provider.presencePenalty.toDouble())
        }
        if (provider.frequencyPenalty != 0f) {
            body.put("frequency_penalty", provider.frequencyPenalty.toDouble())
        }

        val rb = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (stream) {
            rb.header("Accept", "text/event-stream")
        }
        if (provider.apiKey.isNotBlank()) {
            rb.header("Authorization", "Bearer ${provider.apiKey}")
        }
        return rb.build()
    }

    /**
     * 非流式调用 OpenAI 兼容 Chat Completions 接口（stream = false）。
     */
    fun chat(
        provider: ProviderConfig,
        messages: List<LlmMessage>,
        temperatureOverride: Float? = null,
        maxTokensOverride: Int? = null
    ): Result<String> {
        if (provider.baseUrl.isBlank() || provider.model.isBlank()) {
            return Result.failure(IllegalStateException("LLM 供应商配置不完整（缺少地址或模型名）"))
        }
        val req = buildRequest(provider, messages, stream = false, temperatureOverride, maxTokensOverride)
        val startMs = System.currentTimeMillis()
        val estPrompt = messages.sumOf { UsageTracker.estimateTokens(it.text) }
        return try {
            App.http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val costMs = System.currentTimeMillis() - startMs
                if (!resp.isSuccessful) {
                    AppLogger.e("LLM", "HTTP ${resp.code} (${costMs}ms) ${provider.name}/${provider.model}: ${raw.take(200)}")
                    UsageTracker.record(ProviderKind.LLM, provider, promptTokens = estPrompt, durationMs = costMs, success = false)
                    return Result.failure(RuntimeException("LLM 错误 (${resp.code}): ${raw.take(200)}"))
                }
                val root = JSONObject(raw)
                val msg = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                val content = msg?.optString("content", "")?.trim().orEmpty()
                val u = root.optJSONObject("usage")
                val pTok = u?.optInt("prompt_tokens", 0)?.takeIf { it > 0 } ?: estPrompt
                val cTok = u?.optInt("completion_tokens", 0)?.takeIf { it > 0 } ?: UsageTracker.estimateTokens(content)
                val tTok = u?.optInt("total_tokens", 0)?.takeIf { it > 0 } ?: (pTok + cTok)
                UsageTracker.record(ProviderKind.LLM, provider, pTok, cTok, tTok, content.length, costMs, content.isNotEmpty())
                AppLogger.i("LLM", "${provider.name}/${provider.model} (${costMs}ms) tokens=$tTok (in=$pTok, out=$cTok)")
                if (content.isEmpty()) {
                    Result.failure(RuntimeException("LLM 返回内容为空"))
                } else {
                    Result.success(content)
                }
            }
        } catch (e: Exception) {
            AppLogger.e("LLM", "${provider.name}/${provider.model} 请求异常", e)
            UsageTracker.record(ProviderKind.LLM, provider, promptTokens = estPrompt, durationMs = System.currentTimeMillis() - startMs, success = false)
            Result.failure(e)
        }
    }

    /**
     * 流式调用（SSE）：不用于打字机效果，专供分段引擎在遇到完整段落/句末时实时弹出独立气泡。
     */
    fun chatStream(
        provider: ProviderConfig,
        messages: List<LlmMessage>,
        onDelta: (String) -> Unit
    ): Result<String> {
        if (provider.baseUrl.isBlank() || provider.model.isBlank()) {
            return Result.failure(IllegalStateException("LLM 供应商配置不完整（缺少地址或模型名）"))
        }
        val req = buildRequest(provider, messages, stream = true, null, null)
        val startMs = System.currentTimeMillis()
        val estPrompt = messages.sumOf { UsageTracker.estimateTokens(it.text) }
        return try {
            App.http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    val costMs = System.currentTimeMillis() - startMs
                    AppLogger.e("LLM", "Stream HTTP ${resp.code} (${costMs}ms) ${provider.name}/${provider.model}: ${raw.take(200)}")
                    UsageTracker.record(ProviderKind.LLM, provider, promptTokens = estPrompt, durationMs = costMs, success = false)
                    return Result.failure(RuntimeException("LLM 流式错误 (${resp.code}): ${raw.take(200)}"))
                }
                val source = resp.body?.source() ?: return Result.failure(RuntimeException("空流式响应"))
                val full = StringBuilder()
                var pTok = 0
                var cTok = 0
                var tTok = 0
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    if (data.isEmpty()) continue
                    try {
                        val obj = JSONObject(data)
                        obj.optJSONObject("usage")?.let { u ->
                            val pt = u.optInt("prompt_tokens", 0)
                            val ct = u.optInt("completion_tokens", 0)
                            val tt = u.optInt("total_tokens", 0)
                            if (pt > 0) pTok = pt
                            if (ct > 0) cTok = ct
                            if (tt > 0) tTok = tt
                        }
                        val delta = obj.optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("delta")
                            ?.optString("content", "")
                            .orEmpty()
                        if (delta.isNotEmpty()) {
                            full.append(delta)
                            onDelta(delta)
                        }
                    } catch (e: Exception) {
                        AppLogger.d("LLM", "Skipped malformed SSE chunk: ${e.message}")
                    }
                }
                val out = full.toString().trim()
                val costMs = System.currentTimeMillis() - startMs
                val finalP = if (pTok > 0) pTok else estPrompt
                val finalC = if (cTok > 0) cTok else UsageTracker.estimateTokens(out)
                val finalT = if (tTok > 0) tTok else (finalP + finalC)
                UsageTracker.record(ProviderKind.LLM, provider, finalP, finalC, finalT, out.length, costMs, out.isNotEmpty())
                AppLogger.i("LLM", "Stream ${provider.name}/${provider.model} (${costMs}ms) tokens=$finalT")
                if (out.isEmpty()) Result.failure(RuntimeException("LLM 返回内容为空"))
                else Result.success(out)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun test(provider: ProviderConfig): Result<String> {
        return chat(
            provider,
            listOf(LlmMessage("user", "回复“连接成功”四个字即可。")),
            temperatureOverride = 0.1f,
            maxTokensOverride = 32
        )
    }
}
