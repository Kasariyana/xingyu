package com.aichat.local.ai

import android.content.Context
import android.util.Log
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.MemoryItem
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.util.TimeUtil
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

data class MemoryRetrievalResult(
    val pinned: List<MemoryItem>,
    val recalled: List<MemoryItem>
)

data class SummarizeReport(
    val added: Int,
    val updated: Int,
    val forgotten: Int,
    val message: String
)

/**
 * 分角色长期记忆引擎（参考 LivingMemory 架构）：
 * 1. 阶段性整批总结：按真实用户对话轮次（N 轮）将整段对话浓缩为 1~2 条完整情景记忆，严禁逐条拆分；
 *    提取「有信息量的短语标签」而非空洞单词。
 * 2. 多路模糊混合检索：
 *    - 向量语义路（Embedding Cosine）
 *    - 模糊短语 + BM25-lite 词法路（中文 n-gram、去停用词字符重合、短语双向模糊匹配、编辑距离容错）
 *    - RRF 多路融合 + 重要性权重 + 艾宾浩斯时间衰减 + 可选 Rerank 精排
 * 3. 双层演进覆盖（LLM 显式 UPDATE + 向量余弦/模糊文本去重覆盖）与艾宾浩斯遗忘淘汰。
 */
object MemoryEngine {
    private const val TAG = "MemoryEngine"
    private const val PREFILTER_THRESHOLD = 400
    private const val MAX_CACHED_CHARS = 8

    private data class CachedMemories(
        val dbVersion: Long,
        val items: List<MemoryItem>
    )

    private val memoryCache = ConcurrentHashMap<String, CachedMemories>()

    private fun getCachedMemories(db: AppDatabase, characterId: String): List<MemoryItem> {
        val curVer = db.version.value
        val hit = memoryCache[characterId]
        if (hit != null && hit.dbVersion == curVer) return hit.items
        val fresh = db.getMemories(characterId)
        if (memoryCache.size >= MAX_CACHED_CHARS && !memoryCache.containsKey(characterId)) {
            memoryCache.clear()
        }
        memoryCache[characterId] = CachedMemories(curVer, fresh)
        return fresh
    }

    /**
     * 当单角色长期记忆积累超过阈值（默认 400 条）时，先用低开销信号预筛候选池，
     * 保留日期命中、关键词字符命中、高重要度与近期记忆，避免每轮全表扫描造成卡顿。
     */
    internal fun preFilterCandidates(
        candidates: List<MemoryItem>,
        targetDates: Set<String>,
        queryCoreChars: Set<Char>,
        nowMs: Long,
        maxPool: Int = PREFILTER_THRESHOLD
    ): List<MemoryItem> {
        if (candidates.size <= maxPool) return candidates
        val ninetyDaysMs = 90L * 24 * 3600 * 1000L
        return candidates.sortedByDescending { item ->
            var score = item.importance.coerceIn(1, 10) * 10
            if (targetDates.isNotEmpty() && formatDateTag(item.createdAt) in targetDates) {
                score += 1000
            }
            if ((nowMs - item.createdAt) in 0L..ninetyDaysMs) {
                score += 40
            }
            if (queryCoreChars.isNotEmpty()) {
                var hits = 0
                val text = item.content + " " + item.keywords
                for (c in queryCoreChars) {
                    if (text.indexOf(c) >= 0) {
                        hits++
                        if (hits >= 6) break
                    }
                }
                score += hits * 25
            }
            score
        }.take(maxPool)
    }

    private val STOP_CHARS = setOf(
        '的', '了', '是', '在', '我', '你', '他', '她', '它', '们', '这', '那',
        '和', '与', '就', '也', '都', '很', '吗', '呢', '吧', '啊', '哦', '呀',
        '嘛', '哈', '嗯', '噢', '着', '过', '把', '被', '让', '给', '到', '说',
        '去', '来', '有', '没', '不', '会', '要', '想', '个', '一', '下', '上'
    )

    /**
     * 艾宾浩斯遗忘保留度 R_decay ∈ (0, 1]
     */
    fun computeDecay(item: MemoryItem, nowMs: Long = System.currentTimeMillis()): Float {
        if (item.pinned) return 1.0f
        val halfLife = Prefs.forgetHalfLifeDays().coerceAtLeast(1f).toDouble()
        val deltaDays = ((nowMs - item.lastRecalledAt).coerceAtLeast(0L)) / (24.0 * 3600.0 * 1000.0)
        val strength = 1.0 + 0.35 * item.importance + 0.25 * ln(1.0 + item.recallCount.coerceAtLeast(0))
        val effectiveHalfLife = halfLife * strength
        return exp(-ln(2.0) * deltaDays / effectiveHalfLife).toFloat().coerceIn(0.01f, 1.0f)
    }

    /**
     * 综合留存强度（用于遗忘判定与 UI 展示）
     */
    fun computeRetention(item: MemoryItem, nowMs: Long = System.currentTimeMillis()): Float {
        if (item.pinned) return 1.0f
        val decay = computeDecay(item, nowMs)
        val impNorm = item.importance.coerceIn(1, 10) / 10f
        return (0.6f * decay + 0.4f * impNorm).coerceIn(0f, 1f)
    }

    /** 返回完整年份日期标签 yyyy-MM-dd */
    fun formatDateTag(ts: Long): String = ScheduleEngine.todayStr(ts)

    /** 构造带完整年份日期前缀的向量编码文本，避免跨年同日混淆 */
    fun buildEmbeddingText(content: String, keywords: String, ts: Long): String {
        val dateStr = formatDateTag(ts)
        return if (keywords.isBlank()) "[$dateStr] $content" else "[$dateStr] $content $keywords"
    }

    /**
     * 从用户提问中提取明确指向的历史/目标日期（统一解析为带完整年份的 yyyy-MM-dd，防止跨年同月同日误召回）：
     * - 显式带年：2025年12月5日 / 2025-12-05
     * - 相对年+月日：去年12月5号 / 前年3月1日 / 去年今天
     * - 相对日：昨天 / 前天 / 大前天
     * - 无年份月日（如“12月5号”）：自动推导为最近一次已发生的该日期（今年已过则取今年，今年未到则取去年）
     */
    fun extractExplicitTargetDates(query: String, nowMs: Long = System.currentTimeMillis()): Set<String> {
        val out = linkedSetOf<String>()
        val baseCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val curYear = baseCal.get(Calendar.YEAR)
        val curMonth = baseCal.get(Calendar.MONTH) + 1
        val curDay = baseCal.get(Calendar.DAY_OF_MONTH)

        fun fmt(y: Int, m: Int, d: Int): String? {
            if (m !in 1..12 || d !in 1..31) return null
            return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
        }
        fun offsetDays(days: Int): String {
            val c = Calendar.getInstance().apply {
                timeInMillis = nowMs
                add(Calendar.DAY_OF_YEAR, days)
            }
            return ScheduleEngine.todayStr(c.timeInMillis)
        }

        // 1. 相对日（不把泛泛的“今天”当强历史日期加权，避免普通闲聊干扰）
        if (query.contains("大前天")) out.add(offsetDays(-3))
        else if (query.contains("前天")) out.add(offsetDays(-2))
        if (query.contains("昨天") || query.contains("昨晚")) out.add(offsetDays(-1))

        // 2. 去年今天 / 前年今天
        if (query.contains("去年今天") || query.contains("去年的今天")) {
            fmt(curYear - 1, curMonth, curDay)?.let { out.add(it) }
        }
        if (query.contains("前年今天") || query.contains("前年的今天")) {
            fmt(curYear - 2, curMonth, curDay)?.let { out.add(it) }
        }

        // 记录已带年份匹配的区间，避免后续无年份正则重复命中
        val masked = StringBuilder(query)
        fun maskRange(r: IntRange) {
            for (i in r) if (i in masked.indices) masked.setCharAt(i, ' ')
        }

        // 3. 显式完整年份：2025年12月5日 / 2025-12-05 / 2025/12/5
        Regex("(20\\d{2})[年\\-/.](\\d{1,2})[月\\-/.](\\d{1,2})[日号]?").findAll(query).forEach { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return@forEach
            val mo = m.groupValues[2].toIntOrNull() ?: return@forEach
            val da = m.groupValues[3].toIntOrNull() ?: return@forEach
            fmt(y, mo, da)?.let { out.add(it) }
            maskRange(m.range)
        }

        // 4. 相对年份 + 月日：去年12月5号 / 前年3月1日 / 今年6月8日
        Regex("(去年|前年|今年)的?(\\d{1,2})[月\\-/.](\\d{1,2})[日号]?").findAll(masked.toString()).forEach { m ->
            val offset = when (m.groupValues[1]) {
                "去年" -> -1
                "前年" -> -2
                else -> 0
            }
            val mo = m.groupValues[2].toIntOrNull() ?: return@forEach
            val da = m.groupValues[3].toIntOrNull() ?: return@forEach
            fmt(curYear + offset, mo, da)?.let { out.add(it) }
            maskRange(m.range)
        }

        // 5. 无年份月日（如“12月5号”）：自动锁定最近一次已发生的完整年份，绝不串往年
        Regex("(\\d{1,2})月(\\d{1,2})[日号]?").findAll(masked.toString()).forEach { m ->
            val mo = m.groupValues[1].toIntOrNull() ?: return@forEach
            val da = m.groupValues[2].toIntOrNull() ?: return@forEach
            if (mo !in 1..12 || da !in 1..31) return@forEach
            val year = if (mo > curMonth || (mo == curMonth && da > curDay)) curYear - 1 else curYear
            fmt(year, mo, da)?.let { out.add(it) }
        }

        return out
    }

    /**
     * 多路模糊混合检索：向量语义 + 模糊短语/BM25 + 完整年份日期精准加权 + RRF 保底融合 + 可选 Rerank
     */
    fun retrieve(ctx: Context, character: Character, query: String): MemoryRetrievalResult {
        if (!Prefs.memoryGlobalEnabled() || !character.memoryEnabled) {
            return MemoryRetrievalResult(emptyList(), emptyList())
        }
        val db = AppDatabase.get(ctx)
        val all = getCachedMemories(db, character.id)
        if (all.isEmpty()) return MemoryRetrievalResult(emptyList(), emptyList())

        val pinned = all.filter { it.pinned }
        val topK = character.memoryInjectCount.coerceAtLeast(0)
        val rawCandidates = all.filter { !it.pinned }
        if (topK == 0 || rawCandidates.isEmpty() || query.isBlank()) {
            return MemoryRetrievalResult(pinned, emptyList())
        }

        val now = System.currentTimeMillis()
        val targetDates = extractExplicitTargetDates(query, now)
        val embQuery = if (targetDates.isNotEmpty()) "$query ${targetDates.joinToString(" ")}" else query

        val embProvider = db.getDefaultProvider(ProviderKind.EMBEDDING)
        val queryVec = if (embProvider != null && embProvider.baseUrl.isNotBlank()) {
            EmbeddingClient.embed(embProvider, embQuery).getOrNull()
        } else null

        val queryTokens = extractNgrams(query)
        val queryCoreChars = coreCharSet(query)
        val candidates = preFilterCandidates(rawCandidates, targetDates, queryCoreChars, now)
        val idfMap = buildIdfMap(candidates)

        // 1. 分别计算向量语义路与模糊词法/BM25 路原始得分
        val vecScores = HashMap<Long, Float>(candidates.size)
        val lexScores = HashMap<Long, Float>(candidates.size)
        for (item in candidates) {
            vecScores[item.id] = if (queryVec != null) EmbeddingClient.cosineSim(queryVec, item.embedding) else 0f
            lexScores[item.id] = fuzzyLexicalScore(query, queryTokens, queryCoreChars, item, idfMap)
        }

        // 2. LivingMemory 风格：查询内 Min-Max 归一化 + 跨路线共识加成 (Agreement Bonus)
        val vecActive = queryVec != null && vecScores.values.any { it > 0.05f }
        val lexActive = lexScores.values.any { it > 0.05f }
        val vecNorm = if (vecActive) minMaxNormalize(vecScores) else emptyMap()
        val lexNorm = if (lexActive) minMaxNormalize(lexScores) else emptyMap()

        val vecRank = if (vecActive) {
            candidates.sortedByDescending { vecScores[it.id] ?: 0f }.mapIndexed { idx, m -> m.id to idx }.toMap()
        } else emptyMap()
        val lexRank = if (lexActive) {
            candidates.sortedByDescending { lexScores[it.id] ?: 0f }.mapIndexed { idx, m -> m.id to idx }.toMap()
        } else emptyMap()

        val wVec = if (vecActive) Prefs.weightVector() else 0f
        val wKw = if (lexActive) Prefs.weightKeyword() else 0f
        val wImp = Prefs.weightImportance()
        val wRec = Prefs.weightRecency()
        val wSum = (wVec + wKw + wImp + wRec).coerceAtLeast(0.001f)
        val span = candidates.size.coerceAtLeast(1).toFloat()

        val scored = candidates.map { item ->
            val rawVec = vecScores[item.id] ?: 0f
            val rawLex = lexScores[item.id] ?: 0f
            val nVec = vecNorm[item.id] ?: 0f
            val nLex = lexNorm[item.id] ?: 0f
            val sImp = item.importance.coerceIn(1, 10) / 10f
            val sRec = computeDecay(item, now)

            var fused = (wVec * nVec + wKw * nLex + wImp * sImp + wRec * sRec) / wSum
            // 跨路线共识加成：向量与模糊词法双路均命中且排名接近时加分，抑制单路噪声
            if (vecActive && lexActive && rawVec >= 0.25f && rawLex >= 0.15f) {
                val rV = vecRank[item.id] ?: candidates.size
                val rL = lexRank[item.id] ?: candidates.size
                val agreement = 1f - (abs(rV - rL) / span)
                fused += 0.15f * agreement.coerceIn(0f, 1f)
            }
            var relevance = max(rawVec, rawLex)
            // 完整年份日期精准命中加权（仅匹配目标年份 yyyy-MM-dd，不串往年）
            if (targetDates.isNotEmpty() && formatDateTag(item.createdAt) in targetDates) {
                fused += 0.45f
                relevance = max(relevance, 0.55f)
            }
            Triple(item, fused, relevance)
        }.sortedByDescending { it.second }

        // 优先保留有一定相关度的记忆，若全都很低则兜底返回少量高分记忆
        val filtered = scored.filter { it.third >= 0.12f }.ifEmpty { scored.take(topK) }
        val pool = filtered.take(20).map { it.first }

        val rerankProvider = if (Prefs.rerankEnabled()) db.getDefaultProvider(ProviderKind.RERANK) else null
        val finalRecalled = if (rerankProvider != null && rerankProvider.baseUrl.isNotBlank() && pool.size > 1) {
            val docs = pool.map { m ->
                val dTag = formatDateTag(m.createdAt)
                if (m.keywords.isNotBlank()) "[$dTag] ${m.content}（短语标签：${m.keywords}）" else "[$dTag] ${m.content}"
            }
            val rr = RerankClient.rerank(rerankProvider, embQuery, docs, topK).getOrNull()
            if (rr != null && rr.isNotEmpty()) {
                val impW = Prefs.weightImportance()
                val recW = Prefs.weightRecency()
                val denom = 0.70f + impW + recW
                rr.map { hit ->
                    val item = pool[hit.index]
                    val fused = (0.70f * hit.score + impW * (item.importance / 10f) + recW * computeDecay(item, now)) / denom
                    item to fused
                }.sortedByDescending { it.second }.take(topK).map { it.first }
            } else {
                pool.take(topK)
            }
        } else {
            pool.take(topK)
        }

        db.markMemoriesRecalled(finalRecalled.map { it.id })
        return MemoryRetrievalResult(pinned, finalRecalled)
    }

    /**
     * 检查并执行整批阶段性 LLM 记忆总结 + 演进覆盖合并 + 遗忘清理：
     * - 严格按自然日分批总结，绝不跨天混在一起；
     * - 当日达到轮数阈值（默认 20 轮）触发总结；若存在前一天未总结的残留消息，则优先按天独立收尾；
     * - 日程进入睡觉时段后，由 summarizeAtBedtimeIfNeeded 触发当日未满 20 轮的睡前日终总结。
     */
    fun summarizeIfNeeded(ctx: Context, character: Character, force: Boolean = false): Result<SummarizeReport> {
        if (!force && (!Prefs.memoryGlobalEnabled() || !character.memoryEnabled)) {
            return Result.success(SummarizeReport(0, 0, 0, "未开启长期记忆"))
        }
        val db = AppDatabase.get(ctx)
        val freshChar = db.getCharacter(character.id) ?: return Result.failure(IllegalStateException("角色不存在"))
        val allNewMsgs = db.getMessagesAfter(freshChar.id, freshChar.lastSummarizedMsgId)
        if (allNewMsgs.isEmpty()) {
            return Result.success(SummarizeReport(0, 0, 0, "没有新的对话需要整理"))
        }

        val todayStr = ScheduleEngine.todayStr(System.currentTimeMillis())
        // 严格按自然日切分：始终只取最早未总结的那一整天，绝不跨天混在一起总结
        val firstDayStr = ScheduleEngine.todayStr(allNewMsgs.first().timestamp)
        val newMsgs = allNewMsgs.takeWhile { ScheduleEngine.todayStr(it.timestamp) == firstDayStr }
        val isPastDay = firstDayStr < todayStr

        val triggerTurns = Prefs.memoryTriggerTurns().coerceAtLeast(1)
        val userTurnCount = newMsgs.count { !it.fromBot }
        if (!force && !isPastDay && userTurnCount < triggerTurns) {
            return Result.success(SummarizeReport(0, 0, 0, "未达总结轮数（当前 $userTurnCount/$triggerTurns 轮）"))
        }
        if (newMsgs.isEmpty()) {
            return Result.success(SummarizeReport(0, 0, 0, "没有新的对话需要整理"))
        }

        val summaryLlm = resolveSummaryProvider(db, freshChar)
            ?: return Result.failure(IllegalStateException("请先在设置中配置 LLM 供应商"))

        val convoText = newMsgs.joinToString("\n") { m ->
            val ts = TimeUtil.formatFullTime(m.timestamp)
            val prefix = if (m.fromBot) "[Bot: ${freshChar.name} | $ts]" else "[${Prefs.myName()} | $ts]"
            "$prefix ${m.text}"
        }.take(7000)

        // 召回最相关的旧记忆提供给 LLM，用于语义演进覆盖判断
        val existingNonPinned = db.getMemories(freshChar.id).filter { !it.pinned }
        val relatedOld = findRelatedMemories(ctx, existingNonPinned, convoText, 6)
        val existingBlock = if (relatedOld.isEmpty()) {
            "（暂无已有记忆）"
        } else {
            relatedOld.joinToString("\n") { m ->
                "- [id=${m.id}] (重要度:${String.format("%.1f", m.importance / 10f)}, 分类:${m.category}) ${m.content} [短语:${m.keywords}]"
            }
        }

        val kwCount = Prefs.memoryKeywordCount()
        val baseSystem = Prefs.memorySummaryPrompt().replace("{keyword_count}", kwCount.toString())
        // 附带角色人设摘要，使第一人称回忆更贴合角色语气（前缀静态部分置前，利于 Prompt 缓存命中）
        val systemPrompt = if (freshChar.systemPrompt.isNotBlank()) {
            "$baseSystem\n\n# 你的角色设定摘要\n名字：${freshChar.name}\n${freshChar.systemPrompt.take(300)}"
        } else {
            "$baseSystem\n\n# 你的名字\n${freshChar.name}"
        }
        val currentDateTime = TimeUtil.formatFullTime(System.currentTimeMillis())
        val userPrompt = "【已有相关记忆】\n$existingBlock\n\n# 本次请求\n当前日期时间：$currentDateTime\n对话轮次：共约 ${userTurnCount.coerceAtLeast(1)} 轮\n\n# 对话历史\n$convoText"

        val llmRes = LlmClient.chat(
            summaryLlm,
            listOf(LlmMessage("system", systemPrompt), LlmMessage("user", userPrompt)),
            temperatureOverride = 0.2f,
            maxTokensOverride = 1200
        )
        if (llmRes.isFailure) {
            return Result.failure(llmRes.exceptionOrNull() ?: RuntimeException("记忆总结失败"))
        }

        // 质量门禁：过滤 importance <= 2（≤0.2）的无实质寒暄与过短摘要，硬上限最多 2 条
        val parsed = parseSummaryJson(llmRes.getOrNull().orEmpty(), kwCount)
            .filter { it.summary.length >= 8 && it.importance > 2 }
            .take(2)

        val embProvider = db.getDefaultProvider(ProviderKind.EMBEDDING)
        val overwriteOn = Prefs.overwriteEnabled()
        val overwriteSim = Prefs.overwriteSimThreshold()

        var added = 0
        var updated = 0
        val currentMemories = db.getMemories(freshChar.id).toMutableList()
        val batchTime = newMsgs.last().timestamp
        val now = System.currentTimeMillis()

        for (entry in parsed) {
            val emb = if (embProvider != null && embProvider.baseUrl.isNotBlank()) {
                EmbeddingClient.embed(embProvider, buildEmbeddingText(entry.summary, entry.keywords, batchTime)).getOrNull()
            } else null

            // 第一层：LLM 显式 UPDATE 演进覆盖
            if (overwriteOn && entry.action.equals("UPDATE", true) && entry.targetId != null) {
                val target = currentMemories.firstOrNull { it.id == entry.targetId && !it.pinned }
                if (target != null) {
                    val mergedKw = mergeKeywords(target.keywords, entry.keywords, kwCount)
                    val upd = target.copy(
                        content = entry.summary,
                        keywords = mergedKw,
                        category = entry.category,
                        importance = maxOf(target.importance, entry.importance),
                        embedding = emb ?: target.embedding,
                        updatedAt = now,
                        lastRecalledAt = now
                    )
                    db.updateMemory(upd)
                    currentMemories.removeAll { it.id == upd.id }
                    currentMemories.add(upd)
                    updated++
                    continue
                }
            }

            // 第二层：向量余弦相似度（或无向量时的模糊文本重合度）去重覆盖
            if (overwriteOn) {
                val bestDup = if (emb != null) {
                    currentMemories
                        .filter { !it.pinned && it.embedding != null }
                        .map { it to EmbeddingClient.cosineSim(emb, it.embedding) }
                        .maxByOrNull { it.second }
                        ?.takeIf { it.second >= overwriteSim }
                } else {
                    val newGrams = extractNgrams("${entry.summary} ${entry.keywords}")
                    currentMemories
                        .filter { !it.pinned }
                        .map { it to diceSimilarity(newGrams, extractNgrams("${it.content} ${it.keywords}")) }
                        .maxByOrNull { it.second }
                        ?.takeIf { it.second >= 0.72f }
                }
                if (bestDup != null) {
                    val target = bestDup.first
                    val upd = target.copy(
                        content = entry.summary,
                        keywords = mergeKeywords(target.keywords, entry.keywords, kwCount),
                        category = entry.category,
                        importance = maxOf(target.importance, entry.importance),
                        embedding = emb ?: target.embedding,
                        updatedAt = now,
                        lastRecalledAt = now
                    )
                    db.updateMemory(upd)
                    currentMemories.removeAll { it.id == upd.id }
                    currentMemories.add(upd)
                    updated++
                    continue
                }
            }

            val inserted = db.insertMemory(
                MemoryItem(
                    characterId = freshChar.id,
                    content = entry.summary,
                    keywords = entry.keywords,
                    category = entry.category,
                    importance = entry.importance,
                    pinned = false,
                    embedding = emb,
                    createdAt = batchTime,
                    updatedAt = now,
                    lastRecalledAt = now,
                    recallCount = 0
                )
            )
            currentMemories.add(inserted)
            added++
        }

        db.setLastSummarizedMsgId(freshChar.id, newMsgs.last().id)

        val forgotten = if (Prefs.forgettingEnabled()) pruneForgotten(ctx, freshChar.id) else 0
        val msg = "已汇总 ${userTurnCount.coerceAtLeast(1)} 轮对话：新增 $added 条，演进更新 $updated 条" +
            if (forgotten > 0) "，遗忘清理 $forgotten 条" else ""
        Log.i(TAG, "[${freshChar.name}] ($firstDayStr) $msg")
        return Result.success(SummarizeReport(added, updated, forgotten, msg))
    }

    /**
     * 睡前 / 跨日日终自动总结：
     * - 如有前一天遗留未总结的对话，优先按天独立收尾（绝不跨天混入今天）；
     * - 如角色今日日程已进入睡觉时段（或未开日程且已过 23 点），即使今日未满 20 轮也自动执行当日总结。
     */
    fun summarizeAtBedtimeIfNeeded(ctx: Context, character: Character, isSleepingNow: Boolean) {
        if (!Prefs.memoryGlobalEnabled() || !character.memoryEnabled) return
        val db = AppDatabase.get(ctx)
        val fresh = db.getCharacter(character.id) ?: return
        val pending = db.getMessagesAfter(fresh.id, fresh.lastSummarizedMsgId)
        if (pending.isEmpty()) return

        val now = System.currentTimeMillis()
        val todayStr = ScheduleEngine.todayStr(now)
        val firstDayStr = ScheduleEngine.todayStr(pending.first().timestamp)

        // 1. 存在前一天遗留消息：独立按日总结（不跨天）
        if (firstDayStr < todayStr) {
            summarizeIfNeeded(ctx, fresh, force = true)
            return
        }

        // 2. 当日未满 20 轮：在角色进入夜间睡眠状态（或未开日程且 ≥23 点）时自动总结
        val hour = ScheduleEngine.currentHour(now)
        val bedtimeReached = if (fresh.scheduleEnabled) {
            isSleepingNow && (hour >= 20 || hour < 6)
        } else {
            hour >= 23
        }
        val userTurns = pending.count { !it.fromBot }
        if (bedtimeReached && userTurns >= 1) {
            summarizeIfNeeded(ctx, fresh, force = true)
        }
    }

    /**
     * 遗忘机制清理：淘汰留存度低于阈值且超过保护期的非置顶记忆，以及超出上限的最低留存度记忆
     */
    fun pruneForgotten(ctx: Context, characterId: String): Int {
        val db = AppDatabase.get(ctx)
        val nonPinned = db.getMemories(characterId).filter { !it.pinned }
        if (nonPinned.isEmpty()) return 0

        val now = System.currentTimeMillis()
        val minRetention = Prefs.forgetMinRetention()
        val graceMs = Prefs.forgetGraceDays() * 24L * 3600L * 1000L
        val maxCap = Prefs.maxMemoriesPerCharacter()

        var removed = 0
        val kept = mutableListOf<Pair<MemoryItem, Float>>()
        for (m in nonPinned) {
            val ret = computeRetention(m, now)
            val ageMs = now - m.lastRecalledAt
            if (ageMs >= graceMs && ret < minRetention) {
                db.deleteMemory(m.id)
                removed++
            } else {
                kept.add(m to ret)
            }
        }
        if (kept.size > maxCap) {
            val toDrop = kept.sortedBy { it.second }.take(kept.size - maxCap)
            for ((m, _) in toDrop) {
                db.deleteMemory(m.id)
                removed++
            }
        }
        return removed
    }

    private fun resolveSummaryProvider(db: AppDatabase, ch: Character): ProviderConfig? {
        val globalSummaryId = Prefs.memorySummaryProviderId()
        if (globalSummaryId.isNotBlank()) {
            db.resolveProviderSpec(globalSummaryId)?.let { return it }
        }
        return db.resolveProviderSpec(ch.llmProviderId, ProviderKind.LLM)
    }

    private fun findRelatedMemories(ctx: Context, list: List<MemoryItem>, query: String, limit: Int): List<MemoryItem> {
        if (list.isEmpty()) return emptyList()
        val embProvider = AppDatabase.get(ctx).getDefaultProvider(ProviderKind.EMBEDDING)
        val qVec = if (embProvider != null && embProvider.baseUrl.isNotBlank()) {
            EmbeddingClient.embed(embProvider, query.take(800)).getOrNull()
        } else null
        val qTokens = extractNgrams(query)
        val qChars = coreCharSet(query)
        val idf = buildIdfMap(list)
        return list.map { m ->
            val v = if (qVec != null) EmbeddingClient.cosineSim(qVec, m.embedding) else 0f
            val k = fuzzyLexicalScore(query, qTokens, qChars, m, idf)
            m to (if (qVec != null) v * 0.65f + k * 0.35f else k)
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }

    // ---------- LivingMemory 风格模糊词法与 BM25-lite 检索 ----------

    private fun buildIdfMap(items: List<MemoryItem>): Map<String, Float> {
        val df = HashMap<String, Int>()
        val n = items.size.coerceAtLeast(1)
        for (m in items) {
            val grams = extractNgrams("${m.content} ${m.keywords}")
            for (g in grams) df[g] = (df[g] ?: 0) + 1
        }
        val out = HashMap<String, Float>(df.size)
        for ((k, c) in df) {
            out[k] = ln((n + 1.0) / (c + 0.5) + 1.0).toFloat()
        }
        return out
    }

    private fun extractNgrams(text: String): Set<String> {
        val out = mutableSetOf<String>()
        val segments = text.lowercase().split(Regex("[\\s,，。！？!?、;；:：\"'()（）\\[\\]【】·\\-]+"))
        for (seg in segments) {
            if (seg.length < 2) continue
            val isCjk = seg.any { it.code > 127 }
            if (!isCjk) {
                out.add(seg)
            } else {
                val filtered = seg.filter { it !in STOP_CHARS }
                if (filtered.length >= 2) {
                    if (filtered.length <= 6) out.add(filtered)
                    for (i in 0 until filtered.length - 1) out.add(filtered.substring(i, i + 2))
                    for (i in 0 until filtered.length - 2) out.add(filtered.substring(i, i + 3))
                }
            }
        }
        return out
    }

    private fun coreCharSet(text: String): Set<Char> {
        val out = mutableSetOf<Char>()
        for (c in text.lowercase()) {
            if (c.isLetterOrDigit() && c !in STOP_CHARS) out.add(c)
        }
        return out
    }

    /**
     * 综合模糊检索分 ∈ [0, 1]：
     * 1. 短语标签双向模糊匹配（n-gram Dice + 核心字重合 + 编辑距离容错）
     * 2. BM25-lite IDF 加权全文匹配（稀有专有名词权重更高）
     */
    private fun fuzzyLexicalScore(
        rawQuery: String,
        queryTokens: Set<String>,
        queryCoreChars: Set<Char>,
        item: MemoryItem,
        idfMap: Map<String, Float>
    ): Float {
        if (queryTokens.isEmpty() && queryCoreChars.isEmpty()) return 0f

        // A. 有信息量短语标签模糊匹配（取匹配度最高的 2 个短语加权）
        val phrases = item.keywords.split(',', '，', '、', ';', '；').map { it.trim() }.filter { it.length >= 2 }
        var bestPhraseScore = 0f
        if (phrases.isNotEmpty()) {
            val qLower = rawQuery.lowercase()
            val phraseScores = phrases.map { phrase ->
                val pLower = phrase.lowercase()
                if (qLower.contains(pLower) || pLower.contains(qLower)) {
                    1.0f
                } else {
                    val pGrams = extractNgrams(pLower)
                    val ngramSim = diceSimilarity(queryTokens, pGrams)
                    val pChars = coreCharSet(pLower)
                    val charOverlap = if (pChars.isEmpty() || queryCoreChars.isEmpty()) 0f else {
                        val inter = pChars.count { it in queryCoreChars }
                        inter.toFloat() / min(pChars.size, queryCoreChars.size).coerceAtLeast(1)
                    }
                    // 对短词做编辑距离容错（处理错别字/近形词）
                    val editSim = if (pLower.length <= 10 && qLower.length <= 16) {
                        1f - levenshtein(qLower, pLower).toFloat() / max(qLower.length, pLower.length).coerceAtLeast(1)
                    } else 0f
                    maxOf(ngramSim * 1.15f, charOverlap * 0.85f, editSim * 0.7f).coerceAtMost(1f)
                }
            }.sortedDescending()
            bestPhraseScore = if (phraseScores.size >= 2) {
                phraseScores[0] * 0.7f + phraseScores[1] * 0.3f
            } else {
                phraseScores[0]
            }
        }

        // B. BM25-lite IDF 加权内容匹配
        val docGrams = extractNgrams("${item.content} ${item.keywords}")
        var bm25Num = 0f
        var bm25Den = 0f
        for (tok in queryTokens) {
            val idf = idfMap[tok] ?: 1.2f
            bm25Den += idf
            if (tok in docGrams) bm25Num += idf
        }
        val bm25Score = if (bm25Den > 0f) (bm25Num / bm25Den).coerceIn(0f, 1f) else 0f

        // C. 核心字兜底模糊重合（防止极短句如“火锅”漏掉 2-gram）
        val docChars = coreCharSet("${item.content} ${item.keywords}")
        val charRecall = if (queryCoreChars.isEmpty()) 0f else {
            queryCoreChars.count { it in docChars }.toFloat() / queryCoreChars.size
        }

        return (bestPhraseScore * 0.50f + bm25Score * 0.35f + charRecall * 0.15f).coerceIn(0f, 1f)
    }

    private fun diceSimilarity(a: Set<String>, b: Set<String>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val inter = a.count { it in b }
        return (2f * inter) / (a.size + b.size)
    }

    private fun levenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(curr[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }

    private fun mergeKeywords(oldKw: String, newKw: String, maxCount: Int): String {
        val set = linkedSetOf<String>()
        (newKw.split(',', '，', '、') + oldKw.split(',', '，', '、'))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { set.add(it) }
        return set.take(maxCount).joinToString(",")
    }

    private data class ParsedMem(
        val action: String,
        val targetId: Long?,
        val summary: String,
        val keywords: String,
        val importance: Int,
        val category: String
    )

    private fun minMaxNormalize(scores: Map<Long, Float>): Map<Long, Float> {
        if (scores.isEmpty()) return emptyMap()
        val low = scores.values.minOrNull() ?: 0f
        val high = scores.values.maxOrNull() ?: 0f
        if (high - low < 1e-6f) {
            return scores.mapValues { if (it.value > 0.05f) 1f else 0f }
        }
        return scores.mapValues { ((it.value - low) / (high - low)).coerceIn(0f, 1f) }
    }

    private fun parseSummaryJson(raw: String, maxKeywords: Int): List<ParsedMem> {
        val out = mutableListOf<ParsedMem>()
        val trimmed = raw.trim()
        try {
            val firstBrace = trimmed.indexOf('{')
            val firstBracket = trimmed.indexOf('[')
            if (firstBracket >= 0 && (firstBrace < 0 || firstBracket < firstBrace)) {
                val end = trimmed.lastIndexOf(']')
                if (end > firstBracket) {
                    val arr = JSONArray(trimmed.substring(firstBracket, end + 1))
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { parseOneObj(it, maxKeywords) }?.let { out.add(it) }
                    }
                    return out
                }
            }
            if (firstBrace >= 0) {
                val end = trimmed.lastIndexOf('}')
                if (end > firstBrace) {
                    parseOneObj(JSONObject(trimmed.substring(firstBrace, end + 1)), maxKeywords)?.let { out.add(it) }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "parseSummaryJson failed: ${raw.take(200)}", e)
        }
        return out
    }

    private fun parseOneObj(o: JSONObject, maxKeywords: Int): ParsedMem? {
        val summary = o.optString("summary", "").trim()
        if (summary.isEmpty()) return null
        val action = o.optString("action", "ADD").trim()
        val targetId = if (o.isNull("target_id")) null else o.optLong("target_id", -1L).takeIf { it > 0 }

        // 兼容 LivingMemory 的 topics + key_facts 字段，以及旧版 keywords 字段
        val phraseSet = linkedSetOf<String>()
        fun collectArr(name: String) {
            val a = o.optJSONArray(name)
            if (a != null) {
                for (i in 0 until a.length()) {
                    val s = a.optString(i).trim()
                    if (s.isNotEmpty()) phraseSet.add(s)
                }
            } else {
                val s = o.optString(name, "").trim()
                if (s.isNotEmpty()) s.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }.forEach { phraseSet.add(it) }
            }
        }
        collectArr("key_facts")
        collectArr("topics")
        collectArr("keywords")
        val kws = phraseSet.take(maxKeywords.coerceAtLeast(3)).joinToString(",")

        // 兼容 0.0~1.0 浮点重要度（LivingMemory 五档制）与 1~10 整数重要度
        val rawImp = o.optDouble("importance", 0.6)
        val importance = if (rawImp in 0.0..1.0) {
            (rawImp * 10.0).toInt().coerceIn(1, 10)
        } else {
            rawImp.toInt().coerceIn(1, 10)
        }
        val category = o.optString("category", "事件").trim().ifEmpty { "事件" }
        return ParsedMem(action, targetId, summary, kws, importance, category)
    }
}
