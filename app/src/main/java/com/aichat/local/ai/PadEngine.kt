package com.aichat.local.ai

import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

data class PadState(val p: Float, val a: Float, val d: Float)

data class MoodBlockDecision(
    val blocked: Boolean,
    val contextNote: String? = null
)

/**
 * PAD 三维情绪引擎（Pleasure 愉悦度 / Arousal 唤醒度 / Dominance 支配度）：
 * - 随时间按可配置半衰期自然向角色性格基线回弹
 * - 5 档情绪影响强度（0 极弱 ~ 4 极强，默认 2 中等），内置 5 套拟人行为提示词
 * - 极端负面情绪阻断机制：模拟真人闹情绪/冷战暂时不回，支持道歉/哄人破冰与连续 2 次阻断后放行防死锁
 * - 零额外 Token：解析模型输出末尾的隐藏 [PAD:+0.08,-0.02,+0.05] 标签并按最大步长限幅防失控
 */
object PadEngine {

    private val PAD_TAG_REGEX = Regex("\\[PAD:([+-]?\\d+(?:\\.\\d+)?)\\s*,\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*,\\s*([+-]?\\d+(?:\\.\\d+)?)\\]")

    private val consecutiveBlocks = ConcurrentHashMap<String, Int>()

    private val SOOTHE_KEYWORDS = listOf(
        "对不起", "抱歉", "我错了", "错啦", "别生气", "别气了", "消消气", "别难过",
        "别不理我", "理理我", "抱抱", "哄哄", "怎么了", "原谅我", "我的错", "别冷战"
    )

    val INFLUENCE_LABELS = arrayOf(
        "极弱 · 克制理智",
        "较弱 · 含蓄内敛",
        "中等 · 真实自然（默认）",
        "较强 · 外放敏锐",
        "极强 · 高度情绪化"
    )

    private val INFLUENCE_PROMPTS = arrayOf(
        // 0: 极弱
        "情绪影响强度【极弱】：你的情绪主要停留在内心底色，非常克制理性。无论开心还是低落，回复都保持平稳、客气、自然，不要轻易甩脸子或过度激动。",
        // 1: 较弱
        "情绪影响强度【较弱】：你的情绪只会轻微流露在措辞细节里——开心时语气柔和一点，累或不开心时稍微简短几句，但整体仍保持分寸和礼貌。",
        // 2: 中等（默认）
        "情绪影响强度【中等】：像微信里真实的熟人一样自然表达情绪：开心时松弛话多、爱接梗；疲惫低落时话少、提不起劲；被惹生气或委屈时会带点小脾气、语气变冷或轻怼几句，对方好好哄或解释后也会慢慢软下来。",
        // 3: 较强
        "情绪影响强度【较强】：当下情绪会明显主导你的语气、长度和态度：开心时热情爱分享、语调上扬；烦躁、生气或委屈时会直白地冷脸、敷衍（比如只回几个字）、反呛或表达不满，需要对方认真安抚才会缓和。",
        // 4: 极强
        "情绪影响强度【极强】：你的回复高度受当下情绪支配，喜怒哀乐极其鲜明直接：极度开心时话密黏人、情绪高涨；极度愤怒、委屈或崩溃时会直接发火、冷淡拒人、爱答不理，绝不委屈自己装客气。"
    )

    fun influenceLabel(level: Int): String = INFLUENCE_LABELS[level.coerceIn(0, 4)]

    fun currentPad(ch: Character, nowMs: Long = System.currentTimeMillis()): PadState =
        computeDecayedPad(ch, nowMs, Prefs.padDecayHours())

    internal fun computeDecayedPad(ch: Character, nowMs: Long, halfLifeHours: Float): PadState {
        if (ch.padUpdatedAt <= 0L) return PadState(ch.padBaseP, ch.padBaseA, ch.padBaseD)
        val hours = ((nowMs - ch.padUpdatedAt).coerceAtLeast(0L)) / (3600.0 * 1000.0)
        val halfLife = halfLifeHours.coerceAtLeast(0.5f).toDouble()
        val factor = exp(-ln(2.0) * hours / halfLife).toFloat().coerceIn(0f, 1f)
        val p = ch.padBaseP + (ch.padP - ch.padBaseP) * factor
        val a = ch.padBaseA + (ch.padA - ch.padBaseA) * factor
        val d = ch.padBaseD + (ch.padD - ch.padBaseD) * factor
        return PadState(p.coerceIn(-1f, 1f), a.coerceIn(-1f, 1f), d.coerceIn(-1f, 1f))
    }

    fun describeLabel(s: PadState): String = when {
        s.p >= 0.45f && s.a >= 0.30f -> "开心兴奋"
        s.p >= 0.35f && s.a < 0.30f && s.a >= -0.25f -> "轻松愉悦"
        s.p >= 0.35f && s.a < -0.25f -> "慵懒惬意"
        s.p <= -0.62f && s.a >= 0.25f && s.d >= 0.0f -> "气炸冷战"
        s.p <= -0.62f && s.d < 0.0f -> "极度委屈"
        s.p <= -0.35f && s.a >= 0.30f && s.d >= 0.0f -> "烦躁生气"
        s.p <= -0.35f && s.a >= 0.30f && s.d < 0.0f -> "焦虑紧张"
        s.p <= -0.35f && s.a < 0.30f && s.d < 0.0f -> "委屈低落"
        s.p <= -0.35f && s.a < 0.30f -> "冷淡疲惫"
        s.a >= 0.45f -> "好奇激动"
        s.a <= -0.40f -> "困倦平静"
        else -> "平和自然"
    }

    fun formatBrief(ch: Character): String {
        val s = currentPad(ch)
        return String.format("%s (P=%.2f, A=%.2f, D=%.2f)", describeLabel(s), s.p, s.a, s.d)
    }

    fun buildPromptInjection(ch: Character): String {
        val s = currentPad(ch)
        val label = describeLabel(s)
        val maxStep = Prefs.padMaxStep()
        val level = Prefs.padInfluenceLevel(ch.id)
        val levelGuide = INFLUENCE_PROMPTS[level]
        return buildString {
            append("【当前 PAD 情绪状态】\n")
            append(String.format("情绪：%s（愉悦度 P=%.2f，唤醒度 A=%.2f，支配度 D=%.2f；范围 -1.0~+1.0）。\n", label, s.p, s.a, s.d))
            append(levelGuide).append("（不要在回复里直接说出 PAD 数值）。\n")
            append(String.format("在全部回复的最后一行，请附加情绪变化标签 `[PAD:ΔP,ΔA,ΔD]`（每项幅度控制在 -%.2f~+%.2f，无明显波动填 `[PAD:0,0,0]`），系统会自动隐藏该标签。\n\n", maxStep, maxStep))
        }
    }

    /**
     * 极端负面情绪阻断判定（模拟真人闹情绪/冷战暂时不回消息）：
     * - 仅在开启情绪阻断、档位 ≥ 2 且当前愉悦度极低（P <= -0.62）时触发
     * - 用户发送明确道歉/哄人/关心话语时立即破冰不阻断，并小幅安抚回升愉悦度
     * - 最多连续阻断 2 条，第 3 条必定放行并附带“刚冷战完勉强开口”的语境，避免死锁
     */
    fun evaluateMoodBlock(db: AppDatabase, ch: Character, userText: String): MoodBlockDecision {
        if (!ch.padEnabled || !Prefs.padMoodBlockEnabled(ch.id)) {
            consecutiveBlocks.remove(ch.id)
            return MoodBlockDecision(false)
        }
        val level = Prefs.padInfluenceLevel(ch.id)
        if (level < 2) {
            consecutiveBlocks.remove(ch.id)
            return MoodBlockDecision(false)
        }
        val cur = currentPad(ch)
        if (cur.p > -0.62f) {
            consecutiveBlocks.remove(ch.id)
            return MoodBlockDecision(false)
        }

        val prevBlocked = consecutiveBlocks[ch.id] ?: 0
        val isSoothing = SOOTHE_KEYWORDS.any { userText.contains(it) }
        if (isSoothing) {
            consecutiveBlocks.remove(ch.id)
            db.updatePadState(ch.id, (cur.p + 0.14f).coerceAtMost(1f), (cur.a - 0.08f).coerceAtLeast(-1f), cur.d)
            val note = if (prevBlocked > 0) {
                "【情绪破冰】你刚才因为非常生气/委屈故意没回消息，现在对方主动道歉哄你了，你虽然还有点别扭和余怒，但终于开口回应了。"
            } else {
                "【情绪安抚】你正非常不高兴，但对方在主动哄你/道歉，语气可以略微松动一点，但别一秒变脸。"
            }
            return MoodBlockDecision(false, note)
        }

        if (prevBlocked >= 2) {
            consecutiveBlocks.remove(ch.id)
            return MoodBlockDecision(
                false,
                "【闹情绪后开口】你刚才实在太生气/委屈，故意冷落没回对方前几条消息；现在看对方一直在发，终于忍不住冷淡或气鼓鼓地简短回一句。"
            )
        }

        val blockProb = when (level) {
            2 -> 0.45f
            3 -> 0.65f
            else -> 0.80f
        }
        if (Random.nextFloat() < blockProb) {
            consecutiveBlocks[ch.id] = prevBlocked + 1
            return MoodBlockDecision(true)
        }
        consecutiveBlocks.remove(ch.id)
        return MoodBlockDecision(false)
    }

    /**
     * 从模型回复中剥离 [PAD:...] 标签，并按全局步长上限平滑更新数据库中的 PAD 值。
     */
    fun extractAndApply(db: AppDatabase, ch: Character, rawText: String): String {
        val m = PAD_TAG_REGEX.find(rawText)
        val cleaned = PAD_TAG_REGEX.replace(rawText, "").trim()
        if (m != null && ch.padEnabled) {
            val maxStep = Prefs.padMaxStep()
            val dp = (m.groupValues[1].toFloatOrNull() ?: 0f).coerceIn(-maxStep, maxStep)
            val da = (m.groupValues[2].toFloatOrNull() ?: 0f).coerceIn(-maxStep, maxStep)
            val dd = (m.groupValues[3].toFloatOrNull() ?: 0f).coerceIn(-maxStep, maxStep)
            val cur = currentPad(ch)
            db.updatePadState(ch.id, cur.p + dp, cur.a + da, cur.d + dd)
        }
        return cleaned
    }

    /**
     * 睡眠中被用户强行叫醒时的情绪反馈：轻微不悦 + 唤醒度上升
     */
    fun applyWakeUpEffect(db: AppDatabase, ch: Character) {
        if (!ch.padEnabled) return
        val cur = currentPad(ch)
        db.updatePadState(ch.id, cur.p - 0.12f, cur.a + 0.25f, cur.d - 0.05f)
    }
}
