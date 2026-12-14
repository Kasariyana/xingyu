package com.aichat.local.model

object MsgKind {
    const val TEXT = 0
    const val IMAGE = 1
    const val VOICE = 2
    const val FILE = 3
    const val SYSTEM = 4
    const val CALL = 5
    const val MUSIC = 6
    const val VIDEO = 7
}

data class ChatMsg(
    val id: Long = 0L,
    val characterId: String,
    val fromBot: Boolean,
    val kind: Int = MsgKind.TEXT,
    val text: String = "",
    val mediaPath: String? = null,
    val durationSec: Int = 0,
    val fileSize: Long = 0L,
    val quoteText: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
