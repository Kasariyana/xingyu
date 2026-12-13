package com.aichat.local.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.aichat.local.data.dao.CharacterDao
import com.aichat.local.data.dao.MemoryDao
import com.aichat.local.data.dao.MessageDao
import com.aichat.local.data.dao.MomentsDao
import com.aichat.local.data.dao.ProviderDao
import com.aichat.local.data.dao.ScheduleDao
import com.aichat.local.data.dao.SkillsDao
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

    private val providerDao = ProviderDao(this)
    private val characterDao = CharacterDao(this)
    private val messageDao = MessageDao(this)
    private val memoryDao = MemoryDao(this)
    private val scheduleDao = ScheduleDao(this)
    private val momentsDao = MomentsDao(this)
    private val skillsDao = SkillsDao(this)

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

    @Synchronized fun insertUsageLog(r: UsageRecord) = scheduleDao.insertUsageLog(r)
    @Synchronized fun queryUsageLogs(sinceMs: Long): List<UsageRecord> = scheduleDao.queryUsageLogs(sinceMs)
    @Synchronized fun clearUsageLogs() = scheduleDao.clearUsageLogs()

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

    // ---------- Characters (delegated to CharacterDao) ----------

    @Synchronized fun getAllCharacters(): List<Character> = characterDao.getAllCharacters()
    @Synchronized fun getChatListCharacters(): List<Character> = characterDao.getChatListCharacters()
    @Synchronized fun removeFromChatList(id: String) = characterDao.removeFromChatList(id)
    @Synchronized fun getCharacter(id: String): Character? = characterDao.getCharacter(id)
    @Synchronized fun upsertCharacter(ch: Character) = characterDao.upsertCharacter(ch)
    @Synchronized fun deleteCharacter(id: String) = characterDao.deleteCharacter(id)
    @Synchronized fun cleanupOrphanMoments() = characterDao.cleanupOrphanMoments()
    @Synchronized fun setPinned(id: String, v: Boolean) = characterDao.setPinned(id, v)
    @Synchronized fun setMuted(id: String, v: Boolean) = characterDao.setMuted(id, v)
    @Synchronized fun setUnread(id: String, v: Int) = characterDao.setUnread(id, v)
    @Synchronized fun setDraft(id: String, v: String) = characterDao.setDraft(id, v)
    @Synchronized fun setTtsAutoVoiceConfig(id: String, mode: Int, freq: Int) = characterDao.setTtsAutoVoiceConfig(id, mode, freq)
    @Synchronized fun setSplitConfig(id: String, splitBubbles: Int, splitRule: String, streamSegment: Int) = characterDao.setSplitConfig(id, splitBubbles, splitRule, streamSegment)
    @Synchronized fun setToolConfig(id: String, imageGenEnabled: Boolean, imageGenFreq: Int, webSearchEnabled: Boolean) = characterDao.setToolConfig(id, imageGenEnabled, imageGenFreq, webSearchEnabled)
    @Synchronized fun setLastSummarizedMsgId(id: String, msgId: Long) = characterDao.setLastSummarizedMsgId(id, msgId)
    @Synchronized fun updatePadState(characterId: String, p: Float, a: Float, d: Float, updatedAt: Long = System.currentTimeMillis()) = characterDao.updatePadState(characterId, p, a, d, updatedAt)
    @Synchronized fun recordProactiveSent(characterId: String, dateStr: String, nowMs: Long = System.currentTimeMillis()) = characterDao.recordProactiveSent(characterId, dateStr, nowMs)

    // ---------- Messages (delegated to MessageDao) ----------

    @Synchronized fun insertMessage(msg: ChatMsg, incrementUnread: Boolean): ChatMsg = messageDao.insertMessage(msg, incrementUnread)
    @Synchronized fun getMessages(characterId: String, limit: Int = 300): List<ChatMsg> = messageDao.getMessages(characterId, limit)
    @Synchronized fun getMessagesAfter(characterId: String, afterId: Long): List<ChatMsg> = messageDao.getMessagesAfter(characterId, afterId)
    @Synchronized fun searchMessages(keyword: String, characterId: String? = null): List<ChatMsg> = messageDao.searchMessages(keyword, characterId)
    @Synchronized fun getMessagesByKind(kind: Int, characterId: String? = null, limit: Int = 200): List<ChatMsg> = messageDao.getMessagesByKind(kind, characterId, limit)
    @Synchronized fun getMessagesWithLinks(characterId: String? = null, limit: Int = 200): List<ChatMsg> = messageDao.getMessagesWithLinks(characterId, limit)
    @Synchronized fun getMessagesInRange(startMs: Long, endMs: Long, characterId: String? = null): List<ChatMsg> = messageDao.getMessagesInRange(startMs, endMs, characterId)
    @Synchronized fun getAllMessageTimestamps(characterId: String? = null): List<Long> = messageDao.getAllMessageTimestamps(characterId)
    @Synchronized fun deleteMessage(msgId: Long, characterId: String) = messageDao.deleteMessage(msgId, characterId)
    @Synchronized fun clearMessages(characterId: String) = messageDao.clearMessages(characterId)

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

    // ---------- Schedules & Pending Replies (delegated to ScheduleDao) ----------

    data class PendingReply(val id: Long, val characterId: String, val triggerAt: Long, val reason: String)

    @Synchronized fun getSchedules(characterId: String, dateStr: String): List<ScheduleSlot> = scheduleDao.getSchedules(characterId, dateStr)
    @Synchronized fun replaceSchedules(characterId: String, dateStr: String, slots: List<ScheduleSlot>) = scheduleDao.replaceSchedules(characterId, dateStr, slots)
    @Synchronized fun enqueuePendingReply(characterId: String, triggerAt: Long, reason: String) = scheduleDao.enqueuePendingReply(characterId, triggerAt, reason)
    @Synchronized fun getDuePendingReplies(nowMs: Long = System.currentTimeMillis()): List<PendingReply> = scheduleDao.getDuePendingReplies(nowMs)
    @Synchronized fun clearPendingReply(characterId: String) = scheduleDao.clearPendingReply(characterId)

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
