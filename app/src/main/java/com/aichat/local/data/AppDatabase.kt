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
import org.json.JSONArray
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AppDatabase private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "local_ai_chat.db", null, 10) {

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version

    fun bump() {
        _version.value = System.nanoTime()
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try {
            db.enableWriteAheadLogging()
        } catch (_: Exception) {}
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

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            val alters = listOf(
                "ALTER TABLE characters ADD COLUMN reply_rules TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE characters ADD COLUMN example_dialogue TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE characters ADD COLUMN split_bubbles INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE characters ADD COLUMN split_rule TEXT NOT NULL DEFAULT ''",
                "ALTER TABLE characters ADD COLUMN stream_segment INTEGER NOT NULL DEFAULT 0"
            )
            for (sql in alters) {
                try { db.execSQL(sql) } catch (_: Exception) {}
            }
        }
        if (oldVersion < 3) {
            val alters3 = listOf(
                "ALTER TABLE characters ADD COLUMN image_gen_enabled INTEGER NOT NULL DEFAULT 0",
                "ALTER TABLE characters ADD COLUMN image_gen_freq INTEGER NOT NULL DEFAULT 1",
                "ALTER TABLE characters ADD COLUMN web_search_enabled INTEGER NOT NULL DEFAULT 0"
            )
            for (sql in alters3) {
                try { db.execSQL(sql) } catch (_: Exception) {}
            }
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
            for (sql in alters4) {
                try { db.execSQL(sql) } catch (_: Exception) {}
            }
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
            try {
                db.execSQL("ALTER TABLE characters ADD COLUMN in_chat_list INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE characters SET in_chat_list = 1 WHERE last_msg_time > 0")
            } catch (_: Exception) {}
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
            for (sql in alters6) {
                try { db.execSQL(sql) } catch (_: Exception) {}
            }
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
            try {
                db.execSQL("ALTER TABLE providers ADD COLUMN models_json TEXT NOT NULL DEFAULT ''")
            } catch (_: Exception) {}
        }
        if (oldVersion < 8) {
            createSkillTables(db)
        }
        if (oldVersion < 9) {
            try {
                db.execSQL("ALTER TABLE characters ADD COLUMN tts_auto_freq INTEGER NOT NULL DEFAULT 1")
            } catch (_: Exception) {}
        }
        if (oldVersion < 10) {
            createUsageTable(db)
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

    // ---------- Providers ----------

    @Synchronized
    fun getProviders(kind: String): List<ProviderConfig> {
        val out = mutableListOf<ProviderConfig>()
        readableDatabase.query("providers", null, "kind=?", arrayOf(kind), null, null, "is_default DESC, name ASC").use { c ->
            while (c.moveToNext()) out.add(readProvider(c))
        }
        return out
    }

    @Synchronized
    fun getProvider(id: String): ProviderConfig? {
        if (id.isBlank()) return null
        readableDatabase.query("providers", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (c.moveToFirst()) return readProvider(c)
        }
        return null
    }

    @Synchronized
    fun getDefaultProvider(kind: String): ProviderConfig? {
        val list = getProviders(kind)
        return (list.firstOrNull { it.isDefault } ?: list.firstOrNull())?.withModel(null)
    }

    /**
     * 解析组合选择标识 "providerId::modelId" 或旧版 "providerId"，并绑定该模型的独立参数。
     */
    @Synchronized
    fun resolveProviderSpec(spec: String, fallbackKind: String? = null): ProviderConfig? {
        if (spec.isNotBlank()) {
            val (pid, mid) = ProviderConfig.splitSpec(spec)
            getProvider(pid)?.let { return it.withModel(mid) }
        }
        return if (fallbackKind != null) getDefaultProvider(fallbackKind) else null
    }

    /**
     * 展开某类别下所有「供应商 (模型)」可选项，返回 List<Pair<spec, "供应商名 (模型ID)">>。
     */
    @Synchronized
    fun listSelectableModels(kind: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (p in getProviders(kind)) {
            val models = p.parsedModels()
            if (models.isEmpty()) {
                out.add(p.id to "${p.name} (${p.model.ifBlank { "未命名" }})")
            } else {
                for (m in models) {
                    out.add(ProviderConfig.makeSpec(p.id, m.id) to "${p.name} (${m.id})")
                }
            }
        }
        return out
    }

    /**
     * 将组合选择标识格式化为「供应商 (模型)」展示文案。
     */
    @Synchronized
    fun formatProviderSpec(spec: String, fallbackLabel: String): String {
        if (spec.isBlank()) return fallbackLabel
        val p = resolveProviderSpec(spec) ?: return fallbackLabel
        return "${p.name} (${p.model})"
    }

    @Synchronized
    fun upsertProvider(p: ProviderConfig) {
        val existing = getProviders(p.kind)
        val shouldDefault = p.isDefault || existing.isEmpty() || (existing.size == 1 && existing[0].id == p.id)
        if (shouldDefault) {
            writableDatabase.execSQL("UPDATE providers SET is_default=0 WHERE kind=?", arrayOf(p.kind))
        }
        val cv = ContentValues().apply {
            put("id", p.id)
            put("kind", p.kind)
            put("name", p.name)
            put("preset_key", p.presetKey)
            put("protocol", p.protocol)
            put("base_url", p.baseUrl)
            put("api_key", p.apiKey)
            put("model", p.model)
            put("default_voice", p.defaultVoice)
            put("temperature", p.temperature)
            put("max_tokens", p.maxTokens)
            put("support_vision", if (p.supportVision) 1 else 0)
            put("is_default", if (shouldDefault) 1 else 0)
            put("models_json", p.modelsJson)
        }
        writableDatabase.insertWithOnConflict("providers", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        bump()
    }

    @Synchronized
    fun setDefaultProvider(kind: String, id: String) {
        writableDatabase.execSQL("UPDATE providers SET is_default=0 WHERE kind=?", arrayOf(kind))
        writableDatabase.execSQL("UPDATE providers SET is_default=1 WHERE id=?", arrayOf(id))
        bump()
    }

    @Synchronized
    fun deleteProvider(id: String) {
        writableDatabase.delete("providers", "id=?", arrayOf(id))
        bump()
    }

    private fun readProvider(c: Cursor) = ProviderConfig(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        kind = c.getString(c.getColumnIndexOrThrow("kind")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        presetKey = c.getString(c.getColumnIndexOrThrow("preset_key")),
        protocol = c.getString(c.getColumnIndexOrThrow("protocol")),
        baseUrl = c.getString(c.getColumnIndexOrThrow("base_url")),
        apiKey = c.getString(c.getColumnIndexOrThrow("api_key")),
        model = c.getString(c.getColumnIndexOrThrow("model")),
        defaultVoice = c.getString(c.getColumnIndexOrThrow("default_voice")),
        temperature = c.getFloat(c.getColumnIndexOrThrow("temperature")),
        maxTokens = c.getInt(c.getColumnIndexOrThrow("max_tokens")),
        supportVision = c.getInt(c.getColumnIndexOrThrow("support_vision")) != 0,
        isDefault = c.getInt(c.getColumnIndexOrThrow("is_default")) != 0,
        modelsJson = c.getColumnIndex("models_json").let { if (it >= 0) c.getString(it) ?: "" else "" }
    )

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

    // ---------- Memories ----------

    @Synchronized
    fun getMemories(characterId: String): List<MemoryItem> {
        val out = mutableListOf<MemoryItem>()
        readableDatabase.query(
            "memories", null, "character_id=?", arrayOf(characterId),
            null, null, "pinned DESC, importance DESC, updated_at DESC"
        ).use { c ->
            while (c.moveToNext()) out.add(readMemory(c))
        }
        return out
    }

    @Synchronized
    fun getMemoryCount(characterId: String): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM memories WHERE character_id=?", arrayOf(characterId)).use { c ->
            if (c.moveToFirst()) return c.getInt(0)
        }
        return 0
    }

    @Synchronized
    fun insertMemory(m: MemoryItem): MemoryItem {
        val cv = memoryToCv(m)
        val id = writableDatabase.insert("memories", null, cv)
        bump()
        return m.copy(id = id)
    }

    @Synchronized
    fun updateMemory(m: MemoryItem) {
        writableDatabase.update("memories", memoryToCv(m), "id=?", arrayOf(m.id.toString()))
        bump()
    }

    @Synchronized
    fun markMemoriesRecalled(ids: List<Long>) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        for (id in ids) {
            writableDatabase.execSQL(
                "UPDATE memories SET last_recalled_at=?, recall_count=recall_count+1 WHERE id=?",
                arrayOf(now, id)
            )
        }
    }

    @Synchronized
    fun deleteMemory(id: Long) {
        writableDatabase.delete("memories", "id=?", arrayOf(id.toString()))
        bump()
    }

    @Synchronized
    fun clearMemories(characterId: String) {
        writableDatabase.delete("memories", "character_id=?", arrayOf(characterId))
        bump()
    }

    // ---------- Favorites ----------

    @Synchronized
    fun addFavorite(characterId: String, characterName: String, msg: ChatMsg) {
        val sender = if (msg.fromBot) characterName else Prefs.myName()
        val cv = ContentValues().apply {
            put("character_id", characterId)
            put("character_name", characterName)
            put("sender_name", sender)
            put("kind", msg.kind)
            put("text", msg.text)
            put("media_path", msg.mediaPath)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insert("favorites", null, cv)
        bump()
    }

    @Synchronized
    fun getFavorites(): List<FavoriteItem> {
        val out = mutableListOf<FavoriteItem>()
        readableDatabase.query("favorites", null, null, null, null, null, "id DESC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    FavoriteItem(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
                        characterName = c.getString(c.getColumnIndexOrThrow("character_name")),
                        senderName = c.getString(c.getColumnIndexOrThrow("sender_name")),
                        kind = c.getInt(c.getColumnIndexOrThrow("kind")),
                        text = c.getString(c.getColumnIndexOrThrow("text")),
                        mediaPath = c.getString(c.getColumnIndexOrThrow("media_path")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun deleteFavorite(id: Long) {
        writableDatabase.delete("favorites", "id=?", arrayOf(id.toString()))
        bump()
    }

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

    // ---------- Moments (朋友圈) ----------

    @Synchronized
    fun recordMomentSent(characterId: String, dateStr: String, nowMs: Long = System.currentTimeMillis()) {
        val ch = getCharacter(characterId) ?: return
        val nextCnt = if (ch.momentsSentDate == dateStr) ch.momentsSentToday + 1 else 1
        val cv = ContentValues().apply {
            put("moments_sent_today", nextCnt)
            put("moments_sent_date", dateStr)
            put("last_moment_at", nowMs)
        }
        writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        bump()
    }

    @Synchronized
    fun insertMoment(post: MomentPost): MomentPost {
        val likesArr = JSONArray().apply { post.likes.forEach { put(it) } }
        val cv = ContentValues().apply {
            put("author_id", post.authorId)
            put("author_name", post.authorName)
            put("author_avatar", post.authorAvatar)
            put("text", post.text)
            put("image_path", post.imagePath)
            put("likes_json", likesArr.toString())
            put("created_at", post.createdAt)
        }
        val id = writableDatabase.insert("moments", null, cv)
        bump()
        return post.copy(id = id)
    }

    @Synchronized
    fun getMoments(limit: Int = 100): List<MomentPost> {
        val out = mutableListOf<MomentPost>()
        readableDatabase.query("moments", null, null, null, null, null, "id DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out.add(readMoment(c))
        }
        return out
    }

    @Synchronized
    fun getMoment(id: Long): MomentPost? {
        readableDatabase.query("moments", null, "id=?", arrayOf(id.toString()), null, null, null).use { c ->
            if (c.moveToFirst()) return readMoment(c)
        }
        return null
    }

    @Synchronized
    fun toggleMomentLike(momentId: Long, likerName: String): Boolean {
        val m = getMoment(momentId) ?: return false
        val list = m.likes.toMutableList()
        val added = if (list.contains(likerName)) {
            list.remove(likerName)
            false
        } else {
            list.add(likerName)
            true
        }
        val arr = JSONArray().apply { list.forEach { put(it) } }
        val cv = ContentValues().apply { put("likes_json", arr.toString()) }
        writableDatabase.update("moments", cv, "id=?", arrayOf(momentId.toString()))
        bump()
        return added
    }

    @Synchronized
    fun addMomentLike(momentId: Long, likerName: String) {
        val m = getMoment(momentId) ?: return
        if (m.likes.contains(likerName)) return
        val arr = JSONArray().apply {
            m.likes.forEach { put(it) }
            put(likerName)
        }
        val cv = ContentValues().apply { put("likes_json", arr.toString()) }
        writableDatabase.update("moments", cv, "id=?", arrayOf(momentId.toString()))
        bump()
    }

    @Synchronized
    fun deleteMoment(momentId: Long) {
        writableDatabase.delete("moment_comments", "moment_id=?", arrayOf(momentId.toString()))
        writableDatabase.delete("moments", "id=?", arrayOf(momentId.toString()))
        bump()
    }

    @Synchronized
    fun insertMomentComment(comment: MomentComment): MomentComment {
        val cv = ContentValues().apply {
            put("moment_id", comment.momentId)
            put("author_id", comment.authorId)
            put("author_name", comment.authorName)
            put("reply_to_name", comment.replyToName)
            put("text", comment.text)
            put("created_at", comment.createdAt)
        }
        val id = writableDatabase.insert("moment_comments", null, cv)
        bump()
        return comment.copy(id = id)
    }

    @Synchronized
    fun getMomentsByAuthor(authorId: String, limit: Int = 200): List<MomentPost> {
        val out = mutableListOf<MomentPost>()
        readableDatabase.query("moments", null, "author_id=?", arrayOf(authorId), null, null, "created_at DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out.add(readMoment(c))
        }
        return out
    }

    @Synchronized
    fun updateMoment(id: Long, text: String, imagePath: String?) {
        val cv = ContentValues().apply {
            put("text", text)
            put("image_path", imagePath)
        }
        writableDatabase.update("moments", cv, "id=?", arrayOf(id.toString()))
        bump()
    }

    @Synchronized
    fun getMomentComments(momentId: Long): List<MomentComment> {
        val out = mutableListOf<MomentComment>()
        readableDatabase.query("moment_comments", null, "moment_id=?", arrayOf(momentId.toString()), null, null, "id ASC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    MomentComment(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        momentId = c.getLong(c.getColumnIndexOrThrow("moment_id")),
                        authorId = c.getString(c.getColumnIndexOrThrow("author_id")),
                        authorName = c.getString(c.getColumnIndexOrThrow("author_name")),
                        replyToName = c.getString(c.getColumnIndexOrThrow("reply_to_name")),
                        text = c.getString(c.getColumnIndexOrThrow("text")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    private fun readMoment(c: Cursor): MomentPost {
        val likes = mutableListOf<String>()
        try {
            val arr = JSONArray(c.getString(c.getColumnIndexOrThrow("likes_json")))
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) likes.add(s)
            }
        } catch (_: Exception) {}
        return MomentPost(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            authorId = c.getString(c.getColumnIndexOrThrow("author_id")),
            authorName = c.getString(c.getColumnIndexOrThrow("author_name")),
            authorAvatar = c.getString(c.getColumnIndexOrThrow("author_avatar")),
            text = c.getString(c.getColumnIndexOrThrow("text")),
            imagePath = c.getString(c.getColumnIndexOrThrow("image_path")),
            likes = likes,
            createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
        )
    }

    // ---------- Skills / Reminders / Todos ----------

    @Synchronized
    fun getSkills(): List<SkillItem> {
        val out = mutableListOf<SkillItem>()
        readableDatabase.query("skills", null, null, null, null, null, "created_at DESC").use { c ->
            while (c.moveToNext()) out.add(readSkill(c))
        }
        return out
    }

    @Synchronized
    fun getSkill(id: String): SkillItem? {
        readableDatabase.query("skills", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (c.moveToFirst()) return readSkill(c)
        }
        return null
    }

    @Synchronized
    fun upsertSkill(s: SkillItem) {
        val cv = ContentValues().apply {
            put("id", s.id)
            put("name", s.name)
            put("kind", s.kind)
            put("description", s.description)
            put("triggers", s.triggers)
            put("content", s.content)
            put("http_method", s.httpMethod)
            put("http_url", s.httpUrl)
            put("http_headers", s.httpHeaders)
            put("enabled", if (s.enabled) 1 else 0)
            put("created_at", s.createdAt)
        }
        writableDatabase.insertWithOnConflict("skills", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        bump()
    }

    @Synchronized
    fun setSkillEnabled(id: String, enabled: Boolean) {
        val cv = ContentValues().apply { put("enabled", if (enabled) 1 else 0) }
        writableDatabase.update("skills", cv, "id=?", arrayOf(id))
        bump()
    }

    @Synchronized
    fun deleteSkill(id: String) {
        writableDatabase.delete("skills", "id=?", arrayOf(id))
        bump()
    }

    private fun readSkill(c: Cursor) = SkillItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        kind = c.getString(c.getColumnIndexOrThrow("kind")),
        description = c.getString(c.getColumnIndexOrThrow("description")),
        triggers = c.getString(c.getColumnIndexOrThrow("triggers")),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        httpMethod = c.getString(c.getColumnIndexOrThrow("http_method")),
        httpUrl = c.getString(c.getColumnIndexOrThrow("http_url")),
        httpHeaders = c.getString(c.getColumnIndexOrThrow("http_headers")),
        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) != 0,
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
    )

    @Synchronized
    fun insertReminder(r: ReminderItem): ReminderItem {
        val cv = ContentValues().apply {
            put("character_id", r.characterId)
            put("character_name", r.characterName)
            put("content", r.content)
            put("trigger_at", r.triggerAt)
            put("done", if (r.done) 1 else 0)
            put("created_at", r.createdAt)
        }
        val id = writableDatabase.insert("reminders", null, cv)
        bump()
        return r.copy(id = id)
    }

    @Synchronized
    fun getReminders(): List<ReminderItem> {
        val out = mutableListOf<ReminderItem>()
        readableDatabase.query("reminders", null, null, null, null, null, "done ASC, trigger_at ASC").use { c ->
            while (c.moveToNext()) out.add(readReminder(c))
        }
        return out
    }

    @Synchronized
    fun getDueReminders(nowMs: Long = System.currentTimeMillis()): List<ReminderItem> {
        val out = mutableListOf<ReminderItem>()
        readableDatabase.query("reminders", null, "done=0 AND trigger_at<=?", arrayOf(nowMs.toString()), null, null, "trigger_at ASC").use { c ->
            while (c.moveToNext()) out.add(readReminder(c))
        }
        return out
    }

    @Synchronized
    fun markReminderDone(id: Long, done: Boolean = true) {
        val cv = ContentValues().apply { put("done", if (done) 1 else 0) }
        writableDatabase.update("reminders", cv, "id=?", arrayOf(id.toString()))
        bump()
    }

    @Synchronized
    fun deleteReminder(id: Long) {
        writableDatabase.delete("reminders", "id=?", arrayOf(id.toString()))
        bump()
    }

    private fun readReminder(c: Cursor) = ReminderItem(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
        characterName = c.getString(c.getColumnIndexOrThrow("character_name")),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        triggerAt = c.getLong(c.getColumnIndexOrThrow("trigger_at")),
        done = c.getInt(c.getColumnIndexOrThrow("done")) != 0,
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
    )

    @Synchronized
    fun insertTodo(t: TodoItem): TodoItem {
        val cv = ContentValues().apply {
            put("content", t.content)
            put("done", if (t.done) 1 else 0)
            put("character_id", t.characterId)
            put("created_at", t.createdAt)
        }
        val id = writableDatabase.insert("todos", null, cv)
        bump()
        return t.copy(id = id)
    }

    @Synchronized
    fun getTodos(): List<TodoItem> {
        val out = mutableListOf<TodoItem>()
        readableDatabase.query("todos", null, null, null, null, null, "done ASC, id DESC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    TodoItem(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        content = c.getString(c.getColumnIndexOrThrow("content")),
                        done = c.getInt(c.getColumnIndexOrThrow("done")) != 0,
                        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    @Synchronized
    fun toggleTodo(id: Long, done: Boolean) {
        val cv = ContentValues().apply { put("done", if (done) 1 else 0) }
        writableDatabase.update("todos", cv, "id=?", arrayOf(id.toString()))
        bump()
    }

    @Synchronized
    fun deleteTodo(id: Long) {
        writableDatabase.delete("todos", "id=?", arrayOf(id.toString()))
        bump()
    }

    private fun memoryToCv(m: MemoryItem) = ContentValues().apply {
        put("character_id", m.characterId)
        put("content", m.content)
        put("keywords", m.keywords)
        put("category", m.category)
        put("importance", m.importance.coerceIn(1, 10))
        put("pinned", if (m.pinned) 1 else 0)
        put("embedding", floatArrayToBytes(m.embedding))
        put("created_at", m.createdAt)
        put("updated_at", m.updatedAt)
        put("last_recalled_at", m.lastRecalledAt)
        put("recall_count", m.recallCount)
    }

    private fun readMemory(c: Cursor) = MemoryItem(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        keywords = c.getString(c.getColumnIndexOrThrow("keywords")),
        category = c.getString(c.getColumnIndexOrThrow("category")),
        importance = c.getInt(c.getColumnIndexOrThrow("importance")),
        pinned = c.getInt(c.getColumnIndexOrThrow("pinned")) != 0,
        embedding = bytesToFloatArray(c.getBlob(c.getColumnIndexOrThrow("embedding"))),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
        lastRecalledAt = c.getLong(c.getColumnIndexOrThrow("last_recalled_at")),
        recallCount = c.getInt(c.getColumnIndexOrThrow("recall_count"))
    )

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
