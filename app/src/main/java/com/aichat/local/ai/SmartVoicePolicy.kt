package com.aichat.local.ai

import com.aichat.local.model.Character
import com.aichat.local.model.ScheduleAvailability
import com.aichat.local.model.ScheduleSlot
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * 情境智能语音回复决策引擎（零额外 Token 消耗）：
 * - 单轮严格一致：要么整轮全文字，要么整轮全语音，绝不文字语音穿插；
 * - 会话态惯性：切入语音态后保持连续 2~4 轮语音，退回打字态后进入冷却，模拟真人连续交互节奏；
 * - 物理场景护栏：结合日程（走路/做饭高概率，开会/上课/图书馆禁言）、PAD 情绪、内容特征决定。
 */
object SmartVoicePolicy {

    const val MODE_OFF = 0      // 关闭（始终文字）
    const val MODE_ALWAYS = 1   // 始终语音
    const val MODE_SMART = 2    // 智能情境随机

    private data class StickyState(
        var voiceStreakLeft: Int = 0,
        var textCooldownLeft: Int = 0,
        var lastTouchAt: Long = 0L
    )

    private val states = ConcurrentHashMap<String, StickyState>()

    private val QUIET_SCENE_KEYWORDS = listOf(
        "开会", "会议", "上课", "听课", "讲座", "图书馆", "自习", "办公", "工作汇报",
        "电影院", "看电影", "观影", "考试", "午睡", "睡觉", "入睡", "小憩"
    )

    private val VOICE_FRIENDLY_KEYWORDS = listOf(
        "走路", "散步", "通勤", "逛街", "买菜", "做饭", "做菜", "烘焙", "家务", "打扫",
        "运动", "跑步", "健身", "瑜伽", "躺床", "睡前", "泡澡", "洗澡", "吹头发",
        "骑车", "逛公园", "遛弯", "海边", "喝咖啡", "下午茶", "刷剧", "宅家"
    )

    private val MARKDOWN_LIST_REGEX = Regex("(?m)^(\\s*[-*•]|\\s*\\d+\\.)\\s+")

    /**
     * 在发送 LLM 请求前预判：本轮是否“有可能”以语音回复。
     * 若返回 true，ChatEngine 会先等完整回复再判定是否走整轮语音（不走流式文字分段，避免先发出文字气泡再穿插语音）。
     */
    fun shouldDeferStreamForVoiceCheck(ch: Character, hasTtsProvider: Boolean): Boolean {
        if (!hasTtsProvider) return false
        return ch.ttsAutoVoiceMode == MODE_ALWAYS || ch.ttsAutoVoiceMode == MODE_SMART
    }

    /**
     * 在拿到本轮完整回复文本后，决定整轮是否走语音气泡回复。
     */
    fun shouldReplyAsVoice(
        ch: Character,
        replyText: String,
        slot: ScheduleSlot?,
        hasTtsProvider: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!hasTtsProvider) return false
        when (ch.ttsAutoVoiceMode) {
            MODE_OFF -> return false
            MODE_ALWAYS -> return replyText.isNotBlank()
            MODE_SMART -> Unit
            else -> return false
        }

        // 1. 内容护栏：过短/过长/含链接/含代码/多条列表强制走文字
        if (!isContentSuitableForVoice(replyText)) return false

        // 2. 日程静音场景护栏：开会/上课/图书馆/睡眠等禁语音
        val activityDesc = slot?.activity.orEmpty()
        if (slot?.availability == ScheduleAvailability.SLEEPING) return false
        if (QUIET_SCENE_KEYWORDS.any { activityDesc.contains(it) }) return false

        // 3. 会话态惯性：超过 30 分钟视为新会话重置惯性
        val st = states.getOrPut(ch.id) { StickyState() }
        if (st.lastTouchAt > 0L && (nowMs - st.lastTouchAt) > 30 * 60_000L) {
            st.voiceStreakLeft = 0
            st.textCooldownLeft = 0
        }
        st.lastTouchAt = nowMs

        // 若正处于语音态惯性中，顺势继续发语音（保持连续多轮语音，不反复横跳）
        if (st.voiceStreakLeft > 0) {
            st.voiceStreakLeft--
            if (st.voiceStreakLeft == 0) {
                st.textCooldownLeft = when (ch.ttsAutoFreq) {
                    0 -> Random.nextInt(4, 7)
                    2 -> Random.nextInt(1, 3)
                    else -> Random.nextInt(2, 5)
                }
            }
            return true
        }

        // 若正处于打字态冷却中，保持连续打字
        if (st.textCooldownLeft > 0) {
            st.textCooldownLeft--
            return false
        }

        // 4. 综合情境打分：频率基线 + 日程场景 + PAD 情绪 + 夜间陪伴
        var prob = when (ch.ttsAutoFreq) {
            0 -> 0.12f  // 偶尔
            2 -> 0.38f  // 频繁
            else -> 0.22f // 适中
        }

        if (VOICE_FRIENDLY_KEYWORDS.any { activityDesc.contains(it) }) {
            prob += 0.30f
        } else if (slot?.availability == ScheduleAvailability.BUSY) {
            prob -= 0.08f
        }

        if (ch.padEnabled) {
            if (ch.padA > 0.35f) prob += 0.15f
            val hour = ScheduleEngine.currentHour(nowMs)
            if (hour in 21..23 && ch.padP > 0.20f && replyText.length <= 65) {
                prob += 0.10f
            }
        }

        val hit = Random.nextFloat() < prob.coerceIn(0.03f, 0.80f)
        if (hit) {
            // 切入语音态：赋予后续 1~3 轮语音惯性（总计连续 2~4 轮语音）
            st.voiceStreakLeft = when (ch.ttsAutoFreq) {
                0 -> Random.nextInt(1, 2)
                2 -> Random.nextInt(2, 4)
                else -> Random.nextInt(1, 3)
            }
        }
        return hit
    }

    /**
     * 内容护栏：判断文本是否适合口语语音播报
     */
    fun isContentSuitableForVoice(text: String): Boolean {
        val clean = text.trim()
        if (clean.length < 6 || clean.length > 100) return false
        if (clean.contains("http://") || clean.contains("https://") || clean.contains("```")) return false
        if (MARKDOWN_LIST_REGEX.findAll(clean).count() >= 2) return false
        return true
    }

    /**
     * 整轮走语音时的分段整理：
     * 真人发语音一般一口气说一条完整语音；仅当超过 100 字时在自然句末拆成最多 2 条，避免碎成多条短语音。
     */
    fun splitForVoice(text: String): List<String> {
        val clean = text.trim().replace(Regex("\\n+"), "，")
        if (clean.length <= 100) return listOf(clean)
        val mid = clean.length / 2
        val stops = charArrayOf('。', '！', '？', '!', '?', '；', ';')
        var bestPos = -1
        var bestDist = Int.MAX_VALUE
        for (i in 20 until clean.length - 15) {
            if (clean[i] in stops) {
                val dist = kotlin.math.abs(i - mid)
                if (dist < bestDist) {
                    bestDist = dist
                    bestPos = i
                }
            }
        }
        if (bestPos > 0) {
            val p1 = clean.substring(0, bestPos + 1).trim()
            val p2 = clean.substring(bestPos + 1).trim()
            if (p1.isNotEmpty() && p2.isNotEmpty()) return listOf(p1, p2)
        }
        return listOf(clean)
    }

    fun modeLabel(mode: Int): String = when (mode) {
        MODE_ALWAYS -> "始终语音"
        MODE_SMART -> "智能情境随机"
        else -> "关闭（始终文字）"
    }

    fun freqLabel(freq: Int): String = when (freq) {
        0 -> "偶尔"
        2 -> "频繁"
        else -> "适中"
    }
}
