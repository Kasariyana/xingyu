package com.aichat.local.model

import java.util.UUID

/**
 * 角色卡（含身份设定、外貌描述、回复规则、示例对话、PAD 情绪、每日日程、延迟回复与主动对话配置）
 */
data class Character(
    val id: String = newId(),
    var name: String,
    var avatarPath: String? = null,
    var appearance: String = "",          // 外貌描述（用于生图 SELF 一致性提示词）
    var systemPrompt: String = "",        // 身份设定
    var replyRules: String = "",          // 回复规则
    var exampleDialogue: String = "",     // 示例对话
    var worldInfo: String = "",           // 背景设定
    var greeting: String = "",            // 开场白
    var userRelation: String = "",        // 与用户关系
    var llmProviderId: String = "",       // 空字符串表示使用全局默认 LLM
    var ttsProviderId: String = "",       // 空字符串表示使用全局默认 TTS
    var ttsVoice: String = "",            // 空字符串表示使用 TTS 供应商默认音色
    var ttsStyle: String = "",            // 小米 MiMo 说话风格提示词
    var ttsAutoVoiceMode: Int = 2,        // 0=关闭(始终文字), 1=始终语音, 2=智能情境随机（默认开启）
    var ttsAutoFreq: Int = 1,             // 智能语音频率：0=偶尔, 1=适中, 2=频繁
    var splitBubbles: Int = 0,            // 0=跟随全局, 1=开启分段, 2=关闭分段
    var splitRule: String = "",           // ""=跟随全局, "blank_line"|"newline"|"sentence"|自定义分隔符
    var streamSegment: Int = 0,           // 0=跟随全局, 1=开启流式分段, 2=关闭
    var imageGenEnabled: Boolean = false, // 是否启用生图工具
    var imageGenFreq: Int = 1,            // 0=仅主动要求, 1=适中自然分享, 2=积极分享
    var webSearchEnabled: Boolean = false,// 是否启用联网搜索工具
    // ---------- PAD 情绪模型 ----------
    var padEnabled: Boolean = true,
    var padP: Float = 0.2f,               // 愉悦度 Pleasure [-1, 1]
    var padA: Float = 0.0f,               // 唤醒度 Arousal [-1, 1]
    var padD: Float = 0.0f,               // 支配度 Dominance [-1, 1]
    var padBaseP: Float = 0.2f,           // 性格基线 P
    var padBaseA: Float = 0.0f,           // 性格基线 A
    var padBaseD: Float = 0.0f,           // 性格基线 D
    var padUpdatedAt: Long = System.currentTimeMillis(),
    // ---------- 每日日程与延迟回复 ----------
    var scheduleEnabled: Boolean = true,
    var delayReplyEnabled: Boolean = true,
    var busyDelayMinSec: Int = 30,
    var busyDelayMaxSec: Int = 600,
    var wakeUpOnPoke: Boolean = true,
    // ---------- 主动对话 ----------
    var proactiveEnabled: Boolean = true,
    var proactiveLevel: Int = 1,          // 0=低, 1=中, 2=高
    var proactiveCooldownMin: Int = 180,  // 冷却时间（分钟）
    var proactiveDailyLimit: Int = 3,     // 每日上限
    var proactiveSentToday: Int = 0,
    var proactiveSentDate: String = "",
    var lastProactiveAt: Long = 0L,
    // ---------- 朋友圈 ----------
    var momentsEnabled: Boolean = true,
    var momentsWithImage: Boolean = false,
    var momentsCooldownMin: Int = 240,    // 最短发圈间隔（分钟，默认 4 小时）
    var momentsDailyLimit: Int = 1,       // 每日发圈上限（默认 1 条）
    var momentsSentToday: Int = 0,
    var momentsSentDate: String = "",
    var lastMomentAt: Long = 0L,
    // ---------- 上下文与记忆 ----------
    var contextTurns: Int = 15,           // 对话附带上下文轮数（1轮=1问1答）
    var memoryEnabled: Boolean = true,    // 是否启用该角色的长期记忆
    var memoryInjectCount: Int = 5,       // 向量记忆检索注入数量（0=不注入）
    var lastSummarizedMsgId: Long = 0L,   // 上次记忆总结到的消息 ID
    var pinned: Boolean = false,
    var muted: Boolean = false,
    var inChatList: Boolean = false,      // 是否显示在「最近聊天」列表（删除聊天仅置为 false，不删角色与记录）
    var unread: Int = 0,
    var draft: String = "",
    var lastMsgPreview: String = "",
    var lastMsgTime: Long = 0L
) {
    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}
