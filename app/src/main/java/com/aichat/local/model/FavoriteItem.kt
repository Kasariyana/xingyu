package com.aichat.local.model

data class FavoriteItem(
    val id: Long = 0L,
    val characterId: String,
    val characterName: String,
    val senderName: String,
    val kind: Int = MsgKind.TEXT,
    val text: String = "",
    val mediaPath: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
