package com.aichat.local.model

import org.json.JSONArray

data class MomentPost(
    val id: Long = 0L,
    val authorId: String,          // "me" 或 character.id
    val authorName: String,
    val authorAvatar: String? = null,
    val text: String = "",
    val imagePath: String? = null, // 单图直接存路径，多图存 JSONArray 字符串，完全兼容旧数据
    val likes: List<String> = emptyList(), // 点赞人名字列表
    val createdAt: Long = System.currentTimeMillis()
) {
    fun imagePaths(): List<String> {
        val raw = imagePath?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        if (raw.startsWith("[")) {
            return try {
                val arr = JSONArray(raw)
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i).trim()
                    if (p.isNotEmpty()) out.add(p)
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }
        return listOf(raw)
    }

    companion object {
        fun encodeImagePaths(paths: List<String>): String? {
            val clean = paths.map { it.trim() }.filter { it.isNotEmpty() }
            return when (clean.size) {
                0 -> null
                1 -> clean[0]
                else -> JSONArray(clean).toString()
            }
        }
    }
}

data class MomentComment(
    val id: Long = 0L,
    val momentId: Long,
    val authorId: String,          // "me" 或 character.id
    val authorName: String,
    val replyToName: String? = null,
    val text: String,
    val createdAt: Long = System.currentTimeMillis()
)
