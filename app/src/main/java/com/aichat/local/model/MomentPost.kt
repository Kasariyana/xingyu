package com.aichat.local.model

data class MomentPost(
    val id: Long = 0L,
    val authorId: String,          // "me" 或 character.id
    val authorName: String,
    val authorAvatar: String? = null,
    val text: String = "",
    val imagePath: String? = null,
    val likes: List<String> = emptyList(), // 点赞人名字列表
    val createdAt: Long = System.currentTimeMillis()
)

data class MomentComment(
    val id: Long = 0L,
    val momentId: Long,
    val authorId: String,          // "me" 或 character.id
    val authorName: String,
    val replyToName: String? = null,
    val text: String,
    val createdAt: Long = System.currentTimeMillis()
)
