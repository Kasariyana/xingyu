package com.aichat.local.data

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate

object Prefs {
    private lateinit var sp: SharedPreferences

    val DEFAULT_SUMMARY_PROMPT = """
# 任务
以第一人称、符合你自身角色设定的语气，回顾下面这一整段私聊对话，产出你本人的阶段性主观回忆（参考 LivingMemory 架构）。

# 消息格式
`[用户昵称 | 时间]` 是对方，`[Bot: 你的名字 | 时间]` 是你自己。

# 核心规则
1. 【整批浓缩为 1 条记忆】：将下面所有轮次的对话整体浓缩为 **1 个 JSON 对象**，严禁把每一句话拆成多条记忆！
2. 【相对时间转绝对日期】：对话中出现的“今天、明天、昨天、下周、上个月”等相对时间，必须按该条消息的发送时间转换为具体日期（如“明天(2026-12-10)”），确保未来查阅时不产生时间错乱。
3. 【第一人称 + 具体昵称】：`summary` 用第一人称（“我”）写出你和对方聊了什么、做了什么约定，体现你的人格语气而非冰冷的第三人称报告；`summary` 与 `key_facts` 必须使用消息前缀中的具体昵称，禁用“用户/对方/某人”等泛称。
4. 【有信息量的短语标签】：`topics` 与 `key_facts` 合计提取约 {keyword_count} 条**有信息量的短语**（如“小明约好周六(2026-12-12)下午去喝手冲咖啡”“小美对芒果过敏”），严禁使用“咖啡”“聊天”“开心”等空洞单词！
5. 【五档重要度评分】：`importance` 取 0.0~1.0（保留1~2位小数）：
   - 0.9~1.0：关键需求、重大决策、核心人生事实
   - 0.7~0.8：明确计划、约定、重要新信息或关系进展
   - 0.5~0.6：有意义的日常交流、喜好习惯
   - 0.3~0.4：次要闲聊
   - ≤0.2：纯寒暄无实质内容（系统将自动丢弃不入库）
6. 【演进覆盖判断】：若本段对话更新、纠正或推进了【已有相关记忆】中的某一条，设 `action="UPDATE"` 并填入 `target_id`，写出合并演进后的最新完整回忆；否则设 `action="ADD"`，`target_id` 为 `null`。

# 输出格式（严格只输出单个 JSON 对象，不要任何解释或 markdown 代码块）
{
  "action": "ADD",
  "target_id": null,
  "summary": "第一人称阶段性私聊回忆（50~160字）",
  "topics": ["有信息量的主题短语"],
  "key_facts": ["具体昵称+关键事实短语1", "具体昵称+关键事实短语2"],
  "sentiment": "positive|neutral|negative",
  "importance": 0.75,
  "category": "事件|事实|偏好|约定|关系"
}
    """.trimIndent()

    fun init(ctx: Context) {
        sp = ctx.applicationContext.getSharedPreferences("local_ai_chat_prefs", Context.MODE_PRIVATE)
    }

    // ---------- 个人资料 ----------
    fun myName(): String = sp.getString("my_name", "我") ?: "我"
    fun setMyName(v: String) = sp.edit().putString("my_name", v).apply()

    fun myAvatar(): String? = sp.getString("my_avatar", null)
    fun setMyAvatar(v: String?) = sp.edit().putString("my_avatar", v).apply()

    fun myBio(): String = sp.getString("my_bio", "") ?: ""
    fun setMyBio(v: String) = sp.edit().putString("my_bio", v.trim()).apply()

    fun momentsCoverPath(): String? = sp.getString("moments_cover_path", null)
    fun setMomentsCoverPath(v: String?) = sp.edit().putString("moments_cover_path", v).apply()

    // ---------- 外观与通知 ----------
    fun notifyOn(): Boolean = sp.getBoolean("notify_on", true)
    fun setNotifyOn(v: Boolean) = sp.edit().putBoolean("notify_on", v).apply()

    fun notifySoundOn(): Boolean = sp.getBoolean("notify_sound_on", true)
    fun setNotifySoundOn(v: Boolean) = sp.edit().putBoolean("notify_sound_on", v).apply()

    fun notifyVibrateOn(): Boolean = sp.getBoolean("notify_vibrate_on", true)
    fun setNotifyVibrateOn(v: Boolean) = sp.edit().putBoolean("notify_vibrate_on", v).apply()

    /** 自定义系统通知提示音 URI（空字符串表示跟随系统默认通知音） */
    fun notifyRingtoneUri(): String = sp.getString("notify_ringtone_uri", "") ?: ""
    fun setNotifyRingtoneUri(v: String) = sp.edit().putString("notify_ringtone_uri", v.trim()).apply()

    fun notifyRingtoneName(): String = sp.getString("notify_ringtone_name", "跟随系统默认") ?: "跟随系统默认"
    fun setNotifyRingtoneName(v: String) = sp.edit().putString("notify_ringtone_name", v.trim().ifEmpty { "跟随系统默认" }).apply()

    /** 后台常驻保活前台服务开关（防止切后台后延迟回复/主动消息/定时提醒失效） */
    fun keepAliveEnabled(): Boolean = sp.getBoolean("keep_alive_enabled", true)
    fun setKeepAliveEnabled(v: Boolean) = sp.edit().putBoolean("keep_alive_enabled", v).apply()

    fun themeMode(): Int = sp.getInt("theme_mode", 0)
    fun setThemeMode(v: Int) {
        sp.edit().putInt("theme_mode", v).apply()
        applyTheme()
    }

    /** 全局主题强调色预设键（默认星夜靛蓝） */
    fun accentColorKey(): String = sp.getString("accent_color_key", "indigo") ?: "indigo"
    fun setAccentColorKey(v: String) = sp.edit().putString("accent_color_key", v).apply()

    /** 用户自定义主题配色列表 JSON */
    fun customPalettesJson(): String = sp.getString("custom_palettes_json", "[]") ?: "[]"
    fun setCustomPalettesJson(v: String) = sp.edit().putString("custom_palettes_json", v).apply()

    fun applyTheme() {
        AppCompatDelegate.setDefaultNightMode(
            when (themeMode()) {
                1 -> AppCompatDelegate.MODE_NIGHT_NO
                2 -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    fun splitParagraphBubbles(): Boolean = sp.getBoolean("split_paragraph_bubbles", true)
    fun setSplitParagraphBubbles(v: Boolean) = sp.edit().putBoolean("split_paragraph_bubbles", v).apply()

    /** 分段规则："blank_line" | "newline" | "sentence" | 自定义分隔符（默认句末标点） */
    fun splitRule(): String = sp.getString("split_rule", "sentence") ?: "sentence"
    fun setSplitRule(v: String) = sp.edit().putString("split_rule", v.ifBlank { "sentence" }).apply()

    /** 流式分段输出 */
    fun streamSegmentEnabled(): Boolean = sp.getBoolean("stream_segment_enabled", true)
    fun setStreamSegmentEnabled(v: Boolean) = sp.edit().putBoolean("stream_segment_enabled", v).apply()

    /** 分段气泡基础发送延迟（毫秒，0~5000，默认 700ms） */
    fun splitDelayMs(): Int = sp.getInt("split_delay_ms", 700)
    fun setSplitDelayMs(v: Int) = sp.edit().putInt("split_delay_ms", v.coerceIn(0, 5000)).apply()

    /** 是否按字数叠加拟真打字动态延迟 */
    fun splitDynamicDelay(): Boolean = sp.getBoolean("split_dynamic_delay", true)
    fun setSplitDynamicDelay(v: Boolean) = sp.edit().putBoolean("split_dynamic_delay", v).apply()

    /** 拆分后单段最小字数保护阈值（优先级高于标点拆分，0 表示关闭，默认 30） */
    fun splitMinLen(): Int = sp.getInt("split_min_len", 30)
    fun setSplitMinLen(v: Int) = sp.edit().putInt("split_min_len", v.coerceIn(0, 80)).apply()

    /** 长段自动拆分阈值（单条超过此字数时按自然标点拆分，0 表示不按长度强拆，默认 100） */
    fun splitMaxLen(): Int = sp.getInt("split_max_len", 100)
    fun setSplitMaxLen(v: Int) = sp.edit().putInt("split_max_len", v.coerceIn(0, 300)).apply()

    /** 超长文本不分段并折叠阈值（整条回复大于此字数时不拆分且以折叠气泡发送，0 表示关闭，默认 350） */
    fun splitNoSplitThreshold(): Int = sp.getInt("split_no_split_threshold", 350)
    fun setSplitNoSplitThreshold(v: Int) = sp.edit().putInt("split_no_split_threshold", v.coerceIn(0, 5000)).apply()

    /** 角色创建对话助手使用的 LLM 供应商 ID（空表示跟随全局默认 LLM） */
    fun creatorAssistantProviderId(): String = sp.getString("creator_assistant_provider", "") ?: ""
    fun setCreatorAssistantProviderId(v: String) = sp.edit().putString("creator_assistant_provider", v).apply()

    // ---------- 联网搜索配置（SearXNG / Tavily） ----------
    /** "tavily" | "searxng" */
    fun searchEngine(): String = sp.getString("search_engine", "tavily") ?: "tavily"
    fun setSearchEngine(v: String) = sp.edit().putString("search_engine", v).apply()

    fun searxngUrl(): String = sp.getString("searxng_url", "") ?: ""
    fun setSearxngUrl(v: String) = sp.edit().putString("searxng_url", v.trim()).apply()

    fun searxngApiKey(): String = com.aichat.local.util.KeyVault.decrypt(sp.getString("searxng_key", "") ?: "")
    fun setSearxngApiKey(v: String) = sp.edit().putString("searxng_key", com.aichat.local.util.KeyVault.encrypt(v.trim())).apply()

    fun tavilyBaseUrl(): String = sp.getString("tavily_url", "https://api.tavily.com/search") ?: "https://api.tavily.com/search"
    fun setTavilyBaseUrl(v: String) = sp.edit().putString("tavily_url", v.trim().ifBlank { "https://api.tavily.com/search" }).apply()

    fun tavilyApiKey(): String = com.aichat.local.util.KeyVault.decrypt(sp.getString("tavily_key", "") ?: "")
    fun setTavilyApiKey(v: String) = sp.edit().putString("tavily_key", com.aichat.local.util.KeyVault.encrypt(v.trim())).apply()

    /** 解析多个 Tavily Key（支持换行、逗号、分号分隔）用于轮询与自动容错切换 */
    fun tavilyApiKeysList(): List<String> = tavilyApiKey()
        .split(Regex("[\\r\\n,;]+"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

    fun searchMaxResults(): Int = sp.getInt("search_max_results", 5)
    fun setSearchMaxResults(v: Int) = sp.edit().putInt("search_max_results", v.coerceIn(1, 15)).apply()

    /** 搜索结果总结用 LLM ID（空表示使用当前角色的 LLM） */
    fun searchSummaryProviderId(): String = sp.getString("search_summary_provider", "") ?: ""
    fun setSearchSummaryProviderId(v: String) = sp.edit().putString("search_summary_provider", v).apply()

    // ---------- 生命引擎全局防护（PAD / 日程 / 主动对话） ----------
    fun dndEnabled(): Boolean = sp.getBoolean("life_dnd_enabled", true)
    fun setDndEnabled(v: Boolean) = sp.edit().putBoolean("life_dnd_enabled", v).apply()

    fun dndStartHour(): Int = sp.getInt("life_dnd_start", 23)
    fun setDndStartHour(v: Int) = sp.edit().putInt("life_dnd_start", v.coerceIn(0, 23)).apply()

    fun dndEndHour(): Int = sp.getInt("life_dnd_end", 8)
    fun setDndEndHour(v: Int) = sp.edit().putInt("life_dnd_end", v.coerceIn(0, 23)).apply()

    /** PAD 情绪向性格基线自然回弹半衰期（小时） */
    fun padDecayHours(): Float = sp.getFloat("life_pad_decay_hours", 6f)
    fun setPadDecayHours(v: Float) = sp.edit().putFloat("life_pad_decay_hours", v.coerceIn(0.5f, 72f)).apply()

    /** 单轮 PAD 情绪最大变化步长（防止情绪失控剧烈震荡） */
    fun padMaxStep(): Float = sp.getFloat("life_pad_max_step", 0.25f)
    fun setPadMaxStep(v: Float) = sp.edit().putFloat("life_pad_max_step", v.coerceIn(0.05f, 0.5f)).apply()

    /** 角色情绪对回复的影响强度（0=极弱, 1=较弱, 2=中等(默认), 3=较强, 4=极强） */
    fun padInfluenceLevel(characterId: String): Int = sp.getInt("pad_influence_$characterId", 2).coerceIn(0, 4)
    fun setPadInfluenceLevel(characterId: String, level: Int) =
        sp.edit().putInt("pad_influence_$characterId", level.coerceIn(0, 4)).apply()

    /** 极端负面情绪时是否允许模拟真人闹情绪阻断部分消息（默认开启） */
    fun padMoodBlockEnabled(characterId: String): Boolean = sp.getBoolean("pad_mood_block_$characterId", true)
    fun setPadMoodBlockEnabled(characterId: String, enabled: Boolean) =
        sp.edit().putBoolean("pad_mood_block_$characterId", enabled).apply()

    /** 日程生成 & 主动对话决策专用 LLM ID（空表示跟随角色 LLM；新版支持分开配置） */
    fun lifeEngineProviderId(): String = sp.getString("life_engine_provider", "") ?: ""
    fun setLifeEngineProviderId(v: String) = sp.edit().putString("life_engine_provider", v).apply()

    fun scheduleProviderId(): String {
        val v = sp.getString("schedule_provider_id", null)
        return if (v != null) v else lifeEngineProviderId()
    }
    fun setScheduleProviderId(v: String) = sp.edit().putString("schedule_provider_id", v).apply()

    fun proactiveProviderId(): String {
        val v = sp.getString("proactive_provider_id", null)
        return if (v != null) v else lifeEngineProviderId()
    }
    fun setProactiveProviderId(v: String) = sp.edit().putString("proactive_provider_id", v).apply()

    /** 角色级日程生成专用 LLM（空则回退到全局日程模型 -> 角色自身 LLM） */
    fun characterScheduleProviderId(characterId: String): String =
        sp.getString("char_sched_provider_$characterId", "") ?: ""
    fun setCharacterScheduleProviderId(characterId: String, v: String) =
        sp.edit().putString("char_sched_provider_$characterId", v).apply()

    /** 日程生成与主动对话自定义提示词（支持 {my_name} 占位符） */
    val DEFAULT_SCHEDULE_PROMPT = """
你是角色日常作息规划师。请根据角色人设、今天日期与星期，为角色生成今天完整 0~24 时的个人生活日程表（8~12 个连续时段，必须完整覆盖 0 到 24 点，不能有空缺）。

【核心原则（必须遵守）】
1. 日程是角色自己独立的日常生活（睡眠、洗漱、通勤、工作/学习、三餐、运动、兴趣爱好、独处放松、购物家务等）。
2. 每条 `activity` 描述要**具体生动、有画面感与人设特色**（12~30字，写出具体在做什么、吃什么或在哪里，例如“在书桌前整理项目方案顺手泡杯手冲咖啡”“去楼下便利店买饭团和冰美式”“戴降噪耳机散步听播客”），避免“工作”“休息”“吃饭”这类空洞笼统的词。
3. 严禁主动编造和「{my_name}」聊天、发消息、约会、看电影、一起吃饭等互动安排；除非下方【今日明确约定】里确实写明了今天的约定，否则不要把「{my_name}」写进日程！
4. availability 只能取以下三个值之一：
- SLEEPING：睡眠/午睡（期间不回复，醒来才回）
- BUSY：上班/上课/开会/专心做事（期间延迟回复）
- FREE：空闲/休息/刷手机/吃饭摸鱼（期间即时回复）

严格只输出 JSON 数组，不要输出任何额外文字或 markdown 代码块：
[
  {"start_hour": 0, "end_hour": 7, "activity": "睡觉", "availability": "SLEEPING", "mood_hint": "安稳熟睡"},
  {"start_hour": 7, "end_hour": 9, "activity": "起床洗漱吃早饭并通勤", "availability": "FREE", "mood_hint": "刚醒略困"}
]
    """.trimIndent()

    val DEFAULT_PROACTIVE_PROMPT = """
【主动联系任务】结合当前时间、你的日程、情绪和记忆，判断此刻是否想主动给{my_name}发消息。如果觉得现在没必要打扰，只输出 `[SKIP]`；如果想聊，直接输出自然简短的微信开场消息（像真人朋友突然想起对方发消息一样，自然随性）。
    """.trimIndent()

    fun schedulePrompt(characterId: String = ""): String {
        if (characterId.isNotBlank()) {
            val per = sp.getString("schedule_prompt_$characterId", null)
            if (!per.isNullOrBlank()) return per
        }
        return sp.getString("schedule_prompt_global", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_SCHEDULE_PROMPT
    }
    fun setSchedulePrompt(characterId: String, v: String) {
        val key = if (characterId.isNotBlank()) "schedule_prompt_$characterId" else "schedule_prompt_global"
        sp.edit().putString(key, v.trim()).apply()
    }

    fun proactivePrompt(characterId: String = ""): String {
        if (characterId.isNotBlank()) {
            val per = sp.getString("proactive_prompt_$characterId", null)
            if (!per.isNullOrBlank()) return per
        }
        return sp.getString("proactive_prompt_global", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_PROACTIVE_PROMPT
    }
    fun setProactivePrompt(characterId: String, v: String) {
        val key = if (characterId.isNotBlank()) "proactive_prompt_$characterId" else "proactive_prompt_global"
        sp.edit().putString(key, v.trim()).apply()
    }

    /** 角色是否允许在 AI 工具调用中使用 Skills（默认开启） */
    fun skillsToolEnabled(characterId: String): Boolean =
        sp.getBoolean("skills_tool_enabled_$characterId", true)
    fun setSkillsToolEnabled(characterId: String, enabled: Boolean) =
        sp.edit().putBoolean("skills_tool_enabled_$characterId", enabled).apply()

    /** 星圈配图模式：0=关闭, 1=开启(总是配图), 2=随机配图；兼容旧版 momentsWithImage 布尔值 */
    fun momentsImageMode(characterId: String, legacyWithImage: Boolean): Int {
        val key = "moments_img_mode_$characterId"
        return if (sp.contains(key)) sp.getInt(key, 0).coerceIn(0, 2)
        else if (legacyWithImage) 1 else 0
    }
    fun setMomentsImageMode(characterId: String, mode: Int) =
        sp.edit().putInt("moments_img_mode_$characterId", mode.coerceIn(0, 2)).apply()

    /** 星圈单条动态最大配图数量（1~9，默认 1） */
    fun momentsImageCount(characterId: String): Int =
        sp.getInt("moments_img_count_$characterId", 1).coerceIn(1, 9)
    fun setMomentsImageCount(characterId: String, count: Int) =
        sp.edit().putInt("moments_img_count_$characterId", count.coerceIn(1, 9)).apply()

    /** 朋友圈未读红点标记 */
    fun momentsUnread(): Boolean = sp.getBoolean("moments_unread", false)
    fun setMomentsUnread(v: Boolean) = sp.edit().putBoolean("moments_unread", v).apply()

    /** 是否已完成初次启动 LLM 配置引导 */
    fun onboardingDone(): Boolean = sp.getBoolean("onboarding_done", false)
    fun setOnboardingDone(v: Boolean) = sp.edit().putBoolean("onboarding_done", v).apply()

    /** 拍一拍吵醒后的临时清醒截止时间与再次入睡时长（分钟，默认 30 分钟） */
    fun pokeAwakeUntil(characterId: String): Long = sp.getLong("poke_awake_until_$characterId", 0L)
    fun setPokeAwakeUntil(characterId: String, untilMs: Long) =
        sp.edit().putLong("poke_awake_until_$characterId", untilMs).apply()

    fun pokeAwakeMinutes(characterId: String): Int = sp.getInt("poke_awake_min_$characterId", 15)
    fun setPokeAwakeMinutes(characterId: String, minutes: Int) =
        sp.edit().putInt("poke_awake_min_$characterId", minutes.coerceIn(5, 180)).apply()

    /** 日志记录级别（0=DEBUG, 1=INFO 默认, 2=WARN, 3=ERROR, 4=OFF） */
    fun logLevel(): Int = sp.getInt("app_log_level", 1).coerceIn(0, 4)
    fun setLogLevel(v: Int) = sp.edit().putInt("app_log_level", v.coerceIn(0, 4)).apply()

    /** 是否已在初次收到通知时申请过系统通知权限 */
    fun notifPermissionPrompted(): Boolean = sp.getBoolean("notif_perm_prompted", false)
    fun setNotifPermissionPrompted(v: Boolean) = sp.edit().putBoolean("notif_perm_prompted", v).apply()

    /** 是否已初始化内置预设（系统 TTS + 预设角色卡） */
    fun presetSeeded(): Boolean = sp.getBoolean("preset_seeded_v1", false)
    fun setPresetSeeded(v: Boolean) = sp.edit().putBoolean("preset_seeded_v1", v).apply()

    /** 长期记忆自动备份开关、频率（小时，默认 168 小时即每周）与上次备份时间 */
    fun memoryAutoBackupEnabled(): Boolean = sp.getBoolean("mem_auto_backup", true)
    fun setMemoryAutoBackupEnabled(v: Boolean) = sp.edit().putBoolean("mem_auto_backup", v).apply()

    fun memoryBackupIntervalHours(): Int = sp.getInt("mem_backup_interval_h", 168)
    fun setMemoryBackupIntervalHours(v: Int) = sp.edit().putInt("mem_backup_interval_h", v.coerceIn(1, 720)).apply()

    fun lastMemoryBackupAt(): Long = sp.getLong("mem_last_backup_at", 0L)
    fun setLastMemoryBackupAt(v: Long) = sp.edit().putLong("mem_last_backup_at", v).apply()

    // ---------- 服务 / Skills 技能中心 ----------
    fun skillRemindEnabled(): Boolean = sp.getBoolean("skill_remind_enabled", true)
    fun setSkillRemindEnabled(v: Boolean) = sp.edit().putBoolean("skill_remind_enabled", v).apply()

    fun skillWeatherEnabled(): Boolean = sp.getBoolean("skill_weather_enabled", true)
    fun setSkillWeatherEnabled(v: Boolean) = sp.edit().putBoolean("skill_weather_enabled", v).apply()

    fun skillDefaultCity(): String = sp.getString("skill_default_city", "") ?: ""
    fun setSkillDefaultCity(v: String) = sp.edit().putString("skill_default_city", v.trim()).apply()

    fun skillFetchUrlEnabled(): Boolean = sp.getBoolean("skill_fetch_url_enabled", true)
    fun setSkillFetchUrlEnabled(v: Boolean) = sp.edit().putBoolean("skill_fetch_url_enabled", v).apply()

    fun skillTodoEnabled(): Boolean = sp.getBoolean("skill_todo_enabled", true)
    fun setSkillTodoEnabled(v: Boolean) = sp.edit().putBoolean("skill_todo_enabled", v).apply()

    // ---------- 语音识别模型 ----------
    const val DEFAULT_ASR_MODEL_URL =
        "https://modelscope.cn/models/Bovin12/vosk-model-small-cn-0.22/resolve/master/vosk-model-small-cn-0.22.zip"

    /** 0 = 本机离线 Vosk，1 = 在线 ASR 供应商 */
    fun asrMode(): Int = sp.getInt("asr_mode", 0)
    fun setAsrMode(v: Int) = sp.edit().putInt("asr_mode", v.coerceIn(0, 1)).apply()

    fun asrModelUrl(): String {
        val saved = sp.getString("asr_model_url", null)
        if (saved.isNullOrBlank() || saved == "https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip") {
            return DEFAULT_ASR_MODEL_URL
        }
        return saved
    }
    fun setAsrModelUrl(v: String) = sp.edit().putString("asr_model_url", v.trim()).apply()

    fun bargeInThreshold(): Int = sp.getInt("barge_in_rms", 1650)
    fun setBargeInThreshold(v: Int) = sp.edit().putInt("barge_in_rms", v.coerceIn(600, 5000)).apply()

    // ---------- 长期记忆全局策略 ----------
    fun memoryGlobalEnabled(): Boolean = sp.getBoolean("mem_enabled", true)
    fun setMemoryGlobalEnabled(v: Boolean) = sp.edit().putBoolean("mem_enabled", v).apply()

    fun rerankEnabled(): Boolean = sp.getBoolean("rerank_enabled", true)
    fun setRerankEnabled(v: Boolean) = sp.edit().putBoolean("rerank_enabled", v).apply()

    /** 空字符串表示跟随当前角色的 LLM */
    fun memorySummaryProviderId(): String = sp.getString("mem_summary_provider", "") ?: ""
    fun setMemorySummaryProviderId(v: String) = sp.edit().putString("mem_summary_provider", v).apply()

    fun memorySummaryPrompt(): String {
        val saved = sp.getString("mem_summary_prompt", null)
        if (saved.isNullOrBlank() ||
            saved.startsWith("你是长期记忆整理助手。请阅读以下【近期对话】") ||
            saved.startsWith("你是长期记忆整理专家（参考 LivingMemory")
        ) {
            return DEFAULT_SUMMARY_PROMPT
        }
        return saved
    }
    fun setMemorySummaryPrompt(v: String) = sp.edit().putString("mem_summary_prompt", v).apply()

    /** 每隔多少轮自动触发记忆总结（1轮 = 2条消息，默认 20 轮，同日不满 20 轮睡前自动总结） */
    fun memoryTriggerTurns(): Int = sp.getInt("mem_trigger_turns", 20)
    fun setMemoryTriggerTurns(v: Int) = sp.edit().putInt("mem_trigger_turns", v.coerceIn(2, 50)).apply()

    /** 每次总结每条记忆提取的关键词数量 */
    fun memoryKeywordCount(): Int = sp.getInt("mem_keyword_count", 5)
    fun setMemoryKeywordCount(v: Int) = sp.edit().putInt("mem_keyword_count", v.coerceIn(1, 12)).apply()

    // 检索权重
    fun weightVector(): Float = sp.getFloat("mem_w_vec", 0.50f)
    fun setWeightVector(v: Float) = sp.edit().putFloat("mem_w_vec", v.coerceIn(0f, 1f)).apply()

    fun weightKeyword(): Float = sp.getFloat("mem_w_kw", 0.15f)
    fun setWeightKeyword(v: Float) = sp.edit().putFloat("mem_w_kw", v.coerceIn(0f, 1f)).apply()

    fun weightImportance(): Float = sp.getFloat("mem_w_imp", 0.20f)
    fun setWeightImportance(v: Float) = sp.edit().putFloat("mem_w_imp", v.coerceIn(0f, 1f)).apply()

    fun weightRecency(): Float = sp.getFloat("mem_w_rec", 0.15f)
    fun setWeightRecency(v: Float) = sp.edit().putFloat("mem_w_rec", v.coerceIn(0f, 1f)).apply()

    // 遗忘机制
    fun forgettingEnabled(): Boolean = sp.getBoolean("mem_forget_enabled", true)
    fun setForgettingEnabled(v: Boolean) = sp.edit().putBoolean("mem_forget_enabled", v).apply()

    fun forgetHalfLifeDays(): Float = sp.getFloat("mem_half_life_days", 14f)
    fun setForgetHalfLifeDays(v: Float) = sp.edit().putFloat("mem_half_life_days", v.coerceIn(1f, 365f)).apply()

    fun forgetMinRetention(): Float = sp.getFloat("mem_forget_threshold", 0.18f)
    fun setForgetMinRetention(v: Float) = sp.edit().putFloat("mem_forget_threshold", v.coerceIn(0.01f, 0.8f)).apply()

    fun forgetGraceDays(): Int = sp.getInt("mem_forget_grace_days", 7)
    fun setForgetGraceDays(v: Int) = sp.edit().putInt("mem_forget_grace_days", v.coerceIn(1, 180)).apply()

    fun maxMemoriesPerCharacter(): Int = sp.getInt("mem_max_per_char", 500)
    fun setMaxMemoriesPerCharacter(v: Int) = sp.edit().putInt("mem_max_per_char", v.coerceIn(20, 5000)).apply()

    // 覆盖机制
    fun overwriteEnabled(): Boolean = sp.getBoolean("mem_overwrite_enabled", true)
    fun setOverwriteEnabled(v: Boolean) = sp.edit().putBoolean("mem_overwrite_enabled", v).apply()

    fun overwriteSimThreshold(): Float = sp.getFloat("mem_overwrite_sim", 0.88f)
    fun setOverwriteSimThreshold(v: Float) = sp.edit().putFloat("mem_overwrite_sim", v.coerceIn(0.50f, 0.99f)).apply()
}
