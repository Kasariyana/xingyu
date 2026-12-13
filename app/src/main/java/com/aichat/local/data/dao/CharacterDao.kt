package com.aichat.local.data.dao

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.Character

/**
 * 角色卡与会话元数据表 DAO（含情绪 PAD 状态与主动对话记录）。
 */
class CharacterDao(private val db: AppDatabase) {

    fun getAllCharacters(): List<Character> {
        val out = mutableListOf<Character>()
        db.readableDatabase.query(
            "characters", null, null, null, null, null,
            "pinned DESC, last_msg_time DESC, name ASC"
        ).use { c ->
            while (c.moveToNext()) out.add(readCharacter(c))
        }
        return out
    }

    fun getChatListCharacters(): List<Character> {
        val out = mutableListOf<Character>()
        db.readableDatabase.query(
            "characters", null, "in_chat_list=1", null, null, null,
            "pinned DESC, last_msg_time DESC, name ASC"
        ).use { c ->
            while (c.moveToNext()) out.add(readCharacter(c))
        }
        return out
    }

    fun removeFromChatList(id: String) {
        val cv = ContentValues().apply {
            put("in_chat_list", 0)
            put("unread", 0)
        }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        db.bump()
    }

    fun getCharacter(id: String): Character? {
        db.readableDatabase.query("characters", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (c.moveToFirst()) return readCharacter(c)
        }
        return null
    }

    fun upsertCharacter(ch: Character) {
        val cv = ContentValues().apply {
            put("id", ch.id)
            put("name", ch.name)
            put("avatar_path", ch.avatarPath)
            put("appearance", ch.appearance)
            put("system_prompt", ch.systemPrompt)
            put("reply_rules", ch.replyRules)
            put("example_dialogue", ch.exampleDialogue)
            put("world_info", ch.worldInfo)
            put("greeting", ch.greeting)
            put("user_relation", ch.userRelation)
            put("llm_provider_id", ch.llmProviderId)
            put("tts_provider_id", ch.ttsProviderId)
            put("tts_voice", ch.ttsVoice)
            put("tts_style", ch.ttsStyle)
            put("tts_auto_voice", ch.ttsAutoVoiceMode)
            put("tts_auto_freq", ch.ttsAutoFreq)
            put("split_bubbles", ch.splitBubbles)
            put("split_rule", ch.splitRule)
            put("stream_segment", ch.streamSegment)
            put("image_gen_enabled", if (ch.imageGenEnabled) 1 else 0)
            put("image_gen_freq", ch.imageGenFreq)
            put("web_search_enabled", if (ch.webSearchEnabled) 1 else 0)
            put("pad_enabled", if (ch.padEnabled) 1 else 0)
            put("pad_p", ch.padP)
            put("pad_a", ch.padA)
            put("pad_d", ch.padD)
            put("pad_base_p", ch.padBaseP)
            put("pad_base_a", ch.padBaseA)
            put("pad_base_d", ch.padBaseD)
            put("pad_updated_at", ch.padUpdatedAt)
            put("schedule_enabled", if (ch.scheduleEnabled) 1 else 0)
            put("delay_reply_enabled", if (ch.delayReplyEnabled) 1 else 0)
            put("busy_delay_min_sec", ch.busyDelayMinSec)
            put("busy_delay_max_sec", ch.busyDelayMaxSec)
            put("wake_up_on_poke", if (ch.wakeUpOnPoke) 1 else 0)
            put("proactive_enabled", if (ch.proactiveEnabled) 1 else 0)
            put("proactive_level", ch.proactiveLevel)
            put("proactive_cooldown_min", ch.proactiveCooldownMin)
            put("proactive_daily_limit", ch.proactiveDailyLimit)
            put("proactive_sent_today", ch.proactiveSentToday)
            put("proactive_sent_date", ch.proactiveSentDate)
            put("last_proactive_at", ch.lastProactiveAt)
            put("moments_enabled", if (ch.momentsEnabled) 1 else 0)
            put("moments_with_image", if (ch.momentsWithImage) 1 else 0)
            put("moments_cooldown_min", ch.momentsCooldownMin)
            put("moments_daily_limit", ch.momentsDailyLimit)
            put("moments_sent_today", ch.momentsSentToday)
            put("moments_sent_date", ch.momentsSentDate)
            put("last_moment_at", ch.lastMomentAt)
            put("context_turns", ch.contextTurns)
            put("memory_enabled", if (ch.memoryEnabled) 1 else 0)
            put("memory_inject_count", ch.memoryInjectCount)
            put("last_summarized_msg_id", ch.lastSummarizedMsgId)
            put("pinned", if (ch.pinned) 1 else 0)
            put("muted", if (ch.muted) 1 else 0)
            put("in_chat_list", if (ch.inChatList) 1 else 0)
            put("unread", ch.unread)
            put("draft", ch.draft)
            put("last_msg_preview", ch.lastMsgPreview)
            put("last_msg_time", ch.lastMsgTime)
        }
        db.writableDatabase.insertWithOnConflict("characters", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        db.bump()
    }

    fun deleteCharacter(id: String) {
        db.clearMessages(id)
        db.clearMemories(id)
        db.writableDatabase.delete("schedules", "character_id=?", arrayOf(id))
        db.writableDatabase.delete("pending_replies", "character_id=?", arrayOf(id))
        db.writableDatabase.execSQL(
            "DELETE FROM moment_comments WHERE author_id=? OR moment_id IN (SELECT id FROM moments WHERE author_id=?)",
            arrayOf(id, id)
        )
        db.writableDatabase.delete("moments", "author_id=?", arrayOf(id))
        db.writableDatabase.delete("characters", "id=?", arrayOf(id))
        db.bump()
    }

    fun cleanupOrphanMoments() {
        db.writableDatabase.execSQL(
            "DELETE FROM moment_comments WHERE moment_id IN (SELECT id FROM moments WHERE author_id != 'me' AND author_id NOT IN (SELECT id FROM characters))"
        )
        db.writableDatabase.execSQL(
            "DELETE FROM moment_comments WHERE author_id != 'me' AND author_id NOT IN (SELECT id FROM characters)"
        )
        db.writableDatabase.execSQL(
            "DELETE FROM moments WHERE author_id != 'me' AND author_id NOT IN (SELECT id FROM characters)"
        )
        db.bump()
    }

    fun setPinned(id: String, v: Boolean) { updateCharCol(id, "pinned", if (v) 1 else 0) }
    fun setMuted(id: String, v: Boolean) { updateCharCol(id, "muted", if (v) 1 else 0) }
    fun setUnread(id: String, v: Int) { updateCharCol(id, "unread", v.coerceAtLeast(0)) }

    fun setDraft(id: String, v: String) {
        val cv = ContentValues().apply { put("draft", v) }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        db.bump()
    }

    fun setTtsAutoVoiceConfig(id: String, mode: Int, freq: Int) {
        db.writableDatabase.update(
            "characters",
            ContentValues().apply {
                put("tts_auto_voice", mode.coerceIn(0, 2))
                put("tts_auto_freq", freq.coerceIn(0, 2))
            },
            "id=?",
            arrayOf(id)
        )
        db.bump()
    }

    fun setSplitConfig(id: String, splitBubbles: Int, splitRule: String, streamSegment: Int) {
        val cv = ContentValues().apply {
            put("split_bubbles", splitBubbles)
            put("split_rule", splitRule)
            put("stream_segment", streamSegment)
        }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        db.bump()
    }

    fun setToolConfig(id: String, imageGenEnabled: Boolean, imageGenFreq: Int, webSearchEnabled: Boolean) {
        val cv = ContentValues().apply {
            put("image_gen_enabled", if (imageGenEnabled) 1 else 0)
            put("image_gen_freq", imageGenFreq.coerceIn(0, 2))
            put("web_search_enabled", if (webSearchEnabled) 1 else 0)
        }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        db.bump()
    }

    fun setLastSummarizedMsgId(id: String, msgId: Long) {
        val cv = ContentValues().apply { put("last_summarized_msg_id", msgId) }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(id))
    }

    fun updatePadState(characterId: String, p: Float, a: Float, d: Float, updatedAt: Long = System.currentTimeMillis()) {
        val cv = ContentValues().apply {
            put("pad_p", p.coerceIn(-1f, 1f))
            put("pad_a", a.coerceIn(-1f, 1f))
            put("pad_d", d.coerceIn(-1f, 1f))
            put("pad_updated_at", updatedAt)
        }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        db.bump()
    }

    fun recordProactiveSent(characterId: String, dateStr: String, nowMs: Long = System.currentTimeMillis()) {
        val ch = getCharacter(characterId) ?: return
        val nextCnt = if (ch.proactiveSentDate == dateStr) ch.proactiveSentToday + 1 else 1
        val cv = ContentValues().apply {
            put("proactive_sent_today", nextCnt)
            put("proactive_sent_date", dateStr)
            put("last_proactive_at", nowMs)
        }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        db.bump()
    }

    private fun updateCharCol(id: String, col: String, v: Int) {
        val cv = ContentValues().apply { put(col, v) }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        db.bump()
    }

    private fun readCharacter(c: Cursor) = Character(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        avatarPath = c.getString(c.getColumnIndexOrThrow("avatar_path")),
        appearance = c.getString(c.getColumnIndexOrThrow("appearance")),
        systemPrompt = c.getString(c.getColumnIndexOrThrow("system_prompt")),
        replyRules = c.getString(c.getColumnIndexOrThrow("reply_rules")),
        exampleDialogue = c.getString(c.getColumnIndexOrThrow("example_dialogue")),
        worldInfo = c.getString(c.getColumnIndexOrThrow("world_info")),
        greeting = c.getString(c.getColumnIndexOrThrow("greeting")),
        userRelation = c.getString(c.getColumnIndexOrThrow("user_relation")),
        llmProviderId = c.getString(c.getColumnIndexOrThrow("llm_provider_id")),
        ttsProviderId = c.getString(c.getColumnIndexOrThrow("tts_provider_id")),
        ttsVoice = c.getString(c.getColumnIndexOrThrow("tts_voice")),
        ttsStyle = c.getString(c.getColumnIndexOrThrow("tts_style")),
        ttsAutoVoiceMode = c.getInt(c.getColumnIndexOrThrow("tts_auto_voice")).coerceIn(0, 2),
        ttsAutoFreq = run {
            val idx = c.getColumnIndex("tts_auto_freq")
            if (idx >= 0) c.getInt(idx).coerceIn(0, 2) else 1
        },
        splitBubbles = c.getInt(c.getColumnIndexOrThrow("split_bubbles")),
        splitRule = c.getString(c.getColumnIndexOrThrow("split_rule")),
        streamSegment = c.getInt(c.getColumnIndexOrThrow("stream_segment")),
        imageGenEnabled = c.getInt(c.getColumnIndexOrThrow("image_gen_enabled")) != 0,
        imageGenFreq = c.getInt(c.getColumnIndexOrThrow("image_gen_freq")),
        webSearchEnabled = c.getInt(c.getColumnIndexOrThrow("web_search_enabled")) != 0,
        padEnabled = c.getInt(c.getColumnIndexOrThrow("pad_enabled")) != 0,
        padP = c.getFloat(c.getColumnIndexOrThrow("pad_p")),
        padA = c.getFloat(c.getColumnIndexOrThrow("pad_a")),
        padD = c.getFloat(c.getColumnIndexOrThrow("pad_d")),
        padBaseP = c.getFloat(c.getColumnIndexOrThrow("pad_base_p")),
        padBaseA = c.getFloat(c.getColumnIndexOrThrow("pad_base_a")),
        padBaseD = c.getFloat(c.getColumnIndexOrThrow("pad_base_d")),
        padUpdatedAt = c.getLong(c.getColumnIndexOrThrow("pad_updated_at")),
        scheduleEnabled = c.getInt(c.getColumnIndexOrThrow("schedule_enabled")) != 0,
        delayReplyEnabled = c.getInt(c.getColumnIndexOrThrow("delay_reply_enabled")) != 0,
        busyDelayMinSec = c.getInt(c.getColumnIndexOrThrow("busy_delay_min_sec")),
        busyDelayMaxSec = c.getInt(c.getColumnIndexOrThrow("busy_delay_max_sec")),
        wakeUpOnPoke = c.getInt(c.getColumnIndexOrThrow("wake_up_on_poke")) != 0,
        proactiveEnabled = c.getInt(c.getColumnIndexOrThrow("proactive_enabled")) != 0,
        proactiveLevel = c.getInt(c.getColumnIndexOrThrow("proactive_level")),
        proactiveCooldownMin = c.getInt(c.getColumnIndexOrThrow("proactive_cooldown_min")),
        proactiveDailyLimit = c.getInt(c.getColumnIndexOrThrow("proactive_daily_limit")),
        proactiveSentToday = c.getInt(c.getColumnIndexOrThrow("proactive_sent_today")),
        proactiveSentDate = c.getString(c.getColumnIndexOrThrow("proactive_sent_date")),
        lastProactiveAt = c.getLong(c.getColumnIndexOrThrow("last_proactive_at")),
        momentsEnabled = c.getInt(c.getColumnIndexOrThrow("moments_enabled")) != 0,
        momentsWithImage = c.getInt(c.getColumnIndexOrThrow("moments_with_image")) != 0,
        momentsCooldownMin = c.getInt(c.getColumnIndexOrThrow("moments_cooldown_min")),
        momentsDailyLimit = c.getInt(c.getColumnIndexOrThrow("moments_daily_limit")),
        momentsSentToday = c.getInt(c.getColumnIndexOrThrow("moments_sent_today")),
        momentsSentDate = c.getString(c.getColumnIndexOrThrow("moments_sent_date")),
        lastMomentAt = c.getLong(c.getColumnIndexOrThrow("last_moment_at")),
        contextTurns = c.getInt(c.getColumnIndexOrThrow("context_turns")),
        memoryEnabled = c.getInt(c.getColumnIndexOrThrow("memory_enabled")) != 0,
        memoryInjectCount = c.getInt(c.getColumnIndexOrThrow("memory_inject_count")),
        lastSummarizedMsgId = c.getLong(c.getColumnIndexOrThrow("last_summarized_msg_id")),
        pinned = c.getInt(c.getColumnIndexOrThrow("pinned")) != 0,
        muted = c.getInt(c.getColumnIndexOrThrow("muted")) != 0,
        inChatList = c.getInt(c.getColumnIndexOrThrow("in_chat_list")) != 0,
        unread = c.getInt(c.getColumnIndexOrThrow("unread")),
        draft = c.getString(c.getColumnIndexOrThrow("draft")),
        lastMsgPreview = c.getString(c.getColumnIndexOrThrow("last_msg_preview")),
        lastMsgTime = c.getLong(c.getColumnIndexOrThrow("last_msg_time"))
    )
}
