package com.aichat.local.ai

import com.aichat.local.App
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class FetchedModelInfo(
    val id: String,
    val supportVision: Boolean,
    val supportThinking: Boolean = false,
    val supportTools: Boolean = true,
    val supportWebSearch: Boolean = false
)

/**
 * 从 OpenAI 兼容接口（或 Ollama / OpenRouter / NewAPI / OneAPI 等路由）自动拉取可用模型列表，
 * 并优先根据路由返回的能力/模态声明自动识别是否支持图像识别 (Vision)。
 */
object ModelFetcher {

    fun fetchModels(baseUrl: String, apiKey: String): Result<List<String>> =
        fetchModelInfos(baseUrl, apiKey).map { list -> list.map { it.id } }

    fun fetchModelInfos(baseUrl: String, apiKey: String): Result<List<FetchedModelInfo>> {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isBlank()) return Result.failure(IllegalArgumentException("请先填写 API Base URL"))
        val url = when {
            base.endsWith("/models") -> base
            else -> "$base/models"
        }
        val rb = Request.Builder().url(url).get()
        val key = apiKey.trim()
        if (key.isNotBlank()) {
            rb.header("Authorization", "Bearer $key")
            rb.header("api-key", key)
        }
        return try {
            App.http.newCall(rb.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(RuntimeException("获取模型失败 (${resp.code}): ${raw.take(160)}"))
                }
                val root = JSONObject(raw)
                val map = LinkedHashMap<String, FetchedModelInfo>()

                fun addObj(obj: JSONObject?) {
                    if (obj == null) return
                    val id = obj.optString("id").ifBlank { obj.optString("name") }.trim()
                    if (id.isEmpty()) return
                    val vision = detectVisionFromRouteJson(obj, id)
                    val thinking = detectThinkingFromRouteJson(obj, id)
                    val tools = detectToolsFromRouteJson(obj, id)
                    val web = detectWebSearchFromRouteJson(obj, id)
                    map[id] = FetchedModelInfo(
                        id = id,
                        supportVision = vision,
                        supportThinking = thinking,
                        supportTools = tools,
                        supportWebSearch = web
                    )
                }

                val data = root.optJSONArray("data")
                if (data != null) {
                    for (i in 0 until data.length()) addObj(data.optJSONObject(i))
                }
                val models = root.optJSONArray("models")
                if (models != null) {
                    for (i in 0 until models.length()) addObj(models.optJSONObject(i))
                }
                if (map.isEmpty()) {
                    return Result.failure(RuntimeException("接口未返回任何模型 ID"))
                }
                Result.success(map.values.sortedBy { it.id })
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 优先解析路由返回的模态/能力声明字段；若路由未提供任何声明字段，再按模型 ID 特征兜底识别。
     */
    fun detectVisionFromRouteJson(obj: JSONObject, modelId: String): Boolean {
        // 1. 显式布尔声明（NewAPI / OneAPI / 自定义网关常见）
        for (k in listOf("vision", "support_vision", "supports_vision", "multimodal")) {
            if (obj.has(k)) return obj.optBoolean(k, false)
        }

        // 2. capabilities 对象声明（如 capabilities.vision / capabilities.image_input / capabilities.multimodal）
        obj.optJSONObject("capabilities")?.let { cap ->
            var sawCap = false
            for (k in listOf("vision", "image_input", "image", "multimodal")) {
                if (cap.has(k)) {
                    sawCap = true
                    if (cap.optBoolean(k, false)) return true
                }
            }
            if (sawCap) return false
        }

        // 3. architecture.input_modalities / architecture.modality（OpenRouter & 标准多模态路由）
        obj.optJSONObject("architecture")?.let { arch ->
            arch.optJSONArray("input_modalities")?.let { arr ->
                if (arr.length() > 0) return arrayHasVision(arr)
            }
            val mod = arch.optString("modality").lowercase()
            if (mod.isNotBlank()) {
                return mod.contains("image") || mod.contains("vision") || mod.contains("multimodal")
            }
        }

        // 4. 顶层 input_modalities / modalities / supported_features / tags 数组
        for (k in listOf("input_modalities", "modalities", "supported_features", "features", "tags")) {
            obj.optJSONArray(k)?.let { arr ->
                if (arr.length() > 0) {
                    if (arrayHasVision(arr)) return true
                    if (k == "input_modalities" || k == "modalities") return false
                }
            }
        }

        // 5. 路由未返回能力字段时，按已知多模态模型 ID 规则兜底
        return inferVisionByModelId(modelId)
    }

    private fun arrayHasVision(arr: JSONArray): Boolean {
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).lowercase()
            if (v == "image" || v == "vision" || v == "multimodal" || v.contains("image") || v.contains("vision")) {
                return true
            }
        }
        return false
    }

    /**
     * 当路由接口未提供能力声明或用户手动输入模型 ID 时的视觉能力兜底推断
     */
    fun inferVisionByModelId(modelId: String): Boolean {
        val m = modelId.lowercase().trim()
        if (m.isEmpty()) return false
        if (m.contains("deepseek-flash") || m.contains("deepseek-vl")) return true
        if (m.contains("vision") || m.contains("-vl") || m.contains("_vl") || m.endsWith("vl") || m.contains("qvq")) return true
        if (m.contains("gpt-4o") || m.contains("gpt-4.1") || m.contains("gpt-5") || m.contains("chatgpt-4o")) return true
        if (Regex("(^|/|-)o[34](-|$)").containsMatchIn(m)) return true
        if (m.contains("claude-3") || m.contains("claude-4") || m.contains("claude-sonnet-4") || m.contains("claude-opus-4")) return true
        if (m.contains("gemini")) return true
        if (m.contains("glm-4v") || m.contains("glm-4.5v") || m.contains("glm-4.6v")) return true
        if (m.contains("llava") || m.contains("pixtral") || m.contains("internvl") || m.contains("minicpm-v") || m.contains("step-1v")) return true
        if (m.contains("grok-2-vision") || m.contains("grok-3") || m.contains("grok-4")) return true
        return false
    }

    fun detectThinkingFromRouteJson(obj: JSONObject, modelId: String): Boolean {
        for (k in listOf("reasoning", "thinking", "support_thinking", "supports_reasoning")) {
            if (obj.has(k)) return obj.optBoolean(k, false)
        }
        obj.optJSONObject("capabilities")?.let { cap ->
            for (k in listOf("reasoning", "thinking", "thought")) {
                if (cap.has(k)) return cap.optBoolean(k, false)
            }
        }
        obj.optJSONArray("supported_parameters")?.let { arr ->
            for (i in 0 until arr.length()) {
                val v = arr.optString(i).lowercase()
                if (v.contains("reasoning") || v.contains("thinking")) return true
            }
        }
        return inferThinkingByModelId(modelId)
    }

    fun inferThinkingByModelId(modelId: String): Boolean {
        val m = modelId.lowercase().trim()
        if (m.isEmpty()) return false
        if (m.contains("reasoner") || m.contains("thinking") || m.contains("qwq") || m.contains("qvq")) return true
        if (m.contains("deepseek-r1") || m.contains("r1-") || m.endsWith("-r1") || m.contains("glm-z1")) return true
        if (Regex("(^|/|-)o[134](-|$)").containsMatchIn(m)) return true
        if (m.contains("gemini-2.5") || m.contains("claude-3.7") || m.contains("claude-3-7") || m.contains("claude-4") || m.contains("claude-sonnet-4") || m.contains("claude-opus-4")) return true
        if (m.contains("grok-3-mini")) return true
        return false
    }

    fun detectToolsFromRouteJson(obj: JSONObject, modelId: String): Boolean {
        for (k in listOf("tools", "function_calling", "support_tools", "supports_tools")) {
            if (obj.has(k)) return obj.optBoolean(k, false)
        }
        obj.optJSONObject("capabilities")?.let { cap ->
            for (k in listOf("tools", "tool_use", "function_calling")) {
                if (cap.has(k)) return cap.optBoolean(k, false)
            }
        }
        obj.optJSONArray("supported_parameters")?.let { arr ->
            for (i in 0 until arr.length()) {
                val v = arr.optString(i).lowercase()
                if (v == "tools" || v == "tool_choice" || v == "functions") return true
            }
        }
        return inferToolsByModelId(modelId)
    }

    fun inferToolsByModelId(modelId: String): Boolean {
        val m = modelId.lowercase().trim()
        if (m.isEmpty()) return true
        if (m.contains("embed") || m.contains("rerank") || m.contains("whisper") || m.contains("tts") || m.contains("dall-e") || m.contains("flux") || m.contains("kolors")) {
            return false
        }
        return true
    }

    fun detectWebSearchFromRouteJson(obj: JSONObject, modelId: String): Boolean {
        for (k in listOf("web_search", "search", "online")) {
            if (obj.has(k)) return obj.optBoolean(k, false)
        }
        obj.optJSONObject("capabilities")?.let { cap ->
            for (k in listOf("web_search", "search")) {
                if (cap.has(k)) return cap.optBoolean(k, false)
            }
        }
        return inferWebSearchByModelId(modelId)
    }

    fun inferWebSearchByModelId(modelId: String): Boolean {
        val m = modelId.lowercase().trim()
        return m.contains("search") || m.contains(":online") || m.contains("sonar") || m.contains("perplexity")
    }
}
