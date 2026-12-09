package com.aichat.local.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object TimeUtil {
    private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val md = SimpleDateFormat("M月d日", Locale.getDefault())
    private val mdHm = SimpleDateFormat("M月d日 HH:mm", Locale.getDefault())

    fun formatListTime(ts: Long): String {
        if (ts <= 0L) return ""
        val now = Calendar.getInstance()
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        val sameYear = now.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
        val dayDiff = now.get(Calendar.DAY_OF_YEAR) - cal.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> hm.format(Date(ts))
            sameYear && dayDiff == 1 -> "昨天"
            else -> md.format(Date(ts))
        }
    }

    fun formatChatTime(ts: Long): String {
        val now = Calendar.getInstance()
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        val sameYear = now.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
        val dayDiff = now.get(Calendar.DAY_OF_YEAR) - cal.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> hm.format(Date(ts))
            sameYear && dayDiff == 1 -> "昨天 ${hm.format(Date(ts))}"
            else -> mdHm.format(Date(ts))
        }
    }

    fun formatBubbleTime(ts: Long): String = hm.format(Date(ts))

    fun formatFullTime(ts: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

    fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "${bytes}B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
    }
}
