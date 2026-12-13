package com.aichat.local.data

import com.aichat.local.App
import com.aichat.local.model.Character
import com.aichat.local.model.ProviderConfig
import com.aichat.local.util.AppLogger

data class UsageRecord(
    val id: Long = 0L,
    val ts: Long = System.currentTimeMillis(),
    val kind: String,               // LLM | TTS | IMAGE | EMBEDDING | RERANK | ASR | SEARCH
    val providerName: String,
    val model: String,
    val characterId: String = "",
    val characterName: String = "",
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val charsCount: Int = 0,
    val durationMs: Long = 0L,
    val success: Boolean = true
)

data class UsageBucket(
    val label: String,
    val tokens: Long,
    val calls: Int
)

data class UsageGroupStat(
    val key: String,
    val title: String,
    val subtitle: String,
    val calls: Int,
    val tokens: Long,
    val promptTokens: Long,
    val completionTokens: Long,
    val chars: Long,
    val avgMs: Long
)

/**
 * 全链路用量采集器（通过 ThreadLocal 自动归因到当前会话角色，零侵入底层 API 签名）
 */
object UsageTracker {

    private data class CharCtx(val id: String, val name: String)
    private val currentChar = ThreadLocal<CharCtx?>()

    fun <T> withCharacter(ch: Character?, block: () -> T): T {
        val prev = currentChar.get()
        if (ch != null) currentChar.set(CharCtx(ch.id, ch.name))
        return try {
            block()
        } finally {
            if (prev != null) currentChar.set(prev) else currentChar.remove()
        }
    }

    fun setCharacter(id: String, name: String) {
        currentChar.set(CharCtx(id, name))
    }

    fun clearCharacter() {
        currentChar.remove()
    }

    /** 中文按 ~1.4 字符/token、英文按 ~4 字符/token 估算，仅在接口未返回 usage 时兜底 */
    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        var cjk = 0
        var ascii = 0
        for (c in text) {
            if (c.code > 127) cjk++ else ascii++
        }
        return (cjk * 0.72f + ascii * 0.28f).toInt().coerceAtLeast(1)
    }

    fun record(
        kind: String,
        provider: ProviderConfig?,
        promptTokens: Int = 0,
        completionTokens: Int = 0,
        totalTokens: Int = promptTokens + completionTokens,
        charsCount: Int = 0,
        durationMs: Long = 0L,
        success: Boolean = true
    ) {
        try {
            val ctx = App.ctx
            val cc = currentChar.get()
            AppDatabase.get(ctx).insertUsageLog(
                UsageRecord(
                    ts = System.currentTimeMillis(),
                    kind = kind,
                    providerName = provider?.name?.ifBlank { kind } ?: kind,
                    model = provider?.model?.ifBlank { provider.presetKey.ifBlank { kind } } ?: kind,
                    characterId = cc?.id.orEmpty(),
                    characterName = cc?.name.orEmpty(),
                    promptTokens = promptTokens.coerceAtLeast(0),
                    completionTokens = completionTokens.coerceAtLeast(0),
                    totalTokens = totalTokens.coerceAtLeast(0),
                    charsCount = charsCount.coerceAtLeast(0),
                    durationMs = durationMs.coerceAtLeast(0L),
                    success = success
                )
            )
        } catch (e: Exception) {
            AppLogger.w("UsageTracker", "Failed to record usage: ${e.message}")
        }
    }
}
