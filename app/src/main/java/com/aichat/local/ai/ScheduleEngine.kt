package com.aichat.local.ai

import android.content.Context
import android.util.Log
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.model.ScheduleAvailability
import com.aichat.local.model.ScheduleSlot
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 每日逐小时日程引擎：
 * - 每日根据角色人设、当天日期/星期以及高重要度记忆，生成 00:00~24:00 的作息与日程表
 * - 提供当前时段查询（FREE / BUSY / SLEEPING）与起床时间计算，支撑状态感知延迟回复与主动对话
 */
object ScheduleEngine {
    private const val TAG = "ScheduleEngine"
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val weekNames = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

    fun todayStr(nowMs: Long = System.currentTimeMillis()): String = dayFmt.format(Date(nowMs))

    fun currentHour(nowMs: Long = System.currentTimeMillis()): Int =
        Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)

    fun resolveLifeLlm(db: AppDatabase, ch: Character): ProviderConfig? {
        val pid = Prefs.lifeEngineProviderId()
        if (pid.isNotBlank()) db.resolveProviderSpec(pid)?.let { return it }
        return ChatEngine.resolveLlm(db, ch)
    }

    /**
     * 确保角色拥有今天的日程表（若尚未生成或强制重生成，则调用 LLM 生成并入库）。
     */
    fun ensureTodaySchedule(ctx: Context, ch: Character, forceRegen: Boolean = false): Result<List<ScheduleSlot>> {
        val db = AppDatabase.get(ctx)
        val today = todayStr()
        val existing = db.getSchedules(ch.id, today)
        if (!forceRegen && existing.isNotEmpty()) {
            return Result.success(existing)
        }
        val llm = resolveLifeLlm(db, ch)
            ?: return Result.failure(IllegalStateException("请先配置至少一个 LLM 供应商"))

        val cal = Calendar.getInstance()
        val weekday = weekNames[(cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]
        val myName = Prefs.myName()
        // 仅提取明确包含今天日期的真实约定，避免把普通私聊记忆带入导致满屏都是和用户互动的日程
        val todayAppointments = db.getMemories(ch.id)
            .filter { m ->
                m.content.contains(today) || (m.category == "约定" && m.importance >= 7)
            }
            .sortedByDescending { it.importance }
            .take(3)
        val memBlock = if (todayAppointments.isEmpty()) "（今天暂无与他人的明确约定）" else todayAppointments.joinToString("\n") { "- ${it.content}" }

        val sysPrompt = """
你是角色日常作息规划师。请根据角色人设、今天日期与星期，为角色生成今天完整 0~24 时的个人生活日程表（8~12 个连续时段，必须完整覆盖 0 到 24 点，不能有空缺）。

【核心原则（必须遵守）】
1. 日程是角色自己独立的日常生活（睡眠、洗漱、通勤、工作/学习、三餐、运动、兴趣爱好、独处放松、购物家务等）。
2. 每条 `activity` 描述要**具体生动、有画面感与人设特色**（12~30字，写出具体在做什么、吃什么或在哪里，例如“在书桌前整理项目方案顺手泡杯手冲咖啡”“去楼下便利店买饭团和冰美式”“戴降噪耳机散步听播客”），避免“工作”“休息”“吃饭”这类空洞笼统的词。
3. 严禁主动编造和「$myName」聊天、发消息、约会、看电影、一起吃饭等互动安排；除非下方【今日明确约定】里确实写明了今天的约定，否则不要把「$myName」写进日程！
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

        val userPrompt = buildString {
            append("【今天日期】$today ($weekday)\n")
            append("【角色名称】${ch.name}\n")
            append("【角色身份设定】${ch.systemPrompt.ifBlank { "普通都市年轻人，作息规律" }.take(500)}\n")
            if (ch.worldInfo.isNotBlank()) append("【背景设定】${ch.worldInfo.take(300)}\n")
            append("【今日明确约定】\n$memBlock\n")
            append("\n请生成只属于角色自己生活的今天 0~24 时完整日程 JSON 数组：")
        }

        val res = LlmClient.chat(
            llm,
            listOf(LlmMessage("system", sysPrompt), LlmMessage("user", userPrompt)),
            temperatureOverride = 0.6f,
            maxTokensOverride = 1200
        )
        if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: RuntimeException("生成日程失败"))

        val parsed = parseScheduleJson(ch.id, today, res.getOrNull().orEmpty())
        if (parsed.isEmpty()) return Result.failure(RuntimeException("模型未返回有效日程 JSON"))
        db.replaceSchedules(ch.id, today, parsed)
        Log.i(TAG, "[${ch.name}] 已生成 $today 日程，共 ${parsed.size} 个时段")
        return Result.success(db.getSchedules(ch.id, today))
    }

    fun getCurrentSlot(ctx: Context, ch: Character, nowMs: Long = System.currentTimeMillis()): ScheduleSlot? {
        val db = AppDatabase.get(ctx)
        val slots = db.getSchedules(ch.id, todayStr(nowMs))
        if (slots.isEmpty()) return null
        val h = currentHour(nowMs)
        return slots.firstOrNull { h in it.startHour until it.endHour } ?: slots.lastOrNull()
    }

    /**
     * 若角色当前处于 SLEEPING 时段，计算预计醒来的时间戳（毫秒）。
     */
    fun computeWakeUpTimeMs(ctx: Context, ch: Character, nowMs: Long = System.currentTimeMillis()): Long {
        val db = AppDatabase.get(ctx)
        val today = todayStr(nowMs)
        val slots = db.getSchedules(ch.id, today)
        val h = currentHour(nowMs)
        val cur = slots.firstOrNull { h in it.startHour until it.endHour }
        val wakeHour = if (cur != null && cur.availability == ScheduleAvailability.SLEEPING) {
            if (cur.endHour >= 24) 7 else cur.endHour
        } else {
            (h + 1).coerceAtMost(23)
        }
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.MINUTE, (2..15).random())
            set(Calendar.SECOND, 0)
            if (cur != null && cur.endHour >= 24) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
            set(Calendar.HOUR_OF_DAY, wakeHour.coerceIn(0, 23))
        }
        if (cal.timeInMillis <= nowMs) cal.add(Calendar.MINUTE, 10)
        return cal.timeInMillis
    }

    fun availabilityLabel(a: String): String = when (a) {
        ScheduleAvailability.SLEEPING -> "睡眠中"
        ScheduleAvailability.BUSY -> "忙碌中"
        else -> "空闲"
    }

    fun buildPromptInjection(slot: ScheduleSlot?): String {
        if (slot == null) return ""
        val status = availabilityLabel(slot.availability)
        val mood = if (slot.moodHint.isNotBlank()) "，状态感受：${slot.moodHint}" else ""
        return "【当前日程与状态】\n你现在（${slot.startHour}:00-${slot.endHour}:00）正在：${slot.activity}（$status$mood）。请自然结合你当下在做的事回复。\n\n"
    }

    private fun parseScheduleJson(charId: String, dateStr: String, raw: String): List<ScheduleSlot> {
        val out = mutableListOf<ScheduleSlot>()
        try {
            val s = raw.indexOf('[')
            val e = raw.lastIndexOf(']')
            if (s < 0 || e <= s) return out
            val arr = JSONArray(raw.substring(s, e + 1))
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val sh = o.optInt("start_hour", -1)
                val eh = o.optInt("end_hour", -1)
                val act = o.optString("activity", "").trim()
                if (sh < 0 || eh <= sh || act.isEmpty()) continue
                val avRaw = o.optString("availability", "FREE").trim().uppercase()
                val av = when (avRaw) {
                    ScheduleAvailability.SLEEPING, ScheduleAvailability.BUSY, ScheduleAvailability.FREE -> avRaw
                    else -> ScheduleAvailability.FREE
                }
                val mood = o.optString("mood_hint", "").trim()
                out.add(ScheduleSlot(characterId = charId, dateStr = dateStr, startHour = sh, endHour = eh, activity = act, availability = av, moodHint = mood))
            }
        } catch (ex: Exception) {
            Log.w(TAG, "parseScheduleJson failed: ${raw.take(200)}", ex)
        }
        return out.sortedBy { it.startHour }
    }
}
