package com.aichat.local.model

object ScheduleAvailability {
    const val FREE = "FREE"
    const val BUSY = "BUSY"
    const val SLEEPING = "SLEEPING"
}

data class ScheduleSlot(
    val id: Long = 0L,
    val characterId: String,
    val dateStr: String,          // yyyy-MM-dd
    val startHour: Int,           // 0..23
    val endHour: Int,             // 1..24
    val activity: String,         // 正在做的事情
    val availability: String = ScheduleAvailability.FREE,
    val moodHint: String = ""     // 可选情绪影响提示
)
