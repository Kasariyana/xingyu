package com.aichat.local.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.FavoriteItem
import com.aichat.local.model.MemoryItem
import com.aichat.local.model.MomentComment
import com.aichat.local.model.MomentPost
import com.aichat.local.model.MsgKind
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ReminderItem
import com.aichat.local.model.ScheduleAvailability
import com.aichat.local.model.ScheduleSlot
import com.aichat.local.model.SkillItem
import com.aichat.local.model.TodoItem
import com.aichat.local.util.AppLogger
import org.json.JSONArray
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AppDatabase private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "local_ai_chat.db", null, 10) {

    private val providerDao = com.aichat.local.data.dao.ProviderDao(this)
    private val memoryDao = com.aichat.local.data.dao.MemoryDao(this)
    private val momentsDao = com.aichat.local.data.dao.MomentsDao(this)
    private val skillsDao = com.aichat.local.data.dao.SkillsDao(this)

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version

    fun bump() {
        _version.value = System.nanoTime()
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try {
            db.enableWriteAheadLogging()
        } catch (e: Exception) {
            AppLogger.w("AppDatabase", "enableWriteAheadLogging failed: ${e.message}")
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS providers (
                id TEXT PRIMARY KEY,
                kind TEXT NOT NULL,
                name TEXT NOT NULL,
                preset_key TEXT NOT NULL DEFAULT 'custom',
                protocol TEXT NOT NULL DEFAULT '',
                base_url TEXT NOT NULL DEFAULT '',
                api_key TEXT NOT NULL DEFAULT '',
                model TEXT NOT NULL DEFAULT '',
                default_voice TEXT NOT NULL DEFAULT '',
                temperature REAL NOT NULL DEFAULT 0.7,
                max_tokens INTEGER NOT NULL DEFAULT 2048,
                support_vision INTEGER NOT NULL DEFAULT 0,
                is_default INTEGER NOT NULL DEFAULT 0,
                models_json TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS characters (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                avatar_path TEXT,
                appearance TEXT NOT NULL DEFAULT '',
                system_prompt TEXT NOT NULL DEFAULT '',
                reply_rules TEXT NOT NULL DEFAULT '',
                example_dialogue TEXT NOT NULL DEFAULT '',
                world_info TEXT NOT NULL DEFAULT '',
                greeting TEXT NOT NULL DEFAULT '',
                user_relation TEXT NOT NULL DEFAULT '',
                llm_provider_id TEXT NOT NULL DEFAULT '',
                tts_provider_id TEXT NOT NULL DEFAULT '',
                tts_voice TEXT NOT NULL DEFAULT '',
                tts_style TEXT NOT NULL DEFAULT '',
                tts_auto_voice INTEGER NOT NULL DEFAULT 2,
                tts_auto_freq INTEGER NOT NULL DEFAULT 1,
                split_bubbles INTEGER NOT NULL DEFAULT 0,
                split_rule TEXT NOT NULL DEFAULT '',
                stream_segment INTEGER NOT NULL DEFAULT 0,
                image_gen_enabled INTEGER NOT NULL DEFAULT 0,
                image_gen_freq INTEGER NOT NULL DEFAULT 1,
                web_search_enabled INTEGER NOT NULL DEFAULT 0,
                pad_enabled INTEGER NOT NULL DEFAULT 1,
                pad_p REAL NOT NULL DEFAULT 0.2,
                pad_a REAL NOT NULL DEFAULT 0.0,
                pad_d REAL NOT NULL DEFAULT 0.0,
                pad_base_p REAL NOT NULL DEFAULT 0.2,
                pad_base_a REAL NOT NULL DEFAULT 0.0,
                pad_base_d REAL NOT NULL DEFAULT 0.0,
                pad_updated_at INTEGER NOT NULL DEFAULT 0,
                schedule_enabled INTEGER NOT NULL DEFAULT 1,
                delay_reply_enabled INTEGER NOT NULL DEFAULT 1,
                busy_delay_min_sec INTEGER NOT NULL DEFAULT 30,
                busy_delay_max_sec INTEGER NOT NULL DEFAULT 600,
                wake_up_on_poke INTEGER NOT NULL DEFAULT 1,
                proactive_enabled INTEGER NOT NULL DEFAULT 1,
                proactive_level INTEGER NOT NULL DEFAULT 1,
                proactive_cooldown_min INTEGER NOT NULL DEFAULT 180,
                proactive_daily_limit INTEGER NOT NULL DEFAULT 3,
                proactive_sent_today INTEGER NOT NULL DEFAULT 0,
                proactive_sent_date TEXT NOT NULL DEFAULT '',
                last_proactive_at INTEGER NOT NULL DEFAULT 0,
                moments_enabled INTEGER NOT NULL DEFAULT 1,
                moments_with_image INTEGER NOT NULL DEFAULT 0,
                moments_cooldown_min INTEGER NOT NULL DEFAULT 240,
                moments_daily_limit INTEGER NOT NULL DEFAULT 1,
                moments_sent_today INTEGER NOT NULL DEFAULT 0,
                moments_sent_date TEXT NOT NULL DEFAULT '',
                last_moment_at INTEGER NOT NULL DEFAULT 0,
                context_turns INTEGER NOT NULL DEFAULT 15,
                memory_enabled INTEGER NOT NULL DEFAULT 1,
                memory_inject_count INTEGER NOT NULL DEFAULT 5,
                last_summarized_msg_id INTEGER NOT NULL DEFAULT 0,
                pinned INTEGER NOT NULL DEFAULT 0,
                muted INTEGER NOT NULL DEFAULT 0,
                in_chat_list INTEGER NOT NULL DEFAULT 0,
                unread INTEGER NOT NULL DEFAULT 0,
                draft TEXT NOT NULL DEFAULT '',
                last_msg_preview TEXT NOT NULL DEFAULT '',
                last_msg_time INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                character_id TEXT NOT NULL,
                from_bot INTEGER NOT NULL,
                kind INTEGER NOT NULL DEFAULT 0,
                text TEXT NOT NULL DEFAULT '',
                media_path TEXT,
                duration_sec INTEGER NOT NULL DEFAULT 0,
                file_size INTEGER NOT NULL DEFAULT 0,
                quote_text TEXT,
                timestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_msg_char ON messages(character_id, id)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                character_id TEXT NOT NULL,
                content TEXT NOT NULL,
                keywords TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '事实',
                importance INTEGER NOT NULL DEFAULT 5,
                pinned INTEGER NOT NULL DEFAULT 0,
                embedding BLOB,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                last_recalled_at INTEGER NOT NULL,
                recall_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_mem_char ON memories(character_id, id)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS favorites (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                character_id TEXT NOT NULL,
                character_name TEXT NOT NULL,
                sender_name TEXT NOT NULL,
                kind INTEGER NOT NULL DEFAULT 0,
                text TEXT NOT NULL DEFAULT '',
                media_path TEXT,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS schedules (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                character_id TEXT NOT NULL,
                date_str TEXT NOT NULL,
                start_hour INTEGER NOT NULL,
                end_hour INTEGER NOT NULL,
                activity TEXT NOT NULL,
                availability TEXT NOT NULL DEFAULT 'FREE',
                mood_hint TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sched_char_date ON schedules(character_id, date_str)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS pending_replies (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                character_id TEXT NOT NULL,
                trigger_at INTEGER NOT NULL,
                reason TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS moments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                author_id TEXT NOT NULL,
                author_name TEXT NOT NULL,
                author_avatar TEXT,
                text TEXT NOT NULL DEFAULT '',
                image_path TEXT,
                likes_json TEXT NOT NULL DEFAULT '[]',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS moment_comments (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                moment_id INTEGER NOT NULL,
                author_id TEXT NOT NULL,
                author_name TEXT NOT NULL,
                reply_to_name TEXT,
                text TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_mcomment_mid ON moment_comments(moment_id, id)")
        createSkillTables(db)
        createUsageTable(db)
    }

    private fun execMigrationAlter(db: SQLiteDatabase, sql: String) {
        try {
            db.execSQL(sql)
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (!msg.contains("duplicate column", ignoreCase = true)) {
                com.aichat.local.util.AppLogger.w("AppDatabase", "Migration SQL skipped ($sql): $msg")
            }
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        com.aichat.local.util.AppLogger.i("AppDatabase", "Upgrading DB v$oldVersion -> v$newVersion")
        db.beginTransaction()
        try {
            if (oldVersion < 2) {
                val alters = listOf(
                    "ALTER TABLE characters ADD COLUMN reply_rules TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE characters ADD COLUMN example_dialogue TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE characters ADD COLUMN split_bubbles INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN split_rule TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE characters ADD COLUMN stream_segment INTEGER NOT NULL DEFAULT 0"
                )
                for (sql in alters) execMigrationAlter(db, sql)
            }
            if (oldVersion < 3) {
                val alters3 = listOf(
                    "ALTER TABLE characters ADD COLUMN image_gen_enabled INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN image_gen_freq INTEGER NOT NULL DEFAULT 1",
                    "ALTER TABLE characters ADD COLUMN web_search_enabled INTEGER NOT NULL DEFAULT 0"
                )
                for (sql in alters3) execMigrationAlter(db, sql)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS favorites (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        character_id TEXT NOT NULL,
                        character_name TEXT NOT NULL,
                        sender_name TEXT NOT NULL,
                        kind INTEGER NOT NULL DEFAULT 0,
                        text TEXT NOT NULL DEFAULT '',
                        media_path TEXT,
                        created_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
            if (oldVersion < 4) {
                val alters4 = listOf(
                    "ALTER TABLE characters ADD COLUMN appearance TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE characters ADD COLUMN pad_enabled INTEGER NOT NULL DEFAULT 1",
                    "ALTER TABLE characters ADD COLUMN pad_p REAL NOT NULL DEFAULT 0.2",
                    "ALTER TABLE characters ADD COLUMN pad_a REAL NOT NULL DEFAULT 0.0",
                    "ALTER TABLE characters ADD COLUMN pad_d REAL NOT NULL DEFAULT 0.0",
                    "ALTER TABLE characters ADD COLUMN pad_base_p REAL NOT NULL DEFAULT 0.2",
                    "ALTER TABLE characters ADD COLUMN pad_base_a REAL NOT NULL DEFAULT 0.0",
                    "ALTER TABLE characters ADD COLUMN pad_base_d REAL NOT NULL DEFAULT 0.0",
                    "ALTER TABLE characters ADD COLUMN pad_updated_at INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN schedule_enabled INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN delay_reply_enabled INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN busy_delay_min_sec INTEGER NOT NULL DEFAULT 30",
                    "ALTER TABLE characters ADD COLUMN busy_delay_max_sec INTEGER NOT NULL DEFAULT 180",
                    "ALTER TABLE characters ADD COLUMN wake_up_on_poke INTEGER NOT NULL DEFAULT 1",
                    "ALTER TABLE characters ADD COLUMN proactive_enabled INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN proactive_level INTEGER NOT NULL DEFAULT 1",
                    "ALTER TABLE characters ADD COLUMN proactive_cooldown_min INTEGER NOT NULL DEFAULT 180",
                    "ALTER TABLE characters ADD COLUMN proactive_daily_limit INTEGER NOT NULL DEFAULT 3",
                    "ALTER TABLE characters ADD COLUMN proactive_sent_today INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN proactive_sent_date TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE characters ADD COLUMN last_proactive_at INTEGER NOT NULL DEFAULT 0"
                )
                for (sql in alters4) execMigrationAlter(db, sql)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS schedules (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        character_id TEXT NOT NULL,
                        date_str TEXT NOT NULL,
                        start_hour INTEGER NOT NULL,
                        end_hour INTEGER NOT NULL,
                        activity TEXT NOT NULL,
                        availability TEXT NOT NULL DEFAULT 'FREE',
                        mood_hint TEXT NOT NULL DEFAULT ''
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_sched_char_date ON schedules(character_id, date_str)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_replies (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        character_id TEXT NOT NULL,
                        trigger_at INTEGER NOT NULL,
                        reason TEXT NOT NULL DEFAULT '',
                        created_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
            if (oldVersion < 5) {
                execMigrationAlter(db, "ALTER TABLE characters ADD COLUMN in_chat_list INTEGER NOT NULL DEFAULT 0")
                execMigrationAlter(db, "UPDATE characters SET in_chat_list = 1 WHERE last_msg_time > 0")
            }
            if (oldVersion < 6) {
                val alters6 = listOf(
                    "ALTER TABLE characters ADD COLUMN moments_enabled INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN moments_with_image INTEGER NOT NULL DEFAULT 1",
                    "ALTER TABLE characters ADD COLUMN moments_cooldown_min INTEGER NOT NULL DEFAULT 240",
                    "ALTER TABLE characters ADD COLUMN moments_daily_limit INTEGER NOT NULL DEFAULT 2",
                    "ALTER TABLE characters ADD COLUMN moments_sent_today INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE characters ADD COLUMN moments_sent_date TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE characters ADD COLUMN last_moment_at INTEGER NOT NULL DEFAULT 0"
                )
                for (sql in alters6) execMigrationAlter(db, sql)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS moments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        author_id TEXT NOT NULL,
                        author_name TEXT NOT NULL,
                        author_avatar TEXT,
                        text TEXT NOT NULL DEFAULT '',
                        image_path TEXT,
                        likes_json TEXT NOT NULL DEFAULT '[]',
                        created_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS moment_comments (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        moment_id INTEGER NOT NULL,
                        author_id TEXT NOT NULL,
                        author_name TEXT NOT NULL,
                        reply_to_name TEXT,
                        text TEXT NOT NULL,
                        created_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_mcomment_mid ON moment_comments(moment_id, id)")
            }
            if (oldVersion < 7) {
                execMigrationAlter(db, "ALTER TABLE providers ADD COLUMN models_json TEXT NOT NULL DEFAULT ''")
            }
            if (oldVersion < 8) {
                createSkillTables(db)
            }
            if (oldVersion < 9) {
                execMigrationAlter(db, "ALTER TABLE characters ADD COLUMN tts_auto_freq INTEGER NOT NULL DEFAULT 1")
            }
            if (oldVersion < 10) {
                createUsageTable(db)
            }
            db.setTransactionSuccessful()
        } catch (e: Exception) {
            com.aichat.local.util.AppLogger.e("AppDatabase", "DB upgrade v$oldVersion -> v$newVersion failed", e)
            throw e
        } finally {
            db.endTransaction()
        }
    }

    private fun createUsageTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS usage_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                kind TEXT NOT NULL,
                provider_name TEXT NOT NULL DEFAULT '',
                model TEXT NOT NULL DEFAULT '',
                character_id TEXT NOT NULL DEFAULT '',
                character_name TEXT NOT NULL DEFAULT '',
                prompt_tokens INTEGER NOT NULL DEFAULT 0,
                completion_tokens INTEGER NOT NULL DEFAULT 0,
                total_tokens INTEGER NOT NULL DEFAULT 0,
                chars_count INTEGER NOT NULL DEFAULT 0,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                success INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_usage_ts ON usage_logs(ts)")
    }

    @Synchronized
    fun insertUsageLog(r: UsageRecord) {
        writableDatabase.insert(
            "usage_logs",
            null,
            ContentValues().apply {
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
        )
    }

    @Synchronized
    fun queryUsageLogs(sinceMs: Long): List<UsageRecord> {
        val out = mutableListOf<UsageRecord>()
        val c = if (sinceMs > 0L) {
            readableDatabase.rawQuery("SELECT * FROM usage_logs WHERE ts >= ? ORDER BY ts ASC", arrayOf(sinceMs.toString()))
        } else {
            readableDatabase.rawQuery("SELECT * FROM usage_logs ORDER BY ts ASC", null)
        }
        c.use {
            while (it.moveToNext()) {
                out.add(
                    UsageRecord(
                        id = it.getLong(it.getColumnIndexOrThrow("id")),
                        ts = it.getLong(it.getColumnIndexOrThrow("ts")),
                        kind = it.getString(it.getColumnIndexOrThrow("kind")),
                        providerName = it.getString(it.getColumnIndexOrThrow("provider_name")),
                        model = it.getString(it.getColumnIndexOrThrow("model")),
                        characterId = it.getString(it.getColumnIndexOrThrow("character_id")),
                        characterName = it.getString(it.getColumnIndexOrThrow("character_name")),
                        promptTokens = it.getInt(it.getColumnIndexOrThrow("prompt_tokens")),
                        completionTokens = it.getInt(it.getColumnIndexOrThrow("completion_tokens")),
                        totalTokens = it.getInt(it.getColumnIndexOrThrow("total_tokens")),
                        charsCount = it.getInt(it.getColumnIndexOrThrow("chars_count")),
                        durationMs = it.getLong(it.getColumnIndexOrThrow("duration_ms")),
                        success = it.getInt(it.getColumnIndexOrThrow("success")) != 0
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun clearUsageLogs() {
        writableDatabase.delete("usage_logs", null, null)
    }

    private fun createSkillTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS skills (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                kind TEXT NOT NULL DEFAULT 'PROMPT',
                description TEXT NOT NULL DEFAULT '',
                triggers TEXT NOT NULL DEFAULT '',
                content TEXT NOT NULL DEFAULT '',
                http_method TEXT NOT NULL DEFAULT 'GET',
                http_url TEXT NOT NULL DEFAULT '',
                http_headers TEXT NOT NULL DEFAULT '',
                enabled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS reminders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                character_id TEXT NOT NULL DEFAULT '',
                character_name TEXT NOT NULL DEFAULT '',
                content TEXT NOT NULL,
                trigger_at INTEGER NOT NULL,
                done INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_reminder_due ON reminders(done, trigger_at)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS todos (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                content TEXT NOT NULL,
                done INTEGER NOT NULL DEFAULT 0,
                character_id TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    // ---------- Providers (delegated to ProviderDao) ----------

    @Synchronized fun getProviders(kind: String): List<ProviderConfig> = providerDao.getProviders(kind)
    @Synchronized fun getProvider(id: String): ProviderConfig? = providerDao.getProvider(id)
    @Synchronized fun getDefaultProvider(kind: String): ProviderConfig? = providerDao.getDefaultProvider(kind)
    @Synchronized fun resolveProviderSpec(spec: String, fallbackKind: String? = null): ProviderConfig? = providerDao.resolveProviderSpec(spec, fallbackKind)
    @Synchronized fun listSelectableModels(kind: String): List<Pair<String, String>> = providerDao.listSelectableModels(kind)
    @Synchronized fun formatProviderSpec(spec: String, fallbackLabel: String): String = providerDao.formatProviderSpec(spec, fallbackLabel)
    @Synchronized fun upsertProvider(p: ProviderConfig) = providerDao.upsertProvider(p)
    @Synchronized fun setDefaultProvider(kind: String, id: String) = providerDao.setDefaultProvider(kind, id)
    @Synchronized fun deleteProvider(id: String) = providerDao.deleteProvider(id)

    // ---------- Characters ----------

    @Synchronized
    fun getAllCharacters(): List<Character> {
        val out = mutableListOf<Character>()
        readableDatabase.query(
            "characters", null, null, null, null, null,
            "pinned DESC, last_msg_time DESC, name ASC"
        ).use { c ->
            while (c.moveToNext()) out.add(readCharacter(c))
        }
        return out
    }

    @Synchronized
    fun getChatListCharacters(): List<Character> {
        val out = mutableListOf<Character>()
        readableDatabase.query(
            "characters", null, "in_chat_list=1", null, null, null,
            "pinned DESC, last_msg_time DESC, name ASC"
        ).use { c ->
            while (c.moveToNext()) out.add(readCharacter(c))
        }
        return out
    }

    @Synchronized
    fun removeFromChatList(id: String) {
        val cv = ContentValues().apply {
            put("in_chat_list", 0)
            put("unread", 0)
        }
        writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        bump()
    }

    @Synchronized
    fun getCharacter(id: String): Character? {
        readableDatabase.query("characters", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (c.moveToFirst()) return readCharacter(c)
        }
        return null
    }

    @Synchronized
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
        writableDatabase.insertWithOnConflict("characters", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        bump()
    }

    @Synchronized
    fun deleteCharacter(id: String) {
        clearMessages(id)
        clearMemories(id)
        writableDatabase.delete("schedules", "character_id=?", arrayOf(id))
        writableDatabase.delete("pending_replies", "character_id=?", arrayOf(id))
        writableDatabase.execSQL(
            "DELETE FROM moment_comments WHERE author_id=? OR moment_id IN (SELECT id FROM moments WHERE author_id=?)",
            arrayOf(id, id)
        )
        writableDatabase.delete("moments", "author_id=?", arrayOf(id))
        writableDatabase.delete("characters", "id=?", arrayOf(id))
        bump()
    }

    /**
     * 清理历史已删除角色遗留的孤儿朋友圈与评论（保留用户自己 "me" 的动态）。
     */
    @Synchronized
    fun cleanupOrphanMoments() {
        writableDatabase.execSQL(
            "DELETE FROM moment_comments WHERE moment_id IN (SELECT id FROM moments WHERE author_id != 'me' AND author_id NOT IN (SELECT id FROM characters))"
        )
        writableDatabase.execSQL(
            "DELETE FROM moment_comments WHERE author_id != 'me' AND author_id NOT IN (SELECT id FROM characters)"
        )
        writableDatabase.execSQL(
            "DELETE FROM moments WHERE author_id != 'me' AND author_id NOT IN (SELECT id FROM characters)"
        )
        bump()
    }

    @Synchronized fun setPinned(id: String, v: Boolean) { updateCharCol(id, "pinned", if (v) 1 else 0) }
    @Synchronized fun setMuted(id: String, v: Boolean) { updateCharCol(id, "muted", if (v) 1 else 0) }
    @Synchronized fun setUnread(id: String, v: Int) { updateCharCol(id, "unread", v.coerceAtLeast(0)) }
    @Synchronized fun setDraft(id: String, v: String) {
        val cv = ContentValues().apply { put("draft", v) }
        writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        bump()
    }
    @Synchronized fun setTtsAutoVoiceConfig(id: String, mode: Int, freq: Int) {
        writableDatabase.update(
            "characters",
            ContentValues().apply {
                put("tts_auto_voice", mode.coerceIn(0, 2))
                put("tts_auto_freq", freq.coerceIn(0, 2))
            },
            "id=?",
            arrayOf(id)
        )
        bump()
    }
    @Synchronized fun setSplitConfig(id: String, splitBubbles: Int, splitRule: String, streamSegment: Int) {
        val cv = ContentValues().apply {
            put("split_bubbles", splitBubbles)
            put("split_rule", splitRule)
            put("stream_segment", streamSegment)
        }
        writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        bump()
    }
    @Synchronized fun setToolConfig(id: String, imageGenEnabled: Boolean, imageGenFreq: Int, webSearchEnabled: Boolean) {
        val cv = ContentValues().apply {
            put("image_gen_enabled", if (imageGenEnabled) 1 else 0)
            put("image_gen_freq", imageGenFreq.coerceIn(0, 2))
            put("web_search_enabled", if (webSearchEnabled) 1 else 0)
        }
        writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        bump()
    }
    @Synchronized fun setLastSummarizedMsgId(id: String, msgId: Long) {
        val cv = ContentValues().apply { put("last_summarized_msg_id", msgId) }
        writableDatabase.update("characters", cv, "id=?", arrayOf(id))
    }

    private fun updateCharCol(id: String, col: String, v: Int) {
        val cv = ContentValues().apply { put(col, v) }
        writableDatabase.update("characters", cv, "id=?", arrayOf(id))
        bump()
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

    // ---------- Messages ----------

    @Synchronized
    fun insertMessage(msg: ChatMsg, incrementUnread: Boolean): ChatMsg {
        val cv = ContentValues().apply {
            put("character_id", msg.characterId)
            put("from_bot", if (msg.fromBot) 1 else 0)
            put("kind", msg.kind)
            put("text", msg.text)
            put("media_path", msg.mediaPath)
            put("duration_sec", msg.durationSec)
            put("file_size", msg.fileSize)
            put("quote_text", msg.quoteText)
            put("timestamp", msg.timestamp)
        }
        val rowId = writableDatabase.insert("messages", null, cv)
        val preview = when (msg.kind) {
            MsgKind.IMAGE -> "[图片]"
            MsgKind.VOICE -> "[语音]"
            MsgKind.FILE -> "[文件] ${msg.text}"
            MsgKind.CALL -> "[语音通话]"
            MsgKind.MUSIC -> {
                val t = try { org.json.JSONObject(msg.text).optString("title", "音乐") } catch (_: Exception) { "音乐" }
                "[音乐] $t"
            }
            else -> msg.text.replace('\n', ' ')
        }
        if (incrementUnread) {
            writableDatabase.execSQL(
                "UPDATE characters SET in_chat_list=1, last_msg_preview=?, last_msg_time=?, unread=unread+1 WHERE id=?",
                arrayOf(preview, msg.timestamp, msg.characterId)
            )
        } else {
            writableDatabase.execSQL(
                "UPDATE characters SET in_chat_list=1, last_msg_preview=?, last_msg_time=? WHERE id=?",
                arrayOf(preview, msg.timestamp, msg.characterId)
            )
        }
        bump()
        return msg.copy(id = rowId)
    }

    @Synchronized
    fun getMessages(characterId: String, limit: Int = 300): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        readableDatabase.query(
            "messages", null, "character_id=?", arrayOf(characterId),
            null, null, "id DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        out.reverse()
        return out
    }

    @Synchronized
    fun getMessagesAfter(characterId: String, afterId: Long): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        readableDatabase.query(
            "messages", null, "character_id=? AND id>? AND kind IN (0, 2)",
            arrayOf(characterId, afterId.toString()), null, null, "id ASC"
        ).use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    @Synchronized
    fun searchMessages(keyword: String, characterId: String? = null): List<ChatMsg> {
        if (keyword.isBlank()) return emptyList()
        val out = mutableListOf<ChatMsg>()
        val like = "%$keyword%"
        val sel = if (characterId != null) "character_id=? AND text LIKE ?" else "text LIKE ?"
        val args = if (characterId != null) arrayOf(characterId, like) else arrayOf(like)
        readableDatabase.query("messages", null, sel, args, null, null, "id DESC", "150").use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    @Synchronized
    fun getMessagesByKind(kind: Int, characterId: String? = null, limit: Int = 200): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        val sel = if (characterId != null) "character_id=? AND kind=?" else "kind=?"
        val args = if (characterId != null) arrayOf(characterId, kind.toString()) else arrayOf(kind.toString())
        readableDatabase.query("messages", null, sel, args, null, null, "id DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    @Synchronized
    fun getMessagesWithLinks(characterId: String? = null, limit: Int = 200): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        val sel = if (characterId != null) {
            "character_id=? AND (text LIKE '%http://%' OR text LIKE '%https://%')"
        } else {
            "text LIKE '%http://%' OR text LIKE '%https://%'"
        }
        val args = if (characterId != null) arrayOf(characterId) else null
        readableDatabase.query("messages", null, sel, args, null, null, "id DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    @Synchronized
    fun getMessagesInRange(startMs: Long, endMs: Long, characterId: String? = null): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        val sel = if (characterId != null) {
            "character_id=? AND timestamp>=? AND timestamp<?"
        } else {
            "timestamp>=? AND timestamp<?"
        }
        val args = if (characterId != null) {
            arrayOf(characterId, startMs.toString(), endMs.toString())
        } else {
            arrayOf(startMs.toString(), endMs.toString())
        }
        readableDatabase.query("messages", null, sel, args, null, null, "id ASC", "300").use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    @Synchronized
    fun getAllMessageTimestamps(characterId: String? = null): List<Long> {
        val out = mutableListOf<Long>()
        val sel = if (characterId != null) "character_id=?" else null
        val args = if (characterId != null) arrayOf(characterId) else null
        readableDatabase.query("messages", arrayOf("timestamp"), sel, args, null, null, null).use { c ->
            while (c.moveToNext()) out.add(c.getLong(0))
        }
        return out
    }

    @Synchronized
    fun deleteMessage(msgId: Long, characterId: String) {
        writableDatabase.delete("messages", "id=?", arrayOf(msgId.toString()))
        refreshLastMsg(characterId)
        bump()
    }

    @Synchronized
    fun clearMessages(characterId: String) {
        getMessages(characterId, 5000).forEach { m ->
            m.mediaPath?.let { p -> try { File(p).delete() } catch (_: Exception) {} }
        }
        writableDatabase.delete("messages", "character_id=?", arrayOf(characterId))
        val cv = ContentValues().apply {
            put("last_msg_preview", "")
            put("last_msg_time", 0L)
            put("unread", 0)
            put("last_summarized_msg_id", 0L)
        }
        writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        bump()
    }

    private fun refreshLastMsg(characterId: String) {
        readableDatabase.query("messages", null, "character_id=?", arrayOf(characterId), null, null, "id DESC", "1").use { c ->
            val cv = ContentValues()
            if (c.moveToFirst()) {
                val m = readMsg(c)
                cv.put("last_msg_preview", when (m.kind) {
                    MsgKind.IMAGE -> "[图片]"
                    MsgKind.VOICE -> "[语音]"
                    MsgKind.FILE -> "[文件] ${m.text}"
                    MsgKind.CALL -> "[语音通话]"
                    MsgKind.MUSIC -> {
                        val t = try { org.json.JSONObject(m.text).optString("title", "音乐") } catch (_: Exception) { "音乐" }
                        "[音乐] $t"
                    }
                    else -> m.text.replace('\n', ' ')
                })
                cv.put("last_msg_time", m.timestamp)
            } else {
                cv.put("last_msg_preview", "")
                cv.put("last_msg_time", 0L)
            }
            writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        }
    }

    private fun readMsg(c: Cursor) = ChatMsg(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
        fromBot = c.getInt(c.getColumnIndexOrThrow("from_bot")) != 0,
        kind = c.getInt(c.getColumnIndexOrThrow("kind")),
        text = c.getString(c.getColumnIndexOrThrow("text")),
        mediaPath = c.getString(c.getColumnIndexOrThrow("media_path")),
        durationSec = c.getInt(c.getColumnIndexOrThrow("duration_sec")),
        fileSize = c.getLong(c.getColumnIndexOrThrow("file_size")),
        quoteText = c.getString(c.getColumnIndexOrThrow("quote_text")),
        timestamp = c.getLong(c.getColumnIndexOrThrow("timestamp"))
    )

    // ---------- Memories & Favorites (delegated to MemoryDao) ----------

    @Synchronized fun getMemories(characterId: String): List<MemoryItem> = memoryDao.getMemories(characterId)
    @Synchronized fun getMemoryCount(characterId: String): Int = memoryDao.getMemoryCount(characterId)
    @Synchronized fun insertMemory(m: MemoryItem): MemoryItem = memoryDao.insertMemory(m)
    @Synchronized fun updateMemory(m: MemoryItem) = memoryDao.updateMemory(m)
    @Synchronized fun markMemoriesRecalled(ids: List<Long>) = memoryDao.markMemoriesRecalled(ids)
    @Synchronized fun deleteMemory(id: Long) = memoryDao.deleteMemory(id)
    @Synchronized fun clearMemories(characterId: String) = memoryDao.clearMemories(characterId)
    @Synchronized fun addFavorite(characterId: String, characterName: String, msg: ChatMsg) = memoryDao.addFavorite(characterId, characterName, msg)
    @Synchronized fun getFavorites(): List<FavoriteItem> = memoryDao.getFavorites()
    @Synchronized fun deleteFavorite(id: Long) = memoryDao.deleteFavorite(id)

    // ---------- PAD / Life Helpers ----------

    @Synchronized
    fun updatePadState(characterId: String, p: Float, a: Float, d: Float, updatedAt: Long = System.currentTimeMillis()) {
        val cv = ContentValues().apply {
            put("pad_p", p.coerceIn(-1f, 1f))
            put("pad_a", a.coerceIn(-1f, 1f))
            put("pad_d", d.coerceIn(-1f, 1f))
            put("pad_updated_at", updatedAt)
        }
        writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        bump()
    }

    @Synchronized
    fun recordProactiveSent(characterId: String, dateStr: String, nowMs: Long = System.currentTimeMillis()) {
        val ch = getCharacter(characterId) ?: return
        val nextCnt = if (ch.proactiveSentDate == dateStr) ch.proactiveSentToday + 1 else 1
        val cv = ContentValues().apply {
            put("proactive_sent_today", nextCnt)
            put("proactive_sent_date", dateStr)
            put("last_proactive_at", nowMs)
        }
        writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        bump()
    }

    // ---------- Schedules ----------

    @Synchronized
    fun getSchedules(characterId: String, dateStr: String): List<ScheduleSlot> {
        val out = mutableListOf<ScheduleSlot>()
        readableDatabase.query(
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

    @Synchronized
    fun replaceSchedules(characterId: String, dateStr: String, slots: List<ScheduleSlot>) {
        writableDatabase.delete("schedules", "character_id=? AND date_str=?", arrayOf(characterId, dateStr))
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
            writableDatabase.insert("schedules", null, cv)
        }
        bump()
    }

    // ---------- Pending Delayed Replies ----------

    data class PendingReply(val id: Long, val characterId: String, val triggerAt: Long, val reason: String)

    @Synchronized
    fun enqueuePendingReply(characterId: String, triggerAt: Long, reason: String) {
        // 每个角色保留一条待回复任务（合并多次未回复消息，睡醒/忙完统一回复）
        writableDatabase.delete("pending_replies", "character_id=?", arrayOf(characterId))
        val cv = ContentValues().apply {
            put("character_id", characterId)
            put("trigger_at", triggerAt)
            put("reason", reason)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("pending_replies", null, cv)
    }

    @Synchronized
    fun getDuePendingReplies(nowMs: Long = System.currentTimeMillis()): List<PendingReply> {
        val out = mutableListOf<PendingReply>()
        readableDatabase.query("pending_replies", null, "trigger_at<=?", arrayOf(nowMs.toString()), null, null, "trigger_at ASC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    PendingReply(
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

    @Synchronized
    fun clearPendingReply(characterId: String) {
        writableDatabase.delete("pending_replies", "character_id=?", arrayOf(characterId))
    }

    // ---------- Moments (delegated to MomentsDao) ----------

    @Synchronized fun recordMomentSent(characterId: String, dateStr: String, nowMs: Long = System.currentTimeMillis()) = momentsDao.recordMomentSent(characterId, dateStr, nowMs)
    @Synchronized fun insertMoment(post: MomentPost): MomentPost = momentsDao.insertMoment(post)
    @Synchronized fun getMoments(limit: Int = 100): List<MomentPost> = momentsDao.getMoments(limit)
    @Synchronized fun getMoment(id: Long): MomentPost? = momentsDao.getMoment(id)
    @Synchronized fun toggleMomentLike(momentId: Long, likerName: String): Boolean = momentsDao.toggleMomentLike(momentId, likerName)
    @Synchronized fun addMomentLike(momentId: Long, likerName: String) = momentsDao.addMomentLike(momentId, likerName)
    @Synchronized fun deleteMoment(momentId: Long) = momentsDao.deleteMoment(momentId)
    @Synchronized fun insertMomentComment(comment: MomentComment): MomentComment = momentsDao.insertMomentComment(comment)
    @Synchronized fun getMomentsByAuthor(authorId: String, limit: Int = 200): List<MomentPost> = momentsDao.getMomentsByAuthor(authorId, limit)
    @Synchronized fun updateMoment(id: Long, text: String, imagePath: String?) = momentsDao.updateMoment(id, text, imagePath)
    @Synchronized fun getMomentComments(momentId: Long): List<MomentComment> = momentsDao.getMomentComments(momentId)

    // ---------- Skills / Reminders / Todos (delegated to SkillsDao) ----------

    @Synchronized fun getSkills(): List<SkillItem> = skillsDao.getSkills()
    @Synchronized fun getSkill(id: String): SkillItem? = skillsDao.getSkill(id)
    @Synchronized fun upsertSkill(s: SkillItem) = skillsDao.upsertSkill(s)
    @Synchronized fun setSkillEnabled(id: String, enabled: Boolean) = skillsDao.setSkillEnabled(id, enabled)
    @Synchronized fun deleteSkill(id: String) = skillsDao.deleteSkill(id)
    @Synchronized fun insertReminder(r: ReminderItem): ReminderItem = skillsDao.insertReminder(r)
    @Synchronized fun getReminders(): List<ReminderItem> = skillsDao.getReminders()
    @Synchronized fun getDueReminders(nowMs: Long = System.currentTimeMillis()): List<ReminderItem> = skillsDao.getDueReminders(nowMs)
    @Synchronized fun markReminderDone(id: Long, done: Boolean = true) = skillsDao.markReminderDone(id, done)
    @Synchronized fun deleteReminder(id: Long) = skillsDao.deleteReminder(id)
    @Synchronized fun insertTodo(t: TodoItem): TodoItem = skillsDao.insertTodo(t)
    @Synchronized fun getTodos(): List<TodoItem> = skillsDao.getTodos()
    @Synchronized fun toggleTodo(id: Long, done: Boolean) = skillsDao.toggleTodo(id, done)
    @Synchronized fun deleteTodo(id: Long) = skillsDao.deleteTodo(id)

    companion object {
        @Volatile private var inst: AppDatabase? = null
        fun get(ctx: Context): AppDatabase = inst ?: synchronized(this) {
            inst ?: AppDatabase(ctx.applicationContext).also { inst = it }
        }

        fun floatArrayToBytes(arr: FloatArray?): ByteArray? {
            if (arr == null || arr.isEmpty()) return null
            val bb = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (v in arr) bb.putFloat(v)
            return bb.array()
        }

        fun bytesToFloatArray(bytes: ByteArray?): FloatArray? {
            if (bytes == null || bytes.size < 4 || bytes.size % 4 != 0) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(bytes.size / 4)
            for (i in out.indices) out[i] = bb.float
            return out
        }
    }
}
