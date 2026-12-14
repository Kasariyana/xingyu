package com.aichat.local.ai

import android.content.Context
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.mcp.McpEngine
import com.aichat.local.model.Character
import com.aichat.local.model.MsgKind
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.util.TimeUtil
import com.aichat.local.voice.TtsRouter

/**
 * 负责单轮对话的 System Prompt 与上下文消息列表拼装，从 ChatEngine 主干流程解耦。
 */
object ChatPromptBuilder {

    data class PreparedTurn(
        val messages: MutableList<LlmMessage>,
        val imgProvider: ProviderConfig?,
        val searchEnabled: Boolean,
        val skillsEnabled: Boolean,
        val forbidActionBrackets: Boolean
    )

    fun isActionBracketsForbidden(ch: Character): Boolean {
        val r = ch.replyRules
        return r.contains("严禁括号") || (r.contains("禁止") && r.contains("括号")) || ch.name == "林星晚"
    }

    fun buildTurn(
        ctx: Context,
        db: AppDatabase,
        ch: Character,
        queryText: String,
        imagePath: String?,
        saveReplyToDb: Boolean,
        extraContextNote: String?,
        memResult: MemoryRetrievalResult
    ): PreparedTurn {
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
        val skillsEnabled = saveReplyToDb && Prefs.skillsToolEnabled(ch.id)

        if (searchEnabled) {
            sysSb.append(
                "【工具：联网搜索】当用户询问实时资讯、天气、新闻、价格、最新事件或你不确定的公开事实时，" +
                    "请先且仅输出一行 `[SEARCH:简洁搜索关键词]`（不要附带其他文字）。系统会自动联网检索并整理摘要交给你，之后你再自然回复。日常闲聊不要调用搜索。\n\n"
            )
        }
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
            sysSb.append(McpEngine.buildMcpPrompt(ctx))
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

        val preResolvedTts = ChatEngine.resolveTts(db, ch)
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

        val maxHistoryMsgs = (ch.contextTurns.coerceIn(1, 50)) * 2
        val recent = db.getMessages(ch.id, maxHistoryMsgs + 4)
            .filter { it.kind == MsgKind.TEXT || it.kind == MsgKind.IMAGE || it.kind == MsgKind.VOICE }
            .takeLast(maxHistoryMsgs)

        for (m in recent) {
            val role = if (m.fromBot) "assistant" else "user"
            val cleanedMsgText = if (m.fromBot && forbidActionBrackets) {
                RichMediaParser.stripActionBrackets(m.text).ifBlank { m.text }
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

        return PreparedTurn(
            messages = llmMessages,
            imgProvider = imgProvider,
            searchEnabled = searchEnabled,
            skillsEnabled = skillsEnabled,
            forbidActionBrackets = forbidActionBrackets
        )
    }
}
