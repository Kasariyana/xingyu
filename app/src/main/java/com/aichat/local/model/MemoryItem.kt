package com.aichat.local.model

data class MemoryItem(
    val id: Long = 0L,
    val characterId: String,
    var content: String,
    var keywords: String = "",
    var category: String = "事实",
    var importance: Int = 5,          // 1~10
    var pinned: Boolean = false,      // 置顶核心记忆：永久注入、不遗忘、不覆盖
    var embedding: FloatArray? = null,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    var lastRecalledAt: Long = System.currentTimeMillis(),
    var recallCount: Int = 0
)
