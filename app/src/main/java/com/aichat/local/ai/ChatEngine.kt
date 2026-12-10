package com.aichat.local.ai

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import androidx.core.app.NotificationCompat
import com.aichat.local.App
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.model.ScheduleAvailability
import com.aichat.local.model.ScheduleSlot
import com.aichat.local.ui.ChatActivity
import com.aichat.local.util.TimeUtil
import com.aichat.local.voice.TtsRouter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * 本机直连对话编排引擎：
 * - 真实「对方正在输入...」状态（与 LLM 请求生命周期严格同步）
 * - 组装 身份设定 + 回复规则 + 背景设定 + 关系 + 示例对话 + 置顶核心记忆 + 向量/Rerank 召回记忆 + 角色专属上下文轮数
 * - 支持每个角色独立配置：长回复分段、分段规则、流式分段输出（非打字机，按分段规则自然逐条弹出气泡）
 * - 支持自动 TTS 语音气泡转换与后台异步长期记忆整理
 */
object ChatEngine {
    private val chatExec = Executors.newCachedThreadPool()
    private val memExec = Executors.newSingleThreadExecutor()
    private val delayExec: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    private val _typing = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val typing: StateFlow<Map<String, Boolean>> = _typing

    fun setTyping(charId: String, active: Boolean) {
        _typing.update { it + (charId to active) }
    }

    fun resolveLlm(db: AppDatabase, ch: Character): ProviderConfig? {
        return db.resolveProviderSpec(ch.llmProviderId, ProviderKind.LLM)
    }

    fun resolveTts(db: AppDatabase, ch: Character): ProviderConfig? {
        if (ch.ttsProviderId.isNotBlank()) db.getProvider(ch.ttsProviderId)?.let { return it }
        return db.getDefaultProvider(ProviderKind.TTS)
    }

    fun effectiveSplitEnabled(ch: Character): Boolean = when (ch.splitBubbles) {
        1 -> true
        2 -> false
        else -> Prefs.splitParagraphBubbles()
    }

    fun effectiveSplitRule(ch: Character): String = ch.splitRule.ifBlank { Prefs.splitRule() }

    fun effectiveStreamSegment(ch: Character): Boolean = when (ch.streamSegment) {
        1 -> true
        2 -> false
        else -> Prefs.streamSegmentEnabled()
    }

    fun sendUserMessage(
        ctx: Context,
        characterId: String,
        text: String,
        quote: ChatMsg? = null,
        imagePath: String? = null,
        onError: ((String) -> Unit)? = null
    ) {
        val db = AppDatabase.get(ctx)
        val ch = db.getCharacter(characterId) ?: return
        val quoteSummary = quote?.let {
            val who = if (it.fromBot) ch.name else Prefs.myName()
            "$who: ${it.text.take(60)}"
        }
        val userMsg = if (imagePath != null) {
            db.insertMessage(
                ChatMsg(characterId = characterId, fromBot = false, kind = MsgKind.IMAGE, text = text.ifBlank { "[图片]" }, mediaPath = imagePath, quoteText = quoteSummary),
                incrementUnread = false
            )
        } else {
            db.insertMessage(
                ChatMsg(characterId = characterId, fromBot = false, kind = MsgKind.TEXT, text = text, quoteText = quoteSummary),
                incrementUnread = false
            )
        }

        chatExec.execute {
            var extraNote: String? = null
            // 0. 极端负面情绪阻断判定（模拟真人闹情绪暂时不回；道歉/哄人自动破冰）
            val moodBlock = PadEngine.evaluateMoodBlock(db, ch, userMsg.text)
            if (moodBlock.blocked) {
                return@execute
            }
            if (!moodBlock.contextNote.isNullOrBlank()) {
                extraNote = moodBlock.contextNote
            }

            // 1. 若开启了日程 + 真实作息延迟回复，先检查当前时段状态
            if (ch.scheduleEnabled && ch.delayReplyEnabled) {
                ScheduleEngine.ensureTodaySchedule(ctx, ch, forceRegen = false)
                val slot = ScheduleEngine.getCurrentSlot(ctx, ch)
                if (slot != null) {
                    when (slot.availability) {
                        ScheduleAvailability.SLEEPING -> {
                            val awakeUntil = Prefs.pokeAwakeUntil(characterId)
                            if (System.currentTimeMillis() < awakeUntil) {
                                val awakeMsg = "【当前状态】你原本在睡觉，但刚被${Prefs.myName()}拍一拍吵醒还没重新睡着，目前处于清醒但略带困意的状态，正常回复对方即可。"
                                extraNote = listOfNotNull(extraNote, awakeMsg).joinToString("\n")
                            } else {
                                val wakeMs = ScheduleEngine.computeWakeUpTimeMs(ctx, ch)
                                db.enqueuePendingReply(characterId, wakeMs, "刚睡醒，看到了之前发来的消息")
                                com.aichat.local.worker.WakeupReceiver.scheduleAt(ctx, wakeMs, 2100 + (characterId.hashCode() and 0xFF))
                                return@execute
                            }
                        }
                        ScheduleAvailability.BUSY -> {
                            val minS = ch.busyDelayMinSec.coerceIn(5, 3600)
                            val maxS = ch.busyDelayMaxSec.coerceIn(minS, 7200)
                            val delaySec = if (maxS > minS) Random.nextInt(minS, maxS + 1) else minS
                            val triggerAt = System.currentTimeMillis() + delaySec * 1000L
                            db.enqueuePendingReply(characterId, triggerAt, "刚才在${slot.activity}，忙完抽空看到了消息")
                            com.aichat.local.worker.WakeupReceiver.scheduleAt(ctx, triggerAt, 2200 + (characterId.hashCode() and 0xFF))
                            val appCtx = ctx.applicationContext
                            delayExec.schedule({
                                val due = AppDatabase.get(appCtx).getDuePendingReplies()
                                if (due.any { it.characterId == characterId }) {
                                    AppDatabase.get(appCtx).clearPendingReply(characterId)
                                    triggerDelayedReplyBlocking(appCtx, characterId, "刚才在${slot.activity}，忙完抽空看到了消息")
                                }
                            }, delaySec.toLong(), TimeUnit.SECONDS)
                            return@execute
                        }
                    }
                }
            }
            runLlmTurn(ctx, characterId, userMsg.text, imagePath, saveReplyToDb = true, extraContextNote = extraNote, onReplyText = null, onError = onError)
        }
    }

    /**
     * 睡眠中被「拍一拍」叫醒时立即触发迷糊回复
     */
    fun triggerWakeUpPoke(ctx: Context, characterId: String, onError: ((String) -> Unit)? = null) {
        val db = AppDatabase.get(ctx)
        val ch = db.getCharacter(characterId) ?: return
        if (!ch.scheduleEnabled || !ch.delayReplyEnabled || !ch.wakeUpOnPoke) return
        val slot = ScheduleEngine.getCurrentSlot(ctx, ch) ?: return
        if (slot.availability != ScheduleAvailability.SLEEPING) return

        db.clearPendingReply(characterId)
        // 被拍一拍吵醒后，按设定时长（默认 30 分钟）保持清醒不会立刻睡回过去
        val awakeMin = Prefs.pokeAwakeMinutes(characterId)
        Prefs.setPokeAwakeUntil(characterId, System.currentTimeMillis() + awakeMin * 60_000L)
        PadEngine.applyWakeUpEffect(db, ch)
        chatExec.execute {
            runLlmTurn(
                ctx, characterId, "${Prefs.myName()}拍了拍你", null,
                saveReplyToDb = true,
                extraContextNote = "【突发情境】你原本正在睡觉（${slot.activity}），被${Prefs.myName()}拍了拍吵醒了，请你带着刚被吵醒的迷糊或小抱怨语气回复，并顺便回应前面没看到的消息。",
                onReplyText = null,
                onError = onError
            )
        }
    }

    /**
     * 执行已到期的延迟回复（忙碌结束 / 睡醒后统一回复）
     */
    fun triggerDelayedReplyBlocking(ctx: Context, characterId: String, reason: String) {
        val db = AppDatabase.get(ctx)
        val lastUserMsg = db.getMessages(characterId, 10).lastOrNull { !it.fromBot }?.text ?: "在吗"
        runLlmTurn(
            ctx, characterId, lastUserMsg, null,
            saveReplyToDb = true,
            extraContextNote = "【延迟回复情境】$reason。请自然地回复对方刚才发来的消息（可以顺口提一句刚才在忙/刚睡醒，不要太生硬）。",
            onReplyText = null,
            onError = null
        )
    }

    /**
     * 执行一次主动对话决策与发送（由 ProactiveEngine 后台或手动测试调用）
     */
    fun runProactiveTurnBlocking(
        ctx: Context,
        ch: Character,
        llm: ProviderConfig,
        slot: ScheduleSlot?,
        force: Boolean
    ): Result<String> {
        val db = AppDatabase.get(ctx)
        val recentMsgs = db.getMessages(ch.id, 12).filter { it.kind == MsgKind.TEXT || it.kind == MsgKind.IMAGE || it.kind == MsgKind.VOICE }
        val querySeed = recentMsgs.lastOrNull()?.text ?: ch.name
        val memResult = MemoryEngine.retrieve(ctx, ch, querySeed)

        val sysSb = StringBuilder()
        if (ch.systemPrompt.isNotBlank()) sysSb.append("【身份设定】\n").append(ch.systemPrompt.trim()).append("\n\n")
        else sysSb.append("你是${ch.name}。\n\n")
        if (ch.replyRules.isNotBlank()) sysSb.append("【回复规则】\n").append(ch.replyRules.trim()).append("\n\n")
        if (ch.userRelation.isNotBlank()) sysSb.append("【用户关系】用户叫「${Prefs.myName()}」，${ch.userRelation.trim()}\n\n")
        else sysSb.append("用户叫「${Prefs.myName()}」。\n\n")
        sysSb.append("【当前时间】").append(TimeUtil.formatFullTime(System.currentTimeMillis())).append("\n\n")
        if (ch.padEnabled) sysSb.append(PadEngine.buildPromptInjection(ch))
        if (slot != null) sysSb.append(ScheduleEngine.buildPromptInjection(slot))
        if (memResult.pinned.isNotEmpty()) {
            sysSb.append("【核心记忆】\n")
            memResult.pinned.forEach { sysSb.append("- ").append(it.content).append("\n") }
            sysSb.append("\n")
        }
        if (memResult.recalled.isNotEmpty()) {
            sysSb.append("【相关记忆】\n")
            memResult.recalled.forEach {
                sysSb.append("- [").append(MemoryEngine.formatDateTag(it.createdAt)).append("] ").append(it.content).append("\n")
            }
            sysSb.append("\n")
        }
        val customProactive = Prefs.proactivePrompt(ch.id).replace("{my_name}", Prefs.myName())
        sysSb.append(
            if (force) {
                "$customProactive\n（注意：本次为强制主动发送，请直接输出一条自然简短的微信开场消息，不要输出 [SKIP]。）"
            } else {
                customProactive
            }
        )

        val msgs = mutableListOf(LlmMessage("system", sysSb.toString().trim()))
        for (m in recentMsgs.takeLast(8)) {
            msgs.add(LlmMessage(if (m.fromBot) "assistant" else "user", m.text))
        }
        msgs.add(LlmMessage("user", "（系统内部提醒：请决定是否主动给${Prefs.myName()}发消息）"))

        val res = LlmClient.chat(llm, msgs, temperatureOverride = 0.85f, maxTokensOverride = 512)
        return res.map { raw ->
            val trimmed = raw.trim()
            if (!force && trimmed.contains("[SKIP]")) return@map "[SKIP]"
            val cleanPad = PadEngine.extractAndApply(db, ch, trimmed).replace("[SKIP]", "").trim()
            val (clean, llmMimoStyle) = TtsRouter.extractMimoStyleTag(cleanPad)
            if (clean.isEmpty()) return@map "[SKIP]"
            val noSplitThreshold = Prefs.splitNoSplitThreshold()
            val isOverLong = noSplitThreshold > 0 && clean.length > noSplitThreshold
            val allowTtsByLen = clean.length <= 100
            val resolvedTts = resolveTts(db, ch)
            val useVoice = allowTtsByLen && !isOverLong && SmartVoicePolicy.shouldReplyAsVoice(ch, clean, slot, resolvedTts != null)
            val ttsProvider = if (useVoice) resolvedTts else null
            val effectiveMimoStyle = if (useVoice && TtsRouter.isMiMoProvider(ttsProvider) && TtsRouter.isMimoAutoStyleEnabled(ch)) {
                llmMimoStyle ?: TtsRouter.fallbackMimoStyle(ch, slot)
            } else null
            // 先按分段规则分段，再在每段上顺序合成语音并顺序发送
            val parts = if (effectiveSplitEnabled(ch) && !isOverLong) {
                splitByRule(clean, effectiveSplitRule(ch))
            } else {
                listOf(clean)
            }
            parts.forEachIndexed { idx, part ->
                if (idx > 0) {
                    val delayMs = computeSplitDelayMs(part)
                    if (delayMs > 0L) try { Thread.sleep(delayMs) } catch (_: Exception) {}
                }
                emitBotBubble(ctx, db, ch, part, ttsProvider, effectiveMimoStyle)
            }
            clean
        }
    }

    /**
     * 语音通话专用：不写入文字记录，直接回调生成的文本给 TTS 播放
     */
    fun sendVoiceCallTurn(
        ctx: Context,
        characterId: String,
        spokenText: String,
        onReplyText: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        chatExec.execute {
            runLlmTurn(ctx, characterId, spokenText, null, saveReplyToDb = false, extraContextNote = null, onReplyText = onReplyText, onError = onError)
        }
    }

    private fun runLlmTurn(
        ctx: Context,
        characterId: String,
        queryText: String,
        imagePath: String?,
        saveReplyToDb: Boolean,
        extraContextNote: String?,
        onReplyText: ((String) -> Unit)?,
        onError: ((String) -> Unit)?
    ) {
        val db = AppDatabase.get(ctx)
        val ch = db.getCharacter(characterId) ?: return
        val llm = resolveLlm(db, ch)
        if (llm == null) {
            onError?.invoke("请先在「我 → 设置 → 模型与供应商管理」中配置至少一个聊天模型 (LLM)")
            return
        }

        setTyping(characterId, true)
        com.aichat.local.data.UsageTracker.setCharacter(ch.id, ch.name)
        try {
            // 1. 检索长期记忆
            val memResult = MemoryEngine.retrieve(ctx, ch, queryText)

            // 2. 组装 System Prompt（身份设定 + 回复规则 + 背景设定 + 关系 + 示例对话 + 长期记忆）
            val sysSb = StringBuilder()
            if (ch.systemPrompt.isNotBlank()) {
                sysSb.append("【身份设定】\n").append(ch.systemPrompt.trim()).append("\n\n")
            } else {
                sysSb.append("你是${ch.name}，请用自然、口语化、像真实好友聊天一样的语气与用户交流。\n\n")
            }
            if (ch.replyRules.isNotBlank()) {
                sysSb.append("【回复规则】\n").append(ch.replyRules.trim()).append("\n\n")
            }
            if (ch.worldInfo.isNotBlank()) {
                sysSb.append("【背景设定】\n").append(ch.worldInfo.trim()).append("\n\n")
            }
            if (ch.userRelation.isNotBlank()) {
                sysSb.append("【用户与你的关系】\n用户的名字是「${Prefs.myName()}」，").append(ch.userRelation.trim()).append("\n\n")
            } else {
                sysSb.append("用户的名字是「${Prefs.myName()}」。\n\n")
            }
            if (ch.exampleDialogue.isNotBlank()) {
                sysSb.append("【示例对话（请参考此语气与风格，不要照搬原话）】\n").append(ch.exampleDialogue.trim()).append("\n\n")
            }
            sysSb.append("【当前时间】").append(TimeUtil.formatFullTime(System.currentTimeMillis())).append("\n\n")

            if (ch.padEnabled && saveReplyToDb) {
                sysSb.append(PadEngine.buildPromptInjection(ch))
            }
            if (ch.scheduleEnabled) {
                ScheduleEngine.ensureTodaySchedule(ctx, ch, forceRegen = false)
                val slot = ScheduleEngine.getCurrentSlot(ctx, ch)
                if (slot != null) sysSb.append(ScheduleEngine.buildPromptInjection(slot))
            }
            if (!extraContextNote.isNullOrBlank()) {
                sysSb.append(extraContextNote).append("\n\n")
            }

            val imgProvider = if (saveReplyToDb && ch.imageGenEnabled) db.getDefaultProvider(ProviderKind.IMAGE) else null
            val searchEnabled = saveReplyToDb && ch.webSearchEnabled && WebSearchClient.isConfigured()

            if (searchEnabled) {
                sysSb.append(
                    "【工具：联网搜索】当用户询问实时资讯、天气、新闻、价格、最新事件或你不确定的公开事实时，" +
                        "请先且仅输出一行 `[SEARCH:简洁搜索关键词]`（不要附带其他文字）。系统会自动联网检索并整理摘要交给你，之后你再自然回复。日常闲聊不要调用搜索。\n\n"
                )
            }
            val skillsEnabled = saveReplyToDb && Prefs.skillsToolEnabled(ch.id)
            if (imgProvider != null) {
                val freqRule = when (ch.imageGenFreq) {
                    0 -> "仅当用户明确要求看照片、自拍、你在做什么或让你画图时，才附带发图标签；平时不要主动发图。"
                    2 -> "你很喜欢拍照分享日常，只要聊天场景合适（你正在做的事、眼前风景、美食、自拍等），都可以积极先说一句自然的话，再附带发图标签。"
                    else -> "你可以像真实好友一样偶尔发照片分享生活：当用户问你在做什么/想看照片，或你聊到美食、风景、日常瞬间很想分享时，可以自然附带发图标签。注意克制频率，不要每轮都发。"
                }
                sysSb.append("【工具：发送照片/图片】").append(freqRule)
                    .append("发图标签内的画面描述必须使用自然流畅的英文短语，分两种：自拍/本人出镜用 `[IMAGE:SELF:natural English description of pose, expression, outfit, setting and ambient light]`（系统自动套用前置镜头真实手机自拍质感与你的外貌设定）；拍风景/食物/桌面/日常物品等非自拍画面一律用 `[IMAGE:SCENE:natural English description of subject, environment and lighting]`（系统自动套用后置镜头 iPhone 真实随手拍画质）。不要向用户解释该标签。\n\n")
            }
            if (skillsEnabled) {
                sysSb.append(SkillEngine.buildSkillPrompt(db, queryText))
            }
            if (memResult.pinned.isNotEmpty()) {
                sysSb.append("【核心长期记忆】\n")
                for (m in memResult.pinned) sysSb.append("- ").append(m.content).append("\n")
                sysSb.append("\n")
            }
            if (memResult.recalled.isNotEmpty()) {
                sysSb.append("【相关历史记忆（请自然参考，不要生硬提及“根据记忆”）】\n")
                for (m in memResult.recalled) {
                    sysSb.append("- [").append(MemoryEngine.formatDateTag(m.createdAt))
                        .append(" · ").append(m.category).append("] ").append(m.content).append("\n")
                }
                sysSb.append("\n")
            }
            val preResolvedTts = resolveTts(db, ch)
            val shouldInjectMimoStyle = TtsRouter.isMiMoProvider(preResolvedTts) &&
                TtsRouter.isMimoAutoStyleEnabled(ch) &&
                (!saveReplyToDb || ch.ttsAutoVoiceMode != SmartVoicePolicy.MODE_OFF)
            if (shouldInjectMimoStyle) {
                sysSb.append(TtsRouter.buildMimoStylePromptForLlm())
            }
            val forbidActionBrackets = isActionBracketsForbidden(ch)
            if (forbidActionBrackets) {
                sysSb.append("【输出前强制自检】禁止在回复中输出任何括号动作、神态、心理或场景旁白（不要出现（...）、(...)、*...*），直接输出手机微信口语文字。\n")
            }
            if (!saveReplyToDb) {
                sysSb.append("【当前处于实时语音通话中，请用简洁自然的口语回复，不要使用 Markdown 格式或列表符号。】")
            }

            val llmMessages = mutableListOf(LlmMessage("system", sysSb.toString().trim()))

            // 3. 携带角色专属上下文轮数（1轮 = 2条消息）
            val maxHistoryMsgs = (ch.contextTurns.coerceIn(1, 50)) * 2
            val recent = db.getMessages(characterId, maxHistoryMsgs + 4)
                .filter { it.kind == MsgKind.TEXT || it.kind == MsgKind.IMAGE || it.kind == MsgKind.VOICE }
                .takeLast(maxHistoryMsgs)

            for (m in recent) {
                val role = if (m.fromBot) "assistant" else "user"
                val cleanedMsgText = if (m.fromBot && forbidActionBrackets) {
                    stripActionBrackets(m.text).ifBlank { m.text }
                } else {
                    m.text
                }
                val base = if (!m.quoteText.isNullOrBlank()) {
                    "（引用：${m.quoteText}）\n$cleanedMsgText"
                } else cleanedMsgText
                val content = if (!m.fromBot) "[${TimeUtil.formatFullTime(m.timestamp)}] $base" else base
                llmMessages.add(LlmMessage(role, content, if (m.kind == MsgKind.IMAGE) m.mediaPath else null))
            }

            if (!saveReplyToDb) {
                llmMessages.add(LlmMessage("user", queryText, imagePath))
            }

            val latestChar = db.getCharacter(characterId) ?: ch
            val useSplit = saveReplyToDb && effectiveSplitEnabled(latestChar)
            val rule = effectiveSplitRule(latestChar)
            // 若启用了联网搜索或往返类本地技能，首轮使用非流式以准确拦截工具标签
            val hasRoundTripSkill = skillsEnabled && SkillEngine.hasAnyRoundTripSkill(db)
            val noSplitThreshold = Prefs.splitNoSplitThreshold()
            val resolvedTtsForTurn = resolveTts(db, latestChar)
            val deferStreamForVoice = SmartVoicePolicy.shouldDeferStreamForVoiceCheck(latestChar, resolvedTtsForTurn != null)
            val useStreamSeg = useSplit && effectiveStreamSegment(latestChar) && noSplitThreshold == 0 && !deferStreamForVoice && !searchEnabled && !hasRoundTripSkill

            if (useStreamSeg) {
                // 流式分段模式（非打字机：仅在流中检测到完整分段边界时立即弹出一条完整气泡）
                val buf = StringBuilder()
                val emittedAny = booleanArrayOf(false)
                val pendingImages = mutableListOf<String>()
                val pendingMdImages = mutableListOf<String>()
                val pendingMusics = mutableListOf<MusicCardData>()
                val res = LlmClient.chatStream(llm, llmMessages) { delta ->
                    buf.append(delta)
                    // 流式缓冲中若检测到富 Markdown 结构，暂不中途切分，等待结束整体处理
                    if (containsRichMarkdown(buf.toString())) return@chatStream
                    val ready = extractReadySegments(buf, rule)
                    for (seg in ready) {
                        val noPad = PadEngine.extractAndApply(db, latestChar, seg)
                        val noSkill = if (skillsEnabled) SkillEngine.extractAndExecuteActionTags(ctx, db, latestChar, noPad) else noPad
                        val (noMusic, musics) = extractMusicTags(noSkill)
                        pendingMusics.addAll(musics)
                        val (noMdImg, mdImgs) = extractMarkdownImageUrls(noMusic)
                        pendingMdImages.addAll(mdImgs)
                        val (cleanText, imgs) = extractImageTags(noMdImg, latestChar)
                        pendingImages.addAll(imgs)
                        if (cleanText.isNotEmpty()) {
                            if (emittedAny[0]) {
                                val delayMs = computeSplitDelayMs(cleanText)
                                if (delayMs > 0L) try { Thread.sleep(delayMs) } catch (_: Exception) {}
                            }
                            emittedAny[0] = true
                            emitBotBubble(ctx, db, latestChar, cleanText, null)
                        }
                    }
                }
                res.onSuccess {
                    val tail = buf.toString().trim()
                    if (tail.isNotEmpty()) {
                        val noPad = PadEngine.extractAndApply(db, latestChar, tail)
                        val noSkill = if (skillsEnabled) SkillEngine.extractAndExecuteActionTags(ctx, db, latestChar, noPad) else noPad
                        val (noMusic, musics) = extractMusicTags(noSkill)
                        pendingMusics.addAll(musics)
                        val (noMdImg, mdImgs) = extractMarkdownImageUrls(noMusic)
                        pendingMdImages.addAll(mdImgs)
                        val (cleanText, imgs) = extractImageTags(noMdImg, latestChar)
                        pendingImages.addAll(imgs)
                        if (cleanText.isNotEmpty()) {
                            if (emittedAny[0]) {
                                val delayMs = computeSplitDelayMs(cleanText)
                                if (delayMs > 0L) try { Thread.sleep(delayMs) } catch (_: Exception) {}
                            }
                            emittedAny[0] = true
                            emitBotBubble(ctx, db, latestChar, cleanText, null)
                        }
                    }
                    if (pendingMdImages.isNotEmpty()) {
                        emitRemoteImages(ctx, db, latestChar, pendingMdImages)
                    }
                    if (pendingMusics.isNotEmpty()) {
                        emitMusicCards(ctx, db, latestChar, pendingMusics)
                    }
                    if (imgProvider != null && pendingImages.isNotEmpty()) {
                        emitGeneratedImages(ctx, db, latestChar, imgProvider, pendingImages)
                    }
                    if (emittedAny[0]) {
                        memExec.execute { MemoryEngine.summarizeIfNeeded(ctx, latestChar, force = false) }
                    }
                }.onFailure { err ->
                    val tail = buf.toString().trim()
                    if (tail.isNotEmpty()) {
                        emitBotBubble(ctx, db, latestChar, tail, null)
                    } else {
                        onError?.invoke(err.message ?: "请求失败")
                    }
                }
            } else {
                // 非流式模式（支持 [SEARCH:...] + Skills 往返工具二次注入 + [IMAGE:...] 生图工具）
                var res = LlmClient.chat(llm, llmMessages)
                if (res.isSuccess && saveReplyToDb) {
                    val firstReply = res.getOrNull().orEmpty()
                    val searchMatch = if (searchEnabled) SEARCH_TAG_REGEX.find(firstReply) else null
                    val skillTool = if (searchMatch == null && skillsEnabled) SkillEngine.tryHandleRoundTripTool(db, firstReply) else null

                    if (searchMatch != null) {
                        val kw = searchMatch.groupValues[1].trim()
                        if (kw.isNotEmpty()) {
                            val summary = WebSearchClient.searchAndSummarize(ctx, kw, llm)
                                .getOrElse { "联网检索暂时失败（${it.message}），请如实温和告知或凭已有知识回答。" }
                            llmMessages.add(LlmMessage("assistant", "[SEARCH:$kw]"))
                            llmMessages.add(
                                LlmMessage(
                                    "user",
                                    "【系统工具返回·联网搜索摘要（关键词：$kw）】\n$summary\n\n请结合以上信息，用符合你人设的自然口吻直接回复用户，不要输出 [SEARCH] 标签。"
                                )
                            )
                            res = LlmClient.chat(llm, llmMessages)
                        }
                    } else if (skillTool != null) {
                        val (tagStr, toolOutput) = skillTool
                        llmMessages.add(LlmMessage("assistant", tagStr))
                        llmMessages.add(
                            LlmMessage(
                                "user",
                                "$toolOutput\n\n请结合以上信息，用符合你人设的自然口吻直接回复用户，不要再输出工具标签。"
                            )
                        )
                        res = LlmClient.chat(llm, llmMessages)
                    }
                }

                res.onSuccess { rawReply ->
                    if (!saveReplyToDb) {
                        onReplyText?.invoke(rawReply)
                        return@onSuccess
                    }
                    val noPad = PadEngine.extractAndApply(db, latestChar, rawReply)
                    val noSkill = if (skillsEnabled) SkillEngine.extractAndExecuteActionTags(ctx, db, latestChar, noPad) else noPad
                    val (noStyleTag, llmMimoStyle) = TtsRouter.extractMimoStyleTag(noSkill)
                    val (noMusicTag, musicCards) = extractMusicTags(noStyleTag)
                    val (noMdImgTag, mdImgUrls) = extractMarkdownImageUrls(noMusicTag)
                    val (rawReplyNoImg, imgPrompts) = extractImageTags(noMdImgTag.replace(SEARCH_TAG_REGEX, "").trim(), latestChar)
                    val replyWithoutImg = if (isActionBracketsForbidden(latestChar)) {
                        stripActionBrackets(rawReplyNoImg).ifBlank { rawReplyNoImg }
                    } else {
                        rawReplyNoImg
                    }
                    val currentSlot = if (latestChar.scheduleEnabled) ScheduleEngine.getCurrentSlot(ctx, latestChar) else null
                    val isRichMd = containsRichMarkdown(replyWithoutImg)
                    val isOverLong = noSplitThreshold > 0 && replyWithoutImg.length > noSplitThreshold
                    val allowTtsByLen = replyWithoutImg.length <= 100 && !isRichMd
                    val useVoice = allowTtsByLen && !isOverLong && SmartVoicePolicy.shouldReplyAsVoice(latestChar, replyWithoutImg, currentSlot, resolvedTtsForTurn != null)
                    val ttsProvider = if (useVoice) resolvedTtsForTurn else null
                    val effectiveMimoStyle = if (useVoice && TtsRouter.isMiMoProvider(ttsProvider) && TtsRouter.isMimoAutoStyleEnabled(latestChar)) {
                        llmMimoStyle ?: TtsRouter.fallbackMimoStyle(latestChar, currentSlot)
                    } else null
                    if (replyWithoutImg.isNotEmpty()) {
                        // 先按分段规则分段（Markdown 富文本或超长文本不分段），再对每段顺序进行语音合成与发送
                        val parts = if (useSplit && !isOverLong && !isRichMd) {
                            splitByRule(replyWithoutImg, rule)
                        } else {
                            listOf(replyWithoutImg)
                        }
                        parts.forEachIndexed { idx, part ->
                            if (idx > 0) {
                                val delayMs = computeSplitDelayMs(part)
                                if (delayMs > 0L) {
                                    try { Thread.sleep(delayMs) } catch (_: Exception) {}
                                }
                            }
                            emitBotBubble(ctx, db, latestChar, part, ttsProvider, effectiveMimoStyle)
                        }
                    }
                    if (mdImgUrls.isNotEmpty()) {
                        emitRemoteImages(ctx, db, latestChar, mdImgUrls)
                    }
                    if (musicCards.isNotEmpty()) {
                        emitMusicCards(ctx, db, latestChar, musicCards)
                    }
                    if (imgProvider != null && imgPrompts.isNotEmpty()) {
                        emitGeneratedImages(ctx, db, latestChar, imgProvider, imgPrompts)
                    }
                    memExec.execute { MemoryEngine.summarizeIfNeeded(ctx, latestChar, force = false) }
                }.onFailure { err ->
                    onError?.invoke(err.message ?: "请求失败")
                }
            }
        } finally {
            com.aichat.local.data.UsageTracker.clearCharacter()
            setTyping(characterId, false)
        }
    }

    private fun isActionBracketsForbidden(ch: Character): Boolean {
        val r = ch.replyRules
        return r.contains("严禁括号") || (r.contains("禁止") && r.contains("括号")) || ch.name == "林星晚"
    }

    /**
     * 剥离 AI 角色扮演习惯输出的括号动作/神态/心理旁白（如（轻轻一笑）、*叹气*），保留正常微信口语。
     */
    private fun stripActionBrackets(text: String): String {
        return text
            .replace(Regex("（[^（）\\n]{1,60}）"), "")
            .replace(Regex("\\([^()\\n]{1,60}\\)"), "")
            .replace(Regex("\\*[^*\\n]{1,40}\\*"), "")
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private val SEARCH_TAG_REGEX = Regex("\\[SEARCH:([^\\]]+)\\]")
    private val IMAGE_TAG_REGEX = Regex("\\[IMAGE:([\\s\\S]*?)\\]")
    private val MUSIC_TAG_REGEX = Regex("\\[MUSIC:([\\s\\S]*?)\\]")
    val MD_IMAGE_REGEX = Regex("!\\[[^\\]]*\\]\\(<?(https?://[^\\s)\">]+)>?(?:\\s+\"[^\"]*\")?\\)")

    /**
     * 判断文本是否包含富 Markdown 结构（代码块、表格、标题、多行列表、引用、图片等），
     * 包含时禁止拆分为多条气泡，以免破坏 Markdown 渲染。
     */
    fun containsRichMarkdown(text: String): Boolean {
        if (text.isBlank()) return false
        if (text.contains("```")) return true
        if (MD_IMAGE_REGEX.containsMatchIn(text)) return true
        if (Regex("(?m)^#{1,6}\\s+\\S").containsMatchIn(text)) return true
        if (Regex("(?m)^\\|.+\\|\\s*$").containsMatchIn(text) && text.contains("---")) return true
        if (Regex("(?m)^>\\s+\\S").containsMatchIn(text)) return true
        val listLines = Regex("(?m)^\\s*([-*+]|\\d+\\.)\\s+\\S").findAll(text).count()
        if (listLines >= 2) return true
        return false
    }

    private fun extractMarkdownImageUrls(text: String): Pair<String, List<String>> {
        val urls = mutableListOf<String>()
        val cleaned = MD_IMAGE_REGEX.replace(text) { m ->
            val u = m.groupValues[1].trim()
            if (u.isNotEmpty()) urls.add(u)
            ""
        }.replace(Regex("\\n{3,}"), "\n\n").trim()
        return cleaned to urls
    }

    private fun emitRemoteImages(ctx: Context, db: AppDatabase, ch: Character, urls: List<String>) {
        val isActive = App.activeChatCharacterId == ch.id && App.isForeground()
        for (url in urls.take(4)) {
            val savedPath = downloadRemoteImageToLocal(ctx, url) ?: url
            db.insertMessage(
                ChatMsg(
                    characterId = ch.id,
                    fromBot = true,
                    kind = MsgKind.IMAGE,
                    text = "[图片]",
                    mediaPath = savedPath
                ),
                incrementUnread = !isActive
            )
            if (!isActive && Prefs.notifyOn() && !ch.muted) {
                notifyNewMsg(ctx, ch, "[图片]")
            }
        }
    }

    private fun downloadRemoteImageToLocal(ctx: Context, url: String): String? {
        return try {
            val req = okhttp3.Request.Builder().url(url).get().build()
            App.http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                if (bytes.size < 64) return null
                val dir = File(ctx.filesDir, "media/images").apply { mkdirs() }
                val ext = when {
                    url.lowercase().contains(".png") -> "png"
                    url.lowercase().contains(".webp") -> "webp"
                    url.lowercase().contains(".gif") -> "gif"
                    else -> "jpg"
                }
                val f = File(dir, "md_${System.currentTimeMillis()}_${(100..999).random()}.$ext")
                f.writeBytes(bytes)
                f.absolutePath
            }
        } catch (_: Exception) {
            null
        }
    }

    data class MusicCardData(val title: String, val artist: String, val url: String, val cover: String)

    private fun extractMusicTags(text: String): Pair<String, List<MusicCardData>> {
        val list = mutableListOf<MusicCardData>()
        val cleaned = MUSIC_TAG_REGEX.replace(text) { m ->
            val raw = m.groupValues[1].trim()
            if (raw.startsWith("{")) {
                try {
                    val o = org.json.JSONObject(raw)
                    val title = o.optString("title").ifBlank { o.optString("name", "未命名歌曲") }.trim()
                    val artist = o.optString("artist").ifBlank { o.optString("singer", "未知歌手") }.trim()
                    val url = o.optString("url").ifBlank { o.optString("audio_url") }.trim()
                    val cover = o.optString("cover").ifBlank { o.optString("pic") }.trim()
                    if (url.isNotEmpty()) list.add(MusicCardData(title, artist, url, cover))
                } catch (_: Exception) {}
            } else {
                val parts = raw.split("|").map { it.trim() }
                if (parts.size >= 3) {
                    val title = parts[0].ifBlank { "未命名歌曲" }
                    val artist = parts[1].ifBlank { "未知歌手" }
                    val url = parts[2]
                    val cover = parts.getOrNull(3).orEmpty()
                    if (url.isNotEmpty()) list.add(MusicCardData(title, artist, url, cover))
                }
            }
            ""
        }.trim()
        return cleaned to list
    }

    private fun emitMusicCards(ctx: Context, db: AppDatabase, ch: Character, cards: List<MusicCardData>) {
        val isActive = App.activeChatCharacterId == ch.id && App.isForeground()
        for (card in cards.take(3)) {
            val meta = org.json.JSONObject()
                .put("title", card.title)
                .put("artist", card.artist)
                .put("url", card.url)
                .put("cover", card.cover)
                .toString()
            db.insertMessage(
                ChatMsg(
                    characterId = ch.id,
                    fromBot = true,
                    kind = MsgKind.MUSIC,
                    text = meta,
                    mediaPath = card.url
                ),
                incrementUnread = !isActive
            )
            if (!isActive && Prefs.notifyOn() && !ch.muted) {
                notifyNewMsg(ctx, ch, "[音乐] ${card.title}")
            }
        }
    }

    private fun extractImageTags(text: String, ch: Character): Pair<String, List<String>> {
        val prompts = mutableListOf<String>()
        val cleaned = IMAGE_TAG_REGEX.replace(text) { m ->
            val raw = m.groupValues[1].trim()
            if (raw.isNotEmpty()) {
                val finalPrompt = when {
                    raw.startsWith("SELF:", true) -> {
                        val desc = raw.substring(5).trim()
                        ImageGenClient.buildRealisticPhotoPrompt(isSelfie = true, appearance = ch.appearance, desc = desc)
                    }
                    raw.startsWith("SCENE:", true) -> {
                        val desc = raw.substring(6).trim()
                        ImageGenClient.buildRealisticPhotoPrompt(isSelfie = false, appearance = "", desc = desc)
                    }
                    else -> {
                        ImageGenClient.buildRealisticPhotoPrompt(isSelfie = false, appearance = "", desc = raw)
                    }
                }
                if (finalPrompt.isNotEmpty()) prompts.add(finalPrompt)
            }
            ""
        }.trim()
        return cleaned to prompts
    }

    private fun emitGeneratedImages(
        ctx: Context,
        db: AppDatabase,
        ch: Character,
        imgProvider: ProviderConfig,
        prompts: List<String>
    ) {
        val isActive = App.activeChatCharacterId == ch.id && App.isForeground()
        for (p in prompts.take(2)) {
            ImageGenClient.generate(ctx, imgProvider, p).onSuccess { imgFile ->
                db.insertMessage(
                    ChatMsg(
                        characterId = ch.id,
                        fromBot = true,
                        kind = MsgKind.IMAGE,
                        text = "[图片]",
                        mediaPath = imgFile.absolutePath
                    ),
                    incrementUnread = !isActive
                )
                if (!isActive && Prefs.notifyOn() && !ch.muted) {
                    notifyNewMsg(ctx, ch, "[图片]")
                }
            }
        }
    }

    private fun emitBotBubble(
        ctx: Context,
        db: AppDatabase,
        ch: Character,
        part: String,
        ttsProvider: ProviderConfig?,
        mimoStyleOverride: String? = null
    ) {
        val isActive = App.activeChatCharacterId == ch.id && App.isForeground()
        val msgToInsert = if (ttsProvider != null) {
            val styleToUse = if (TtsRouter.isMiMoProvider(ttsProvider)) mimoStyleOverride else null
            val synth = TtsRouter.synthesize(ctx, ttsProvider, part, ch.ttsVoice, styleToUse)
            if (synth.isFailure) {
                val errMsg = synth.exceptionOrNull()?.message ?: "未知错误"
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(ctx.applicationContext, "语音合成失败：$errMsg", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            synth.getOrNull()?.let { cacheMp3 ->
                val voiceDir = File(ctx.filesDir, "media/voices").apply { mkdirs() }
                val saved = File(voiceDir, "tts_${System.currentTimeMillis()}.mp3")
                try {
                    cacheMp3.copyTo(saved, overwrite = true)
                    cacheMp3.delete()
                    ChatMsg(
                        characterId = ch.id,
                        fromBot = true,
                        kind = MsgKind.VOICE,
                        text = part,
                        mediaPath = saved.absolutePath,
                        durationSec = readDurationSec(saved.absolutePath)
                    )
                } catch (_: Exception) {
                    ChatMsg(characterId = ch.id, fromBot = true, kind = MsgKind.TEXT, text = part)
                }
            } ?: ChatMsg(characterId = ch.id, fromBot = true, kind = MsgKind.TEXT, text = part)
        } else {
            ChatMsg(characterId = ch.id, fromBot = true, kind = MsgKind.TEXT, text = part)
        }
        db.insertMessage(msgToInsert, incrementUnread = !isActive)
        if (!isActive && Prefs.notifyOn() && !ch.muted) {
            notifyNewMsg(ctx, ch, if (msgToInsert.kind == MsgKind.VOICE) "[语音]" else part)
        }
    }

    fun computeSplitDelayMs(nextPart: String): Long {
        val base = Prefs.splitDelayMs().toLong().coerceIn(0L, 5000L)
        if (!Prefs.splitDynamicDelay()) return base
        val typingExtra = (nextPart.length * 24L).coerceAtMost(2200L)
        val jitter = (-120L..180L).random()
        return (base + typingExtra + jitter).coerceIn(150L, 6000L)
    }

    fun splitByRule(text: String, rule: String): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return listOf(trimmed)
        // 若包含富 Markdown 结构（代码块/表格/标题/列表/图片等），整体不拆分以保证完整渲染
        if (containsRichMarkdown(trimmed)) {
            return listOf(trimmed)
        }

        val minLen = Prefs.splitMinLen()
        val maxLen = Prefs.splitMaxLen()

        // 最高优先级判定：若开启了最小字数保护（默认 30 字），且整条长度不足以拆出至少两段 >= minLen，则直接不分段
        if (minLen > 0 && trimmed.length < minLen * 2) {
            return listOf(trimmed)
        }
        // 支持多选分段规则叠加生效（多个自定义分隔符 / 空行 / 换行 / 句末标点）
        val (ruleFlags, customDelims) = com.aichat.local.ui.CharacterEditActivity.parseSplitRules(rule)
        var initial = listOf(trimmed)
        for (delim in customDelims) {
            if (delim.isNotEmpty()) {
                initial = initial.flatMap { it.split(delim) }.map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
        if ("blank_line" in ruleFlags) {
            initial = initial.flatMap { it.split(Regex("\\n{2,}")) }.map { it.trim() }.filter { it.isNotEmpty() }
        }
        if ("newline" in ruleFlags) {
            initial = initial.flatMap { it.split(Regex("\\n+")) }.map { it.trim() }.filter { it.isNotEmpty() }
        }
        if ("sentence" in ruleFlags || (ruleFlags.isEmpty() && customDelims.isEmpty())) {
            initial = initial.flatMap { splitNaturalSentences(it, minAnchor = minLen.coerceAtLeast(4)) }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }

        // 1. 超过拆分阈值（默认 100 字）的长段，在自然标点处平滑拆分
        val expanded = mutableListOf<String>()
        for (seg in initial) {
            if (maxLen > 0 && seg.length > maxLen && !seg.contains("http://") && !seg.contains("https://")) {
                expanded.addAll(splitLongSegmentNaturally(seg, maxLen))
            } else {
                expanded.add(seg)
            }
        }

        // 2. 最高优先级后处理：强制保障拆分后的每一段不小于 minLen（默认 30 字），优先级高于标点等规则
        if (minLen <= 0 || expanded.size <= 1) {
            return expanded.ifEmpty { listOf(trimmed) }
        }
        val merged = mutableListOf<String>()
        var carry = ""
        for (seg in expanded) {
            val cur = if (carry.isEmpty()) seg else "$carry$seg"
            if (cur.length < minLen) {
                carry = cur
            } else {
                merged.add(cur)
                carry = ""
            }
        }
        if (carry.isNotEmpty()) {
            if (merged.isNotEmpty()) {
                merged[merged.lastIndex] = "${merged.last()}$carry"
            } else {
                merged.add(carry)
            }
        }
        return merged.ifEmpty { listOf(trimmed) }
    }

    private fun splitNaturalSentences(text: String, minAnchor: Int): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            sb.append(c)
            val isEnd = c in charArrayOf('。', '！', '？', '!', '?', '~', '～', '…')
            if (isEnd) {
                // 连续尾标点（如 "！！"、"……"、"~!"）一并保留
                while (i + 1 < text.length && text[i + 1] in charArrayOf('。', '！', '？', '!', '?', '~', '～', '…', '”', '」', ')', '）')) {
                    i++
                    sb.append(text[i])
                }
                if (sb.length >= minAnchor) {
                    val s = sb.toString().trim()
                    if (s.isNotEmpty()) out.add(s)
                    sb.setLength(0)
                }
            }
            i++
        }
        val rem = sb.toString().trim()
        if (rem.isNotEmpty()) out.add(rem)
        return out
    }

    private fun splitLongSegmentNaturally(seg: String, maxLen: Int): List<String> {
        val out = mutableListOf<String>()
        var rest = seg.trim()
        val strongEnds = charArrayOf('。', '！', '？', '!', '?', '…', '~', '～', '\n')
        val softEnds = charArrayOf('；', ';', '，', ',', '、')
        while (rest.length > maxLen) {
            val searchLimit = (maxLen * 1.15f).toInt().coerceAtMost(rest.length - 1)
            val minCut = (maxLen * 0.45f).toInt().coerceAtLeast(8)
            var cut = -1
            for (i in searchLimit downTo minCut) {
                if (rest[i] in strongEnds) {
                    cut = i + 1
                    break
                }
            }
            if (cut < 0) {
                for (i in searchLimit downTo minCut) {
                    if (rest[i] in softEnds) {
                        cut = i + 1
                        break
                    }
                }
            }
            if (cut < 0) {
                out.add(rest)
                return out
            }
            val head = rest.substring(0, cut).trim()
            if (head.isNotEmpty()) out.add(head)
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    /**
     * 从流式缓冲区中提取已经完全到达边界的完整段落，剩余未完结文本留在 buf 中继续等待。
     */
    private fun extractReadySegments(buf: StringBuilder, rule: String): List<String> {
        val out = mutableListOf<String>()
        val (ruleFlags, customDelims) = com.aichat.local.ui.CharacterEditActivity.parseSplitRules(rule)
        while (true) {
            val s = buf.toString()
            var cutIdx = -1
            var cutLen = 0
            for (d in customDelims) {
                val i = s.indexOf(d)
                if (i >= 0 && (cutIdx < 0 || i < cutIdx)) {
                    cutIdx = i; cutLen = d.length
                }
            }
            if ("blank_line" in ruleFlags) {
                val i = s.indexOf("\n\n")
                if (i >= 0 && (cutIdx < 0 || i < cutIdx)) {
                    var end = i + 2
                    while (end < s.length && s[end] == '\n') end++
                    cutIdx = i; cutLen = end - i
                }
            }
            if ("newline" in ruleFlags) {
                val i = s.indexOf('\n')
                if (i >= 0 && (cutIdx < 0 || i < cutIdx)) {
                    var end = i + 1
                    while (end < s.length && s[end] == '\n') end++
                    cutIdx = i; cutLen = end - i
                }
            }
            if ("sentence" in ruleFlags || (ruleFlags.isEmpty() && customDelims.isEmpty())) {
                for (i in s.indices) {
                    if (s[i] in charArrayOf('。', '！', '？', '!', '?') && i >= 4) {
                        val end = i + 1
                        if (cutIdx < 0 || end < cutIdx) {
                            cutIdx = end; cutLen = 0
                        }
                        break
                    }
                }
            }
            if (cutIdx < 0) return out
            val seg = s.substring(0, cutIdx).trim()
            buf.delete(0, cutIdx + cutLen)
            if (seg.isNotEmpty()) out.add(seg)
        }
    }

    private fun readDurationSec(path: String): Int {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(path)
            val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            ((ms + 500L) / 1000L).toInt().coerceIn(1, 60)
        } catch (_: Exception) {
            2
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    fun sendReminderNotification(ctx: Context, ch: Character, body: String) {
        notifyNewMsg(ctx, ch, body)
    }

    private fun notifyNewMsg(ctx: Context, ch: Character, body: String) {
        try {
            App.requestNotificationPermissionIfNeeded()
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val soundOn = Prefs.notifySoundOn()
            val vibrateOn = Prefs.notifyVibrateOn()
            val ringtoneStr = Prefs.notifyRingtoneUri()
            val channelId = App.ensureNotificationChannel(ctx, soundOn, vibrateOn, ringtoneStr)
            val pi = PendingIntent.getActivity(
                ctx, ch.id.hashCode(),
                Intent(ctx, ChatActivity::class.java).putExtra("characterId", ch.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val soundUri = if (soundOn) {
                if (ringtoneStr.isNotBlank()) android.net.Uri.parse(ringtoneStr)
                else android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
            } else null

            val builder = NotificationCompat.Builder(ctx, channelId)
                .setSmallIcon(R.drawable.ic_launcher_app)
                .setContentTitle(ch.name)
                .setContentText(body.take(80))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setContentIntent(pi)
            if (soundOn && soundUri != null) {
                builder.setSound(soundUri)
            } else {
                builder.setSound(null)
            }
            if (vibrateOn) {
                builder.setVibrate(longArrayOf(0L, 220L, 120L, 220L))
            } else {
                builder.setVibrate(longArrayOf(0L))
            }
            val notifId = 3000 + (ch.id.hashCode() and 0xFFFF)
            nm.notify(notifId, builder.build())
        } catch (_: Exception) {}
    }
}
