package com.aichat.local.ai

import android.content.Context
import android.util.Log
import com.aichat.local.App
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.model.ReminderItem
import com.aichat.local.model.SkillItem
import com.aichat.local.model.SkillKind
import com.aichat.local.model.TodoItem
import com.aichat.local.util.TimeUtil
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 统一本地 Skills 技能引擎：
 * - 内置工具：定时提醒 [REMIND]、实时天气 [WEATHER]、网页阅读 [FETCH_URL]、随手待办 [TODO]
 * - 自定义技能：兼容 SKILL.md 的渐进式 Prompt 技能 [SKILL:名称]、自定义 HTTP Webhook [HTTP_SKILL:名称|参数]
 */
object SkillEngine {
    private const val TAG = "SkillEngine"
    private val sched = Executors.newSingleThreadScheduledExecutor()

    private val WEATHER_REGEX = Regex("\\[WEATHER:([^\\]]+)\\]")
    private val FETCH_REGEX = Regex("\\[FETCH_URL:([^\\]]+)\\]")
    private val SKILL_REGEX = Regex("\\[SKILL:([^\\]]+)\\]")
    private val HTTP_SKILL_REGEX = Regex("\\[HTTP_SKILL:([^\\]]+)\\]")
    private val REMIND_REGEX = Regex("\\[REMIND:([^\\]]+)\\]")
    private val TODO_REGEX = Regex("\\[TODO:([^\\]]+)\\]")

    fun hasAnyRoundTripSkill(db: AppDatabase): Boolean {
        return Prefs.skillWeatherEnabled() ||
            Prefs.skillFetchUrlEnabled() ||
            db.getSkills().any { it.enabled }
    }

    /**
     * 构造注入系统提示词的 Skills 工具说明（渐进式按需加载，极省 Token）。
     */
    fun buildSkillPrompt(db: AppDatabase, userQuery: String): String {
        val customEnabled = db.getSkills().filter { it.enabled }
        val remindOn = Prefs.skillRemindEnabled()
        val weatherOn = Prefs.skillWeatherEnabled()
        val fetchOn = Prefs.skillFetchUrlEnabled()
        val todoOn = Prefs.skillTodoEnabled()

        if (!remindOn && !weatherOn && !fetchOn && !todoOn && customEnabled.isEmpty()) return ""

        val qLower = userQuery.lowercase()
        val autoLoadedPrompts = mutableListOf<SkillItem>()

        return buildString {
            append("【可用本地技能 (Skills)】\n")
            if (remindOn) {
                append("- 定时提醒：当用户明确让你在某时间提醒某事时，在自然回复末尾附加 `[REMIND:+30m|喝水]` 或 `[REMIND:2026-12-09 20:00|开会]`（支持 +Nm/+Nh 或具体时间）。\n")
            }
            if (todoOn) {
                append("- 随手待办：当用户让你记下待办或备忘事项时，在自然回复末尾附加 `[TODO:待办内容]`。\n")
            }
            if (weatherOn) {
                val cityHint = Prefs.skillDefaultCity().let { if (it.isNotBlank()) "（用户默认城市：$it）" else "" }
                append("- 实时天气$cityHint：需要查实时天气时，单独只输出 `[WEATHER:城市名]`，系统返回天气后再自然回复。\n")
            }
            if (fetchOn) {
                append("- 网页阅读：当用户发来 http/https 网页链接需要你阅读内容时，单独只输出 `[FETCH_URL:完整链接]`，系统抓取正文后再回复。\n")
            }
            if (customEnabled.isNotEmpty()) {
                append("- 自定义扩展技能（按需调用）：\n")
                for (s in customEnabled) {
                    val desc = s.description.ifBlank { if (s.kind == SkillKind.HTTP) "调用外部 HTTP 接口" else "专项知识与指令" }
                    if (s.kind == SkillKind.PROMPT) {
                        append("  * [SKILL:${s.name}]：$desc\n")
                        val keys = s.triggers.split(',', '，', ' ').map { it.trim().lowercase() }.filter { it.length >= 2 }
                        if (keys.any { qLower.contains(it) }) autoLoadedPrompts.add(s)
                    } else {
                        append("  * [HTTP_SKILL:${s.name}|参数]：$desc\n")
                    }
                }
                append("  （需要调用上述扩展技能时，单独只输出对应标签即可。）\n")
                append("  （富媒体与文件发送规范：仅当上述技能真实返回了有效直链时，才允许使用以下标签，系统会自动下载到本地再发送：\n")
                append("    · 图片：`![描述](图片URL)`（下载后直接显示图片）\n")
                append("    · 视频：`[VIDEO:视频直链URL]`（下载后直接显示可播放视频）\n")
                append("    · 音乐：`[MUSIC:歌名|歌手|音频URL|封面图URL(可选)]`（以音乐卡片展示，可点击播放）\n")
                append("    · 其他文件：`[FILE:文件直链URL|文件名(可选)]`；若需把你整理的笔记/代码/表格直接发成文本文件，可用 `[FILE_TEXT:文件名.md|正文内容]`。\n")
                append("    严禁凭空编造、猜测或补全任何图片、视频、音频或文件 URL！）\n")
            }
            if (autoLoadedPrompts.isNotEmpty()) {
                append("\n【已自动激活的技能规范】\n")
                for (s in autoLoadedPrompts.take(2)) {
                    append("### 技能：${s.name}\n${s.content.take(2500)}\n\n")
                }
            }
            append("\n")
        }
    }

    /**
     * 拦截需要“执行后回传结果再由模型生成最终回复”的工具标签。
     * 返回 Pair(触发标签原文, 供模型阅读的工具返回摘要)；若未命中返回 null。
     */
    fun tryHandleRoundTripTool(db: AppDatabase, rawReply: String): Pair<String, String>? {
        if (Prefs.skillWeatherEnabled()) {
            WEATHER_REGEX.find(rawReply)?.let { m ->
                val city = m.groupValues[1].trim().ifBlank { Prefs.skillDefaultCity() }
                val info = fetchWeather(city).getOrElse { "天气查询失败（${it.message}）" }
                return m.value to "【系统技能返回·实时天气（$city）】\n$info"
            }
        }
        if (Prefs.skillFetchUrlEnabled()) {
            FETCH_REGEX.find(rawReply)?.let { m ->
                val url = m.groupValues[1].trim()
                val text = fetchWebPageText(url).getOrElse { "网页抓取失败（${it.message}）" }
                return m.value to "【系统技能返回·网页正文摘要（$url）】\n$text"
            }
        }
        SKILL_REGEX.find(rawReply)?.let { m ->
            val name = m.groupValues[1].trim()
            val skill = db.getSkills().firstOrNull { it.enabled && it.kind == SkillKind.PROMPT && it.name.equals(name, true) }
            if (skill != null) {
                return m.value to "【已加载技能「${skill.name}」完整指令，请严格遵循以下指南回复用户】\n${skill.content.take(3500)}"
            }
        }
        HTTP_SKILL_REGEX.find(rawReply)?.let { m ->
            val raw = m.groupValues[1].trim()
            val parts = raw.split('|', limit = 2)
            val name = parts[0].trim()
            val arg = parts.getOrNull(1)?.trim().orEmpty()
            val skill = db.getSkills().firstOrNull { it.enabled && it.kind == SkillKind.HTTP && it.name.equals(name, true) }
            if (skill != null) {
                val res = executeHttpSkill(skill, arg).getOrElse { "接口调用失败（${it.message}）" }
                return m.value to "【系统技能返回·HTTP 技能「${skill.name}」响应】\n$res"
            }
        }
        return null
    }

    /**
     * 提取并静默执行后置动作标签（[REMIND:...]、[TODO:...]），同时清理残留工具标签，返回干净回复文本。
     */
    fun extractAndExecuteActionTags(ctx: Context, db: AppDatabase, ch: Character, rawText: String): String {
        var cleaned = rawText
        if (Prefs.skillRemindEnabled()) {
            cleaned = REMIND_REGEX.replace(cleaned) { m ->
                val payload = m.groupValues[1].trim()
                val sep = payload.indexOf('|')
                if (sep > 0) {
                    val timeSpec = payload.substring(0, sep).trim()
                    val content = payload.substring(sep + 1).trim()
                    val triggerAt = parseReminderTime(timeSpec)
                    if (triggerAt != null && content.isNotEmpty()) {
                        val saved = db.insertReminder(
                            ReminderItem(
                                characterId = ch.id,
                                characterName = ch.name,
                                content = content,
                                triggerAt = triggerAt
                            )
                        )
                        com.aichat.local.worker.WakeupReceiver.scheduleAt(ctx, triggerAt, 2400 + (saved.id.toInt() and 0xFF))
                        scheduleInProcessReminder(ctx.applicationContext, saved)
                        Log.i(TAG, "已创建定时提醒：${TimeUtil.formatFullTime(triggerAt)} -> $content")
                    }
                }
                ""
            }
        }
        if (Prefs.skillTodoEnabled()) {
            cleaned = TODO_REGEX.replace(cleaned) { m ->
                val content = m.groupValues[1].trim()
                if (content.isNotEmpty()) {
                    db.insertTodo(TodoItem(content = content, characterId = ch.id))
                    Log.i(TAG, "已添加待办：$content")
                }
                ""
            }
        }
        // 清理任何意外残留的工具标签
        cleaned = cleaned
            .replace(WEATHER_REGEX, "")
            .replace(FETCH_REGEX, "")
            .replace(SKILL_REGEX, "")
            .replace(HTTP_SKILL_REGEX, "")
            .trim()
        return cleaned
    }

    /**
     * 若提醒在 6 小时内，额外挂一个进程内精确计时器，到点秒级触发；超过则由 WorkManager 周期兜底。
     */
    fun scheduleInProcessReminder(appCtx: Context, r: ReminderItem) {
        val delayMs = (r.triggerAt - System.currentTimeMillis()).coerceAtLeast(1000L)
        if (delayMs <= 6 * 3600_000L) {
            sched.schedule({
                deliverDueReminders(appCtx)
            }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    /**
     * 检查并投递所有到点的提醒：以对应角色口吻发聊天消息并弹系统通知。
     */
    fun deliverDueReminders(ctx: Context) {
        val appCtx = ctx.applicationContext
        val db = AppDatabase.get(appCtx)
        val due = db.getDueReminders(System.currentTimeMillis())
        for (r in due) {
            db.markReminderDone(r.id, true)
            val ch = if (r.characterId.isNotBlank()) db.getCharacter(r.characterId) else db.getAllCharacters().firstOrNull()
            if (ch != null) {
                val text = "⏰ 到点啦！提醒你一下：${r.content}"
                val isActive = App.activeChatCharacterId == ch.id && App.isForeground()
                db.insertMessage(
                    ChatMsg(characterId = ch.id, fromBot = true, kind = MsgKind.TEXT, text = text),
                    incrementUnread = !isActive
                )
                if (!isActive && Prefs.notifyOn() && !ch.muted) {
                    ChatEngine.sendReminderNotification(appCtx, ch, text)
                }
            }
        }
    }

    // ---------- 实时天气（Open-Meteo 免费免 Key，国内稳定可用） ----------

    fun fetchWeather(city: String): Result<String> {
        val q = city.trim()
        if (q.isEmpty()) return Result.failure(IllegalArgumentException("未指定城市名称"))
        return try {
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(q, "UTF-8")}&count=1&language=zh&format=json"
            val geoJson = App.http.newCall(Request.Builder().url(geoUrl).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return Result.failure(RuntimeException("地理查询失败 HTTP ${resp.code}"))
                JSONObject(resp.body?.string().orEmpty())
            }
            val first = geoJson.optJSONArray("results")?.optJSONObject(0)
                ?: return Result.failure(RuntimeException("未找到城市「$q」"))
            val lat = first.getDouble("latitude")
            val lon = first.getDouble("longitude")
            val resolvedName = first.optString("name", q)

            val wxUrl = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"
            val wxJson = App.http.newCall(Request.Builder().url(wxUrl).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return Result.failure(RuntimeException("天气接口失败 HTTP ${resp.code}"))
                JSONObject(resp.body?.string().orEmpty())
            }
            val cur = wxJson.optJSONObject("current") ?: return Result.failure(RuntimeException("天气数据为空"))
            val temp = cur.optDouble("temperature_2m", 0.0)
            val feels = cur.optDouble("apparent_temperature", temp)
            val hum = cur.optInt("relative_humidity_2m", 0)
            val wind = cur.optDouble("wind_speed_10m", 0.0)
            val code = cur.optInt("weather_code", 0)
            val daily = wxJson.optJSONObject("daily")
            val tMax = daily?.optJSONArray("temperature_2m_max")?.optDouble(0, temp) ?: temp
            val tMin = daily?.optJSONArray("temperature_2m_min")?.optDouble(0, temp) ?: temp

            val summary = "$resolvedName 当前天气：${weatherCodeToZh(code)}，实时气温 ${temp}℃（体感 ${feels}℃），今日 ${tMin}℃~${tMax}℃，湿度 ${hum}%，风速 ${wind} km/h。"
            Result.success(summary)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun weatherCodeToZh(code: Int): String = when (code) {
        0 -> "晴朗"
        1, 2 -> "晴间多云"
        3 -> "阴天"
        45, 48 -> "有雾"
        51, 53, 55 -> "毛毛雨"
        61, 63, 65 -> "降雨"
        66, 67 -> "冻雨"
        71, 73, 75, 77 -> "降雪"
        80, 81, 82 -> "阵雨"
        85, 86 -> "阵雪"
        95, 96, 99 -> "雷阵雨"
        else -> "多云"
    }

    // ---------- 网页正文抓取 ----------

    fun fetchWebPageText(url: String): Result<String> {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("仅支持 http/https 链接"))
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                .get()
                .build()
            App.http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return Result.failure(RuntimeException("HTTP ${resp.code}"))
                val html = resp.body?.string().orEmpty().take(120_000)
                val title = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                val cleaned = html
                    .replace(Regex("<(script|style|noscript|svg|header|footer|nav)[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("<[^>]+>"), " ")
                    .replace("&nbsp;", " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                val out = buildString {
                    if (title.isNotBlank()) append("标题：$title\n")
                    append(cleaned.take(2200))
                }
                if (out.isBlank()) Result.failure(RuntimeException("未提取到有效正文"))
                else Result.success(out)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ---------- 自定义 HTTP / Webhook 技能 ----------

    fun executeHttpSkill(skill: SkillItem, arg: String): Result<String> {
        val url = skill.httpUrl.trim().replace("{{arg}}", URLEncoder.encode(arg, "UTF-8"))
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("HTTP 技能地址无效"))
        }
        return try {
            val rb = Request.Builder().url(url)
            for (line in skill.httpHeaders.lines()) {
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val k = line.substring(0, idx).trim()
                    val v = line.substring(idx + 1).trim()
                    if (k.isNotEmpty()) rb.header(k, v)
                }
            }
            if (skill.httpMethod.equals("POST", true)) {
                val bodyStr = skill.content.replace("{{arg}}", arg)
                val ct = if (bodyStr.trimStart().startsWith("{") || bodyStr.trimStart().startsWith("[")) {
                    "application/json; charset=utf-8"
                } else {
                    "text/plain; charset=utf-8"
                }
                rb.post(bodyStr.toRequestBody(ct.toMediaType()))
            } else {
                rb.get()
            }
            App.http.newCall(rb.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty().take(2000)
                if (!resp.isSuccessful) Result.failure(RuntimeException("HTTP ${resp.code}: ${body.take(180)}"))
                else Result.success(body.ifBlank { "执行成功 (HTTP ${resp.code})" })
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ---------- 辅助解析：提醒时间 & SKILL.md ----------

    fun parseReminderTime(spec: String): Long? {
        val s = spec.trim()
        val now = System.currentTimeMillis()
        // +30m / +2h / +1d
        val rel = Regex("^\\+?(\\d+)\\s*([mMhHdDsS分小时天秒])$").find(s)
        if (rel != null) {
            val n = rel.groupValues[1].toLongOrNull() ?: return null
            val unit = rel.groupValues[2].lowercase()
            val mult = when (unit) {
                "s", "秒" -> 1000L
                "m", "分" -> 60_000L
                "h", "小时" -> 3600_000L
                "d", "天" -> 86400_000L
                else -> 60_000L
            }
            return now + (n * mult).coerceAtLeast(5000L)
        }
        // YYYY-MM-DD HH:mm
        try {
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            fmt.parse(s)?.time?.let { return it }
        } catch (_: Exception) {}
        // HH:mm（今天或明天）
        val hm = Regex("^(\\d{1,2}):(\\d{2})$").find(s)
        if (hm != null) {
            val h = hm.groupValues[1].toInt().coerceIn(0, 23)
            val m = hm.groupValues[2].toInt().coerceIn(0, 59)
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, h)
                set(Calendar.MINUTE, m)
                set(Calendar.SECOND, 0)
                if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
            }
            return cal.timeInMillis
        }
        return null
    }

    /**
     * 解析标准 SKILL.md（支持 YAML frontmatter `name:` / `description:` + Markdown 正文）。
     */
    fun parseSkillMarkdown(rawMd: String, fallbackName: String = "自定义技能"): SkillItem {
        val trimmed = rawMd.trim()
        var name = fallbackName
        var desc = ""
        var body = trimmed
        if (trimmed.startsWith("---")) {
            val end = trimmed.indexOf("\n---", 3)
            if (end > 3) {
                val fm = trimmed.substring(3, end)
                body = trimmed.substring(end + 4).trim()
                for (line in fm.lines()) {
                    val t = line.trim()
                    if (t.startsWith("name:", true)) {
                        name = t.substring(5).trim().trim('"', '\'')
                    } else if (t.startsWith("description:", true)) {
                        desc = t.substring(12).trim().trim('"', '\'')
                    }
                }
            }
        }
        return SkillItem(
            name = name.ifBlank { fallbackName },
            kind = SkillKind.PROMPT,
            description = desc,
            content = body
        )
    }
}
