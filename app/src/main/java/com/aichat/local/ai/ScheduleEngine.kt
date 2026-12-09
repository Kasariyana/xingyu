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

    fun resolveScheduleLlm(db: AppDatabase, ch: Character): ProviderConfig? {
        val charPid = Prefs.characterScheduleProviderId(ch.id)
        if (charPid.isNotBlank()) db.resolveProviderSpec(charPid)?.let { return it }
        val globalPid = Prefs.scheduleProviderId()
        if (globalPid.isNotBlank()) db.resolveProviderSpec(globalPid)?.let { return it }
        return ChatEngine.resolveLlm(db, ch)
    }

    fun resolveProactiveLlm(db: AppDatabase, ch: Character): ProviderConfig? {
        val pid = Prefs.proactiveProviderId()
        if (pid.isNotBlank()) db.resolveProviderSpec(pid)?.let { return it }
        return ChatEngine.resolveLlm(db, ch)
    }

    fun resolveLifeLlm(db: AppDatabase, ch: Character): ProviderConfig? = resolveProactiveLlm(db, ch)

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
        val llm = resolveScheduleLlm(db, ch)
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

        val sysPrompt = Prefs.schedulePrompt(ch.id).replace("{my_name}", myName)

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
