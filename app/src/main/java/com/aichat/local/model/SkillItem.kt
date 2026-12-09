package com.aichat.local.model

import java.util.UUID

object SkillKind {
    const val PROMPT = "PROMPT" // SKILL.md 知识与指令技能（渐进式按需加载）
    const val HTTP = "HTTP"     // 自定义 HTTP / Webhook 技能
}

data class SkillItem(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var kind: String = SkillKind.PROMPT,
    var description: String = "",
    var triggers: String = "",       // 逗号分隔触发关键词（命中时自动注入）
    var content: String = "",        // PROMPT 正文 或 HTTP Body 模板
    var httpMethod: String = "GET",
    var httpUrl: String = "",
    var httpHeaders: String = "",    // 每行一个 Key: Value
    var enabled: Boolean = true,
    var createdAt: Long = System.currentTimeMillis()
)

data class ReminderItem(
    val id: Long = 0L,
    val characterId: String = "",
    val characterName: String = "",
    val content: String,
    val triggerAt: Long,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class TodoItem(
    val id: Long = 0L,
    val content: String,
    val done: Boolean = false,
    val characterId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
