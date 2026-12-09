package com.aichat.local.model

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object ProviderKind {
    const val LLM = "LLM"
    const val TTS = "TTS"
    const val ASR = "ASR"
    const val IMAGE = "IMAGE"
    const val EMBEDDING = "EMBEDDING"
    const val RERANK = "RERANK"
}

object TtsProtocol {
    const val SYSTEM_TTS = "SYSTEM_TTS"       // 本机系统原生 Android TTS（免费离线默认）
    const val MIMO_CHAT = "MIMO_CHAT"         // 小米 MiMo: POST /chat/completions + audio
    const val OPENAI_SPEECH = "OPENAI_SPEECH" // OpenAI / 硅基流动 / 自定义: POST /audio/speech
}

/**
 * 供应商渠道下的单个模型条目及其独立推理参数。
 */
data class ModelEntry(
    var id: String,
    var temperature: Float = 0.7f,
    var maxTokens: Int = 2048,
    var topP: Float = 1.0f,
    var presencePenalty: Float = 0f,
    var frequencyPenalty: Float = 0f,
    var supportVision: Boolean = false,
    var supportThinking: Boolean = false,
    var supportTools: Boolean = true,
    var supportWebSearch: Boolean = false
)

data class ProviderConfig(
    val id: String = newId(),
    var kind: String,
    var name: String,
    var presetKey: String = "custom",
    var protocol: String = "",
    var baseUrl: String = "",
    var apiKey: String = "",
    var model: String = "",
    var defaultVoice: String = "",
    var temperature: Float = 0.7f,
    var maxTokens: Int = 2048,
    var topP: Float = 1.0f,
    var presencePenalty: Float = 0f,
    var frequencyPenalty: Float = 0f,
    var supportVision: Boolean = false,
    var isDefault: Boolean = false,
    var modelsJson: String = ""
) {
    /**
     * 解析当前渠道下配置的所有模型列表；兼容旧版单模型配置。
     */
    fun parsedModels(): List<ModelEntry> {
        val out = mutableListOf<ModelEntry>()
        if (modelsJson.isNotBlank()) {
            try {
                val arr = JSONArray(modelsJson)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val mid = o.optString("id").trim()
                    if (mid.isEmpty()) continue
                    out.add(
                        ModelEntry(
                            id = mid,
                            temperature = o.optDouble("temperature", temperature.toDouble()).toFloat().coerceIn(0f, 2f),
                            maxTokens = o.optInt("maxTokens", maxTokens).coerceIn(64, 65536),
                            topP = o.optDouble("topP", 1.0).toFloat().coerceIn(0.05f, 1.0f),
                            presencePenalty = o.optDouble("presencePenalty", 0.0).toFloat().coerceIn(-2f, 2f),
                            frequencyPenalty = o.optDouble("frequencyPenalty", 0.0).toFloat().coerceIn(-2f, 2f),
                            supportVision = o.optBoolean("supportVision", supportVision),
                            supportThinking = o.optBoolean("supportThinking", false),
                            supportTools = o.optBoolean("supportTools", true),
                            supportWebSearch = o.optBoolean("supportWebSearch", false)
                        )
                    )
                }
            } catch (_: Exception) {}
        }
        if (out.isEmpty() && model.isNotBlank()) {
            out.add(
                ModelEntry(
                    id = model,
                    temperature = temperature,
                    maxTokens = maxTokens,
                    topP = topP,
                    presencePenalty = presencePenalty,
                    frequencyPenalty = frequencyPenalty,
                    supportVision = supportVision
                )
            )
        }
        return out
    }

    /**
     * 绑定指定模型及其独立参数，返回可直接传给 LlmClient 的 ProviderConfig 副本。
     */
    fun withModel(modelId: String?): ProviderConfig {
        val list = parsedModels()
        val entry = if (!modelId.isNullOrBlank()) {
            list.firstOrNull { it.id == modelId }
        } else {
            list.firstOrNull { it.id == model } ?: list.firstOrNull()
        }
        if (entry != null) {
            return copy(
                model = entry.id,
                temperature = entry.temperature,
                maxTokens = entry.maxTokens,
                topP = entry.topP,
                presencePenalty = entry.presencePenalty,
                frequencyPenalty = entry.frequencyPenalty,
                supportVision = entry.supportVision
            )
        }
        return if (!modelId.isNullOrBlank()) copy(model = modelId) else this
    }

    companion object {
        fun encodeModels(list: List<ModelEntry>): String {
            val arr = JSONArray()
            for (m in list) {
                if (m.id.isBlank()) continue
                arr.put(
                    JSONObject()
                        .put("id", m.id.trim())
                        .put("temperature", m.temperature.toDouble())
                        .put("maxTokens", m.maxTokens)
                        .put("topP", m.topP.toDouble())
                        .put("presencePenalty", m.presencePenalty.toDouble())
                        .put("frequencyPenalty", m.frequencyPenalty.toDouble())
                        .put("supportVision", m.supportVision)
                        .put("supportThinking", m.supportThinking)
                        .put("supportTools", m.supportTools)
                        .put("supportWebSearch", m.supportWebSearch)
                )
            }
            return arr.toString()
        }

        fun makeSpec(providerId: String, modelId: String): String =
            if (modelId.isBlank()) providerId else "$providerId::$modelId"

        fun splitSpec(spec: String): Pair<String, String?> {
            val idx = spec.indexOf("::")
            return if (idx > 0) {
                spec.substring(0, idx) to spec.substring(idx + 2).ifBlank { null }
            } else {
                spec to null
            }
        }
        fun newId(): String = UUID.randomUUID().toString()

        val MIMO_VOICES = arrayOf(
            "茉莉", "冰糖", "苏打", "白桦",
            "mimo_default", "default_zh", "default_en",
            "Mia", "Chloe", "Milo", "Dean"
        )

        val OPENAI_VOICES = arrayOf("alloy", "echo", "fable", "onyx", "nova", "shimmer")

        fun llmPresets(): List<ProviderConfig> = listOf(
            ProviderConfig(kind = ProviderKind.LLM, name = "DeepSeek", presetKey = "deepseek", baseUrl = "https://api.deepseek.com/v1", model = "deepseek-flash", supportVision = true),
            ProviderConfig(kind = ProviderKind.LLM, name = "OpenAI", presetKey = "openai", baseUrl = "https://api.openai.com/v1", model = "gpt-4o-mini", supportVision = true),
            ProviderConfig(kind = ProviderKind.LLM, name = "Google Gemini (兼容)", presetKey = "gemini", baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai", model = "gemini-2.5-flash", supportVision = true),
            ProviderConfig(kind = ProviderKind.LLM, name = "硅基流动 SiliconFlow", presetKey = "siliconflow", baseUrl = "https://api.siliconflow.cn/v1", model = "Qwen/Qwen2.5-72B-Instruct"),
            ProviderConfig(kind = ProviderKind.LLM, name = "通义千问 DashScope", presetKey = "qwen", baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1", model = "qwen-plus", supportVision = true),
            ProviderConfig(kind = ProviderKind.LLM, name = "智谱 GLM", presetKey = "zhipu", baseUrl = "https://open.bigmodel.cn/api/paas/v4", model = "glm-4-flash"),
            ProviderConfig(kind = ProviderKind.LLM, name = "OpenRouter", presetKey = "openrouter", baseUrl = "https://openrouter.ai/api/v1", model = "anthropic/claude-3.5-sonnet", supportVision = true),
            ProviderConfig(kind = ProviderKind.LLM, name = "Ollama 局域网本地模型", presetKey = "ollama", baseUrl = "http://192.168.1.100:11434/v1", model = "qwen2.5:7b"),
            ProviderConfig(kind = ProviderKind.LLM, name = "自定义 OpenAI 兼容", presetKey = "custom", baseUrl = "https://", model = "")
        )

        fun ttsPresets(): List<ProviderConfig> = listOf(
            ProviderConfig(kind = ProviderKind.TTS, name = "系统 TTS（本机离线）", presetKey = "system_tts", protocol = TtsProtocol.SYSTEM_TTS, baseUrl = "system://tts", model = "android-tts", defaultVoice = "默认"),
            ProviderConfig(kind = ProviderKind.TTS, name = "小米 MiMo TTS", presetKey = "mimo", protocol = TtsProtocol.MIMO_CHAT, baseUrl = "https://api.xiaomimimo.com/v1", model = "mimo-v2.5-tts", defaultVoice = "冰糖"),
            ProviderConfig(kind = ProviderKind.TTS, name = "小米 MiMo (Token Plan)", presetKey = "mimo_tp", protocol = TtsProtocol.MIMO_CHAT, baseUrl = "https://token-plan-cn.xiaomimimo.com/v1", model = "mimo-v2.5-tts", defaultVoice = "冰糖"),
            ProviderConfig(kind = ProviderKind.TTS, name = "OpenAI TTS", presetKey = "openai_tts", protocol = TtsProtocol.OPENAI_SPEECH, baseUrl = "https://api.openai.com/v1", model = "tts-1", defaultVoice = "nova"),
            ProviderConfig(kind = ProviderKind.TTS, name = "硅基流动 CosyVoice2", presetKey = "sf_tts", protocol = TtsProtocol.OPENAI_SPEECH, baseUrl = "https://api.siliconflow.cn/v1", model = "FunAudioLLM/CosyVoice2-0.5B", defaultVoice = "FunAudioLLM/CosyVoice2-0.5B:anna"),
            ProviderConfig(kind = ProviderKind.TTS, name = "自定义 OpenAI 兼容 TTS", presetKey = "custom_tts", protocol = TtsProtocol.OPENAI_SPEECH, baseUrl = "https://", model = "tts-1", defaultVoice = "alloy")
        )

        fun asrPresets(): List<ProviderConfig> = listOf(
            ProviderConfig(kind = ProviderKind.ASR, name = "硅基流动 SenseVoice (推荐中文)", presetKey = "sf_asr", baseUrl = "https://api.siliconflow.cn/v1", model = "FunAudioLLM/SenseVoiceSmall"),
            ProviderConfig(kind = ProviderKind.ASR, name = "Groq Whisper Turbo", presetKey = "groq_asr", baseUrl = "https://api.groq.com/openai/v1", model = "whisper-large-v3-turbo"),
            ProviderConfig(kind = ProviderKind.ASR, name = "OpenAI Whisper", presetKey = "openai_asr", baseUrl = "https://api.openai.com/v1", model = "whisper-1"),
            ProviderConfig(kind = ProviderKind.ASR, name = "自定义 OpenAI 兼容 ASR", presetKey = "custom_asr", baseUrl = "https://", model = "whisper-1")
        )

        fun imagePresets(): List<ProviderConfig> = listOf(
            ProviderConfig(kind = ProviderKind.IMAGE, name = "硅基流动 Kolors", presetKey = "sf_img", baseUrl = "https://api.siliconflow.cn/v1", model = "Kwai-Kolors/Kolors"),
            ProviderConfig(kind = ProviderKind.IMAGE, name = "硅基流动 FLUX.1-schnell", presetKey = "sf_flux", baseUrl = "https://api.siliconflow.cn/v1", model = "black-forest-labs/FLUX.1-schnell"),
            ProviderConfig(kind = ProviderKind.IMAGE, name = "OpenAI GPT-Image / DALL-E", presetKey = "openai_img", baseUrl = "https://api.openai.com/v1", model = "gpt-image-1"),
            ProviderConfig(kind = ProviderKind.IMAGE, name = "智谱 CogView-4", presetKey = "zhipu_img", baseUrl = "https://open.bigmodel.cn/api/paas/v4", model = "cogview-4-250304"),
            ProviderConfig(kind = ProviderKind.IMAGE, name = "自定义 OpenAI 兼容生图", presetKey = "custom_img", baseUrl = "https://", model = "")
        )

        fun embeddingPresets(): List<ProviderConfig> = listOf(
            ProviderConfig(kind = ProviderKind.EMBEDDING, name = "本机离线向量模型 (BGE-zh)", presetKey = "local_emb", baseUrl = "local://embedding", model = "bge-small-zh-v1.5-q8"),
            ProviderConfig(kind = ProviderKind.EMBEDDING, name = "硅基流动 BGE-M3 (推荐中文)", presetKey = "sf_emb", baseUrl = "https://api.siliconflow.cn/v1", model = "BAAI/bge-m3"),
            ProviderConfig(kind = ProviderKind.EMBEDDING, name = "OpenAI Embedding", presetKey = "openai_emb", baseUrl = "https://api.openai.com/v1", model = "text-embedding-3-small"),
            ProviderConfig(kind = ProviderKind.EMBEDDING, name = "智谱 Embedding-3", presetKey = "zhipu_emb", baseUrl = "https://open.bigmodel.cn/api/paas/v4", model = "embedding-3"),
            ProviderConfig(kind = ProviderKind.EMBEDDING, name = "通义 text-embedding-v3", presetKey = "qwen_emb", baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1", model = "text-embedding-v3"),
            ProviderConfig(kind = ProviderKind.EMBEDDING, name = "Ollama 本地 Embedding", presetKey = "ollama_emb", baseUrl = "http://192.168.1.100:11434/v1", model = "bge-m3"),
            ProviderConfig(kind = ProviderKind.EMBEDDING, name = "自定义 Embedding", presetKey = "custom_emb", baseUrl = "https://", model = "")
        )

        fun rerankPresets(): List<ProviderConfig> = listOf(
            ProviderConfig(kind = ProviderKind.RERANK, name = "本机离线重排序模型 (ONNX)", presetKey = "local_rerank", baseUrl = "local://rerank", model = "minilm-rerank-q8"),
            ProviderConfig(kind = ProviderKind.RERANK, name = "硅基流动 BGE-Reranker-v2-M3", presetKey = "sf_rerank", baseUrl = "https://api.siliconflow.cn/v1", model = "BAAI/bge-reranker-v2-m3"),
            ProviderConfig(kind = ProviderKind.RERANK, name = "Jina Reranker v2", presetKey = "jina_rerank", baseUrl = "https://api.jina.ai/v1", model = "jina-reranker-v2-base-multilingual"),
            ProviderConfig(kind = ProviderKind.RERANK, name = "Cohere Rerank", presetKey = "cohere_rerank", baseUrl = "https://api.cohere.com/v1", model = "rerank-multilingual-v3.0"),
            ProviderConfig(kind = ProviderKind.RERANK, name = "自定义 Rerank (/rerank)", presetKey = "custom_rerank", baseUrl = "https://", model = "")
        )
    }
}
