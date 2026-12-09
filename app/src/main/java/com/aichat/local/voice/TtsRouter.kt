package com.aichat.local.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import com.aichat.local.App
import com.aichat.local.ai.PadEngine
import com.aichat.local.ai.ScheduleEngine
import com.aichat.local.data.UsageTracker
import com.aichat.local.model.Character
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.model.ScheduleAvailability
import com.aichat.local.model.ScheduleSlot
import com.aichat.local.model.TtsProtocol
import com.aichat.local.util.AppLogger
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 多供应商 TTS 统一路由（支持小米 MiMo Chat Completions Audio & 标准 OpenAI /audio/speech）。
 */
object TtsRouter {

    @Volatile private var activeCall: Call? = null

    fun cancelActive() {
        try { activeCall?.cancel() } catch (_: Exception) {}
        activeCall = null
    }

    fun cleanForSpeech(raw: String): String = raw
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("`[^`]+`"), " ")
        .replace(Regex("https?://\\S+"), " ")
        .replace(Regex("[*_#>~\\[\\]]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(500)

    fun synthesize(
        ctx: Context,
        provider: ProviderConfig,
        rawText: String,
        voiceOverride: String? = null,
        stylePrompt: String? = null
    ): Result<File> {
        val text = cleanForSpeech(rawText)
        if (text.isBlank()) return Result.failure(IllegalArgumentException("合成文本为空"))
        val protocol = provider.protocol.ifBlank {
            when {
                provider.presetKey == "system_tts" || provider.baseUrl.startsWith("system://") -> TtsProtocol.SYSTEM_TTS
                provider.baseUrl.contains("xiaomimimo", true) -> TtsProtocol.MIMO_CHAT
                else -> TtsProtocol.OPENAI_SPEECH
            }
        }
        if (protocol == TtsProtocol.SYSTEM_TTS) {
            return synthesizeSystemTts(ctx, text)
        }
        if (provider.baseUrl.isBlank()) return Result.failure(IllegalStateException("TTS 地址为空"))

        val voice = voiceOverride?.takeIf { it.isNotBlank() } ?: provider.defaultVoice.ifBlank {
            if (protocol == TtsProtocol.MIMO_CHAT) "mimo_default" else "alloy"
        }

        return if (protocol == TtsProtocol.MIMO_CHAT) {
            synthesizeMiMo(ctx, provider, text, voice, stylePrompt)
        } else {
            synthesizeOpenAiSpeech(ctx, provider, text, voice)
        }
    }

    private fun createTtsOnMainThread(ctx: Context, enginePkg: String?): TextToSpeech? {
        val initLatch = CountDownLatch(1)
        var initOk = false
        var instance: TextToSpeech? = null
        val main = Handler(Looper.getMainLooper())
        val runner = Runnable {
            try {
                val listener = TextToSpeech.OnInitListener { status ->
                    initOk = (status == TextToSpeech.SUCCESS)
                    initLatch.countDown()
                }
                instance = if (enginePkg.isNullOrBlank()) {
                    TextToSpeech(ctx.applicationContext, listener)
                } else {
                    TextToSpeech(ctx.applicationContext, listener, enginePkg)
                }
            } catch (_: Exception) {
                initOk = false
                initLatch.countDown()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) runner.run() else main.post(runner)
        if (initLatch.await(8, TimeUnit.SECONDS) && initOk && instance != null) {
            return instance
        }
        try { instance?.shutdown() } catch (_: Exception) {}
        return null
    }

    private fun synthesizeSystemTts(ctx: Context, text: String): Result<File> {
        val dir = File(ctx.cacheDir, "tts_cache").apply { mkdirs() }
        val out = File(dir, "sys_tts_${System.currentTimeMillis()}.wav")
        val synthLatch = CountDownLatch(1)
        var synthErr: String? = null
        var tts: TextToSpeech? = null
        try {
            // 1. 优先尝试手机默认系统 TTS 引擎（在主线程初始化兼容各国产 ROM）
            tts = createTtsOnMainThread(ctx, null)
            // 2. 若默认引擎绑定失败，枚举手机已安装的所有 TTS_SERVICE 引擎逐个回退尝试
            if (tts == null) {
                val engines = try {
                    ctx.packageManager.queryIntentServices(
                        Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0
                    ).mapNotNull { it.serviceInfo?.packageName }.distinct()
                } catch (_: Exception) { emptyList() }
                for (pkg in engines) {
                    tts = createTtsOnMainThread(ctx, pkg)
                    if (tts != null) break
                }
            }
            val engine = tts ?: return Result.failure(
                RuntimeException("系统 TTS 引擎初始化失败，请在手机「系统设置 → 无障碍/语言与输入法 → 文字转语音」确认已启用语音引擎")
            )
            val langRes = engine.setLanguage(Locale.CHINA)
            if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }
            val uid = "xy_${System.currentTimeMillis()}"
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == uid) synthLatch.countDown()
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == uid) {
                        synthErr = "系统 TTS 合成失败"
                        synthLatch.countDown()
                    }
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == uid) {
                        synthErr = "系统 TTS 合成失败 (code=$errorCode)"
                        synthLatch.countDown()
                    }
                }
            })
            val rc = engine.synthesizeToFile(text, Bundle(), out, uid)
            if (rc != TextToSpeech.SUCCESS) {
                return Result.failure(RuntimeException("系统 TTS 无法启动合成"))
            }
            if (!synthLatch.await(25, TimeUnit.SECONDS)) {
                return Result.failure(RuntimeException("系统 TTS 合成超时"))
            }
            if (synthErr != null) return Result.failure(RuntimeException(synthErr))
            if (!out.exists() || out.length() < 64) {
                return Result.failure(RuntimeException("系统 TTS 未生成有效音频"))
            }
            return Result.success(out)
        } catch (e: Exception) {
            return Result.failure(e)
        } finally {
            try { tts?.shutdown() } catch (_: Exception) {}
        }
    }

    private val TTS_STYLE_TAG_REGEX = Regex("\\[TTS_STYLE:([^\\]]+)\\]")

    fun isMiMoProvider(provider: ProviderConfig?): Boolean {
        if (provider == null) return false
        return provider.protocol == TtsProtocol.MIMO_CHAT ||
            provider.presetKey == "mimo" ||
            provider.presetKey == "mimo_tp" ||
            provider.baseUrl.contains("xiaomimimo.com", ignoreCase = true)
    }

    /** 默认开启 MiMo 自动情绪风格；存 "OFF" 表示手动关闭 */
    fun isMimoAutoStyleEnabled(ch: Character): Boolean = !ch.ttsStyle.equals("OFF", ignoreCase = true)

    /**
     * 生成给 LLM 动态判定小米 MiMo TTS 说话风格的预设映射提示词（仅在使用 MiMo 且开关开启时注入）
     */
    fun buildMimoStylePromptForLlm(): String = """
【小米 MiMo 语音风格映射指令】
当前回复可能通过小米 MiMo TTS 转为语音。请综合你此刻的情绪状态、日程场景与这句话的语气，从下方 MiMo 支持的风格词中选择 1~2 个最贴合的词，在全部回复的最后一行附带隐藏标签 `[TTS_STYLE:风格词]`（系统会自动剥离不会展示给对方）：
- 情绪类：开心、温柔、委屈、悲伤、愤怒、烦躁、紧张、惊讶、撒娇、慵懒、疲惫、困倦、平静
- 语态与场景类：悄悄话、低语、轻快、冷淡、语速稍快、语速稍慢
示例：`[TTS_STYLE:开心 轻快]`、`[TTS_STYLE:温柔 低语]`、`[TTS_STYLE:困倦 慵懒]`、`[TTS_STYLE:委屈 语速稍慢]`、`[TTS_STYLE:悄悄话]`。
    """.trimIndent() + "\n\n"

    /** 从 LLM 原始输出中剥离 [TTS_STYLE:...] 标签并返回 (纯文本, 风格词) */
    fun extractMimoStyleTag(rawText: String): Pair<String, String?> {
        val m = TTS_STYLE_TAG_REGEX.find(rawText)
        val cleaned = TTS_STYLE_TAG_REGEX.replace(rawText, "").trim()
        val style = m?.groupValues?.getOrNull(1)?.trim()?.take(24)?.takeIf { it.isNotEmpty() }
        return cleaned to style
    }

    /** 若 LLM 未输出风格标签，按当前 PAD 情绪与日程状态兜底映射 MiMo 风格词 */
    fun fallbackMimoStyle(ch: Character, slot: ScheduleSlot?): String {
        val hour = ScheduleEngine.currentHour()
        if (slot?.availability == ScheduleAvailability.SLEEPING || hour >= 23 || hour < 6) {
            return "困倦 低语"
        }
        val pad = PadEngine.currentPad(ch)
        return when {
            pad.p >= 0.45f && pad.a >= 0.30f -> "开心 轻快"
            pad.p >= 0.35f && pad.a < -0.20f -> "慵懒 温柔"
            pad.p >= 0.25f -> "温柔"
            pad.p <= -0.45f && pad.a >= 0.25f -> "愤怒 语速稍快"
            pad.p <= -0.45f && pad.d < 0f -> "委屈 语速稍慢"
            pad.p <= -0.35f -> "冷淡 疲惫"
            pad.a >= 0.45f -> "惊讶 轻快"
            pad.a <= -0.35f -> "困倦 语速稍慢"
            else -> "温柔 平静"
        }
    }

    private fun synthesizeMiMo(
        ctx: Context,
        provider: ProviderConfig,
        text: String,
        voice: String,
        stylePrompt: String?
    ): Result<File> {
        val base = provider.baseUrl.trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val cleanStyle = stylePrompt?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("OFF", true) && !it.equals("AUTO", true) }
        val primaryModel = provider.model.ifBlank { "mimo-v2.5-tts" }
        val primaryVoice = normalizeMiMoVoice(voice)

        val first = callMiMoOnce(ctx, provider, url, provider.apiKey, primaryModel, primaryVoice, "mp3", text, cleanStyle)
        if (first.isSuccess) return first

        val errMsg = first.exceptionOrNull()?.message.orEmpty()
        AppLogger.w("MiMoTTS", "首次合成失败 ($primaryModel / $primaryVoice): $errMsg")

        // 遇到 400，自动尝试标准兼容参数（mimo_default + wav + 不带额外 user 风格指令）重试
        if (errMsg.contains("(400)")) {
            val fallbacks = listOf(
                Triple(primaryModel, "mimo_default", "mp3"),
                Triple(primaryModel, "mimo_default", "wav"),
                Triple("mimo-v2-tts", "mimo_default", "wav")
            ).distinct()
            for ((fm, fv, ff) in fallbacks) {
                if (fm == primaryModel && fv == primaryVoice && ff == "mp3" && cleanStyle == null) continue
                AppLogger.i("MiMoTTS", "400 自动回退重试: model=$fm, voice=$fv, format=$ff")
                val retry = callMiMoOnce(ctx, provider, url, provider.apiKey, fm, fv, ff, text, null)
                if (retry.isSuccess) return retry
            }
        }
        return first
    }

    private fun normalizeMiMoVoice(rawVoice: String): String {
        val v = rawVoice.trim()
        if (v.isEmpty() || v == "默认") return "mimo_default"
        return v
    }

    private fun callMiMoOnce(
        ctx: Context,
        provider: ProviderConfig,
        url: String,
        apiKey: String,
        model: String,
        voice: String,
        format: String,
        text: String,
        cleanStyle: String?
    ): Result<File> {
        val startMs = System.currentTimeMillis()
        val messages = JSONArray()
        if (!cleanStyle.isNullOrBlank()) {
            messages.put(JSONObject().put("role", "user").put("content", "请用「$cleanStyle」的语气自然口语化朗读"))
        }
        messages.put(JSONObject().put("role", "assistant").put("content", text))

        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("audio", JSONObject().put("format", format).put("voice", voice))
            .toString()

        val rb = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (apiKey.isNotBlank()) {
            rb.header("Authorization", "Bearer $apiKey")
            rb.header("api-key", apiKey)
        }

        val call = App.http.newCall(rb.build())
        activeCall = call
        return try {
            call.execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val costMs = System.currentTimeMillis() - startMs
                if (!resp.isSuccessful) {
                    AppLogger.e("MiMoTTS", "HTTP ${resp.code} (${costMs}ms) model=$model voice=$voice fmt=$format resp=${raw.take(260)}")
                    UsageTracker.record(ProviderKind.TTS, provider, charsCount = text.length, durationMs = costMs, success = false)
                    return Result.failure(RuntimeException("MiMo TTS 错误 (${resp.code}): ${raw.take(180)}"))
                }
                val b64 = JSONObject(raw)
                    .optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optJSONObject("audio")
                    ?.optString("data").orEmpty()
                if (b64.isEmpty()) return Result.failure(RuntimeException("MiMo 未返回音频数据"))
                val dir = File(ctx.cacheDir, "tts_cache").apply { mkdirs() }
                val ext = if (format == "mp3") "mp3" else "wav"
                val out = File(dir, "tts_${System.currentTimeMillis()}.$ext")
                out.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                AppLogger.i("MiMoTTS", "合成成功 (${costMs}ms) model=$model voice=$voice len=${text.length}字")
                UsageTracker.record(ProviderKind.TTS, provider, charsCount = text.length, durationMs = costMs, success = true)
                Result.success(out)
            }
        } catch (e: Exception) {
            AppLogger.e("MiMoTTS", "请求异常", e)
            UsageTracker.record(ProviderKind.TTS, provider, charsCount = text.length, durationMs = System.currentTimeMillis() - startMs, success = false)
            Result.failure(e)
        } finally {
            if (activeCall == call) activeCall = null
        }
    }

    private fun synthesizeOpenAiSpeech(
        ctx: Context,
        provider: ProviderConfig,
        text: String,
        voice: String
    ): Result<File> {
        val base = provider.baseUrl.trimEnd('/')
        val url = if (base.endsWith("/audio/speech")) base else "$base/audio/speech"
        val body = JSONObject()
            .put("model", provider.model.ifBlank { "tts-1" })
            .put("input", text)
            .put("voice", voice)
            .put("response_format", "mp3")
            .toString()

        val rb = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (provider.apiKey.isNotBlank()) {
            rb.header("Authorization", "Bearer ${provider.apiKey}")
        }

        val call = App.http.newCall(rb.build())
        activeCall = call
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    return Result.failure(RuntimeException("TTS 错误 (${resp.code}): ${err.take(160)}"))
                }
                val bytes = resp.body?.bytes() ?: return Result.failure(RuntimeException("空音频响应"))
                if (bytes.isEmpty()) return Result.failure(RuntimeException("空音频数据"))
                val dir = File(ctx.cacheDir, "tts_cache").apply { mkdirs() }
                val out = File(dir, "tts_${System.currentTimeMillis()}.mp3")
                out.writeBytes(bytes)
                Result.success(out)
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            if (activeCall == call) activeCall = null
        }
    }
}
