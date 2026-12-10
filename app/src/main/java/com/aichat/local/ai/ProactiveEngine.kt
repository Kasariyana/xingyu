package com.aichat.local.ai

import android.content.Context
import android.util.Log
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ScheduleAvailability
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * 主动对话与后台生命周期巡检引擎：
 * 1. 处理已到期的延迟回复队列（忙碌延迟到期 / 睡眠醒来统一回复）
 * 2. 为开启日程的角色自动确保今日日程已生成
 * 3. 对开启主动对话的角色执行零 Token 本地防护（免打扰时段 / 睡眠状态 / 冷却时间 / 每日上限 / 意愿概率），
 *    命中后综合记忆 + PAD 情绪 + 当前日程由 LLM 决策发言（可输出 [SKIP] 放弃打扰）。
 */
object ProactiveEngine {
    private const val TAG = "ProactiveEngine"
    private val bgExec = Executors.newSingleThreadExecutor()
    private val tickRunning = AtomicBoolean(false)

    fun isInDnd(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!Prefs.dndEnabled()) return false
        val h = ScheduleEngine.currentHour(nowMs)
        val start = Prefs.dndStartHour()
        val end = Prefs.dndEndHour()
        return if (start <= end) {
            h in start until end
        } else {
            h >= start || h < end
        }
    }

    fun tickAsync(ctx: Context) {
        val appCtx = ctx.applicationContext
        bgExec.execute { tickBlocking(appCtx) }
    }

    fun tickBlocking(ctx: Context) {
        if (!tickRunning.compareAndSet(false, true)) return
        try {
            tickBlockingInner(ctx)
        } finally {
            tickRunning.set(false)
        }
    }

    private fun tickBlockingInner(ctx: Context) {
        val db = AppDatabase.get(ctx)
        val now = System.currentTimeMillis()

        // 0. 投递所有已到点的定时提醒（Skills 定时提醒） & 长期记忆自动备份检查
        SkillEngine.deliverDueReminders(ctx)
        com.aichat.local.data.MemoryBackupManager.tickAutoBackup(ctx)

        // 1. 先处理已到期的延迟回复（忙碌延迟 / 睡醒回复）
        val due = db.getDuePendingReplies(now)
        for (item in due) {
            db.clearPendingReply(item.characterId)
            ChatEngine.triggerDelayedReplyBlocking(ctx, item.characterId, item.reason)
        }

        // 2. 巡检所有角色：补齐今日日程 + 判断主动对话
        val today = ScheduleEngine.todayStr(now)
        val chars = db.getAllCharacters()
        for (ch in chars) {
            if (ch.scheduleEnabled) {
                ScheduleEngine.ensureTodaySchedule(ctx, ch, forceRegen = false)
            }
            val slot = if (ch.scheduleEnabled) ScheduleEngine.getCurrentSlot(ctx, ch, now) else null
            val isSleeping = slot?.availability == ScheduleAvailability.SLEEPING

            // 睡前 / 跨日日终长期记忆自动总结（不跨天）
            MemoryEngine.summarizeAtBedtimeIfNeeded(ctx, ch, isSleeping)

            if (!ch.proactiveEnabled) continue
            if (isInDnd(now)) continue
            if (isSleeping) continue

            val sentToday = if (ch.proactiveSentDate == today) ch.proactiveSentToday else 0
            if (sentToday >= ch.proactiveDailyLimit.coerceAtLeast(1)) continue

            val cooldownMs = ch.proactiveCooldownMin.coerceAtLeast(15) * 60_000L
            val lastTouch = maxOf(ch.lastMsgTime, ch.lastProactiveAt)
            if (lastTouch > 0L && (now - lastTouch) < cooldownMs) continue

            val prob = when (ch.proactiveLevel) {
                0 -> 0.25f
                2 -> 0.80f
                else -> 0.50f
            }
            if (Random.nextFloat() > prob) continue

            triggerProactiveOnce(ctx, ch, force = false)
        }

        // 3. 巡检角色主动发朋友圈
        MomentsEngine.tickCharacters(ctx)
    }

    /**
     * 触发单次主动对话（force=true 用于用户在设置里“立即测试一次主动对话”）
     */
    fun triggerProactiveOnce(ctx: Context, ch: Character, force: Boolean): Result<String> {
        val db = AppDatabase.get(ctx)
        val fresh = db.getCharacter(ch.id) ?: return Result.failure(IllegalStateException("角色不存在"))
        val llm = ScheduleEngine.resolveProactiveLlm(db, fresh)
            ?: return Result.failure(IllegalStateException("请先配置至少一个 LLM 供应商"))

        val today = ScheduleEngine.todayStr()
        val slot = if (fresh.scheduleEnabled) {
            ScheduleEngine.ensureTodaySchedule(ctx, fresh, forceRegen = false)
            ScheduleEngine.getCurrentSlot(ctx, fresh)
        } else null

        val result = ChatEngine.runProactiveTurnBlocking(ctx, fresh, llm, slot, force)
        if (result.isSuccess && result.getOrNull() != "[SKIP]") {
            db.recordProactiveSent(fresh.id, today)
            Log.i(TAG, "[${fresh.name}] 已发送一条主动消息")
        }
        return result
    }
}
