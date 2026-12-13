package com.aichat.local.data.dao

import android.content.ContentValues
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.UsageRecord
import com.aichat.local.model.ScheduleAvailability
import com.aichat.local.model.ScheduleSlot

/**
 * 每日日程、延迟待回复任务与 API 用量日志表 DAO。
 */
class ScheduleDao(private val db: AppDatabase) {

    // ---------- Schedules ----------

    fun getSchedules(characterId: String, dateStr: String): List<ScheduleSlot> {
        val out = mutableListOf<ScheduleSlot>()
        db.readableDatabase.query(
            "schedules", null, "character_id=? AND date_str=?",
            arrayOf(characterId, dateStr), null, null, "start_hour ASC"
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ScheduleSlot(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
                        dateStr = c.getString(c.getColumnIndexOrThrow("date_str")),
                        startHour = c.getInt(c.getColumnIndexOrThrow("start_hour")),
                        endHour = c.getInt(c.getColumnIndexOrThrow("end_hour")),
                        activity = c.getString(c.getColumnIndexOrThrow("activity")),
                        availability = c.getString(c.getColumnIndexOrThrow("availability")),
                        moodHint = c.getString(c.getColumnIndexOrThrow("mood_hint"))
                    )
                )
            }
        }
        return out
    }

    fun replaceSchedules(characterId: String, dateStr: String, slots: List<ScheduleSlot>) {
        db.writableDatabase.delete("schedules", "character_id=? AND date_str=?", arrayOf(characterId, dateStr))
        for (s in slots) {
            val cv = ContentValues().apply {
                put("character_id", characterId)
                put("date_str", dateStr)
                put("start_hour", s.startHour.coerceIn(0, 23))
                put("end_hour", s.endHour.coerceIn(1, 24))
                put("activity", s.activity)
                put("availability", s.availability.ifBlank { ScheduleAvailability.FREE })
                put("mood_hint", s.moodHint)
            }
            db.writableDatabase.insert("schedules", null, cv)
        }
        db.bump()
    }

    // ---------- Pending Delayed Replies ----------

    fun enqueuePendingReply(characterId: String, triggerAt: Long, reason: String) {
        db.writableDatabase.delete("pending_replies", "character_id=?", arrayOf(characterId))
        val cv = ContentValues().apply {
            put("character_id", characterId)
            put("trigger_at", triggerAt)
            put("reason", reason)
            put("created_at", System.currentTimeMillis())
        }
        db.writableDatabase.insert("pending_replies", null, cv)
    }

    fun getDuePendingReplies(nowMs: Long = System.currentTimeMillis()): List<AppDatabase.PendingReply> {
        val out = mutableListOf<AppDatabase.PendingReply>()
        db.readableDatabase.query("pending_replies", null, "trigger_at<=?", arrayOf(nowMs.toString()), null, null, "trigger_at ASC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    AppDatabase.PendingReply(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
                        triggerAt = c.getLong(c.getColumnIndexOrThrow("trigger_at")),
                        reason = c.getString(c.getColumnIndexOrThrow("reason"))
                    )
                )
            }
        }
        return out
    }

    fun clearPendingReply(characterId: String) {
        db.writableDatabase.delete("pending_replies", "character_id=?", arrayOf(characterId))
    }

    // ---------- Usage Logs ----------

    fun insertUsageLog(r: UsageRecord) {
        val cv = ContentValues().apply {
            put("ts", r.ts)
            put("kind", r.kind)
            put("provider_name", r.providerName)
            put("model", r.model)
            put("character_id", r.characterId)
            put("character_name", r.characterName)
            put("prompt_tokens", r.promptTokens)
            put("completion_tokens", r.completionTokens)
            put("total_tokens", r.totalTokens)
            put("chars_count", r.charsCount)
            put("duration_ms", r.durationMs)
            put("success", if (r.success) 1 else 0)
        }
        db.writableDatabase.insert("usage_logs", null, cv)
    }

    fun queryUsageLogs(sinceMs: Long): List<UsageRecord> {
        val out = mutableListOf<UsageRecord>()
        val sel = if (sinceMs > 0L) "ts>=?" else null
        val args = if (sinceMs > 0L) arrayOf(sinceMs.toString()) else null
        db.readableDatabase.query("usage_logs", null, sel, args, null, null, "ts ASC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    UsageRecord(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        ts = c.getLong(c.getColumnIndexOrThrow("ts")),
                        kind = c.getString(c.getColumnIndexOrThrow("kind")),
                        providerName = c.getString(c.getColumnIndexOrThrow("provider_name")),
                        model = c.getString(c.getColumnIndexOrThrow("model")),
                        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
                        characterName = c.getString(c.getColumnIndexOrThrow("character_name")),
                        promptTokens = c.getInt(c.getColumnIndexOrThrow("prompt_tokens")),
                        completionTokens = c.getInt(c.getColumnIndexOrThrow("completion_tokens")),
                        totalTokens = c.getInt(c.getColumnIndexOrThrow("total_tokens")),
                        charsCount = c.getInt(c.getColumnIndexOrThrow("chars_count")),
                        durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms")),
                        success = c.getInt(c.getColumnIndexOrThrow("success")) != 0
                    )
                )
            }
        }
        return out
    }

    fun clearUsageLogs() {
        db.writableDatabase.delete("usage_logs", null, null)
    }
}
