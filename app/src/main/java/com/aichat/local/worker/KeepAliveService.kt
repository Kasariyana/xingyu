package com.aichat.local.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.aichat.local.R
import com.aichat.local.ai.ChatEngine
import com.aichat.local.ai.ProactiveEngine
import com.aichat.local.ai.SkillEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.ui.MainActivity
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * 后台常驻保活前台服务：
 * - 以低优先级静默常驻通知保持进程在切后台后不被系统立即挂起
 * - 每 60 秒精准检查到期延迟回复与定时提醒；每 10 分钟执行完整主动对话/日程/星圈巡检
 */
class KeepAliveService : Service() {

    private var scheduler: ScheduledExecutorService? = null
    private var lastFullTickMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        scheduler = Executors.newSingleThreadScheduledExecutor().apply {
            scheduleWithFixedDelay({
                try {
                    val now = System.currentTimeMillis()
                    // 1. 高频精准投递：到期提醒与忙碌/睡醒延迟回复
                    SkillEngine.deliverDueReminders(applicationContext)
                    val db = AppDatabase.get(applicationContext)
                    val due = db.getDuePendingReplies(now)
                    for (item in due) {
                        db.clearPendingReply(item.characterId)
                        ChatEngine.triggerDelayedReplyBlocking(applicationContext, item.characterId, item.reason)
                    }
                    // 2. 每 10 分钟执行一次完整生命周期巡检（日程、主动消息、睡前记忆、星圈）
                    if (now - lastFullTickMs >= 10 * 60_000L) {
                        lastFullTickMs = now
                        ProactiveEngine.tickBlocking(applicationContext)
                    }
                } catch (_: Exception) {}
            }, 15, 60, TimeUnit.SECONDS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.keepAliveEnabled()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForegroundCompat()
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        try { scheduler?.shutdownNow() } catch (_: Exception) {}
        scheduler = null
    }

    private fun startForegroundCompat() {
        val chId = ensureKeepAliveChannel(this)
        val pi = PendingIntent.getActivity(
            this, 1001,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif: Notification = NotificationCompat.Builder(this, chId)
            .setSmallIcon(R.drawable.ic_launcher_app)
            .setContentTitle("星语正在后台运行")
            .setContentText("保持消息接收、定时提醒与角色陪伴在线")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(pi)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (_: Exception) {}
    }

    companion object {
        private const val NOTIF_ID = 1099
        private const val CHANNEL_ID = "xingyu_keepalive_v1"

        private fun ensureKeepAliveChannel(ctx: Context): String {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val ch = NotificationChannel(CHANNEL_ID, "后台保活运行状态", NotificationManager.IMPORTANCE_MIN).apply {
                        description = "用于在后台持续接收消息与定时提醒（静默无打扰）"
                        setShowBadge(false)
                        setSound(null, null)
                        enableVibration(false)
                    }
                    nm.createNotificationChannel(ch)
                }
            }
            return CHANNEL_ID
        }

        fun syncState(ctx: Context) {
            val appCtx = ctx.applicationContext
            val intent = Intent(appCtx, KeepAliveService::class.java)
            if (Prefs.keepAliveEnabled()) {
                try {
                    ContextCompat.startForegroundService(appCtx, intent)
                } catch (_: Exception) {}
            } else {
                try {
                    appCtx.stopService(intent)
                } catch (_: Exception) {}
            }
        }
    }
}
