package com.aichat.local.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.aichat.local.ai.ProactiveEngine
import java.util.concurrent.Executors

/**
 * 精准定时唤醒与开机恢复接收器：
 * - 配合 AlarmManager.setAndAllowWhileIdle 在 Doze 休眠模式下也能准时唤醒投递延迟回复与定时提醒
 */
class WakeupReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        val action = intent?.action.orEmpty()
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            LifeCycleWorker.schedule(appCtx)
        }
        val pending = goAsync()
        exec.execute {
            try {
                ProactiveEngine.tickBlocking(appCtx)
            } catch (_: Exception) {
            } finally {
                try { pending.finish() } catch (_: Exception) {}
            }
        }
    }

    companion object {
        const val ACTION_WAKEUP = "com.aichat.local.ACTION_WAKEUP"
        private val exec = Executors.newSingleThreadExecutor()

        fun scheduleAt(ctx: Context, triggerAtMs: Long, requestCode: Int = 2001) {
            try {
                val appCtx = ctx.applicationContext
                val am = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(appCtx, WakeupReceiver::class.java).setAction(ACTION_WAKEUP)
                val pi = PendingIntent.getBroadcast(
                    appCtx,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val target = triggerAtMs.coerceAtLeast(System.currentTimeMillis() + 5_000L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, target, pi)
                }
            } catch (_: Exception) {}
        }
    }
}
