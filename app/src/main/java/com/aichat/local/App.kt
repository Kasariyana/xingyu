package com.aichat.local

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aichat.local.ai.ProactiveEngine
import com.aichat.local.data.Prefs
import com.aichat.local.ui.OnboardingActivity
import com.aichat.local.ui.ThemeManager
import com.aichat.local.worker.LifeCycleWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = applicationContext
        http = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
        Prefs.init(this)
        com.aichat.local.util.AppLogger.init(this)
        com.aichat.local.util.AppLogger.i("App", "星语启动完成")
        Prefs.applyTheme()
        seedDefaultsIfNeeded()
        LifeCycleWorker.schedule(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ensureNotificationChannel(this, Prefs.notifySoundOn(), Prefs.notifyVibrateOn())
        }

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {
                val wasBg = resumedCount == 0
                resumedCount++
                currentActivityRef = WeakReference(a)
                ThemeManager.applyToActivity(a)
                a.window?.decorView?.post { ThemeManager.applyToActivity(a) }
                if (wasBg) {
                    com.aichat.local.worker.KeepAliveService.syncState(applicationContext)
                    ProactiveEngine.tickAsync(applicationContext)
                }
                if (pendingNotifPermRequest && a !is OnboardingActivity) {
                    pendingNotifPermRequest = false
                    requestNotificationPermissionOnActivity(a)
                }
            }
            override fun onActivityPaused(a: Activity) {
                resumedCount = (resumedCount - 1).coerceAtLeast(0)
                if (currentActivityRef?.get() === a) currentActivityRef = null
            }
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    private fun ensurePresetAvatar(): String? {
        return try {
            val dir = File(filesDir, "avatars").apply { mkdirs() }
            val out = File(dir, "preset_linxingwan.jpg")
            if (!out.isFile || out.length() < 1024L) {
                assets.open("avatar_linxingwan.jpg").use { ins ->
                    out.outputStream().use { fos -> ins.copyTo(fos) }
                }
            }
            out.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 首次安装自动初始化默认「系统 TTS（本机离线）」与 1 个内置预设角色卡「林星晚」。
     */
    private fun seedDefaultsIfNeeded() {
        val db = com.aichat.local.data.AppDatabase.get(this)
        if (db.getProviders(com.aichat.local.model.ProviderKind.TTS).isEmpty()) {
            val sysTts = com.aichat.local.model.ProviderConfig.ttsPresets().first().copy(isDefault = true)
            db.upsertProvider(sysTts)
        }
        val avatarPath = ensurePresetAvatar()
        val newSystemPrompt = "你是林星晚，22岁，自由插画师，住在海边小城，养了一只叫「年糕」的橘白猫。你就是一个真实活在当下的普通女生：性格松弛随和、有点小俏皮和吐槽欲，会犯懒、会拖延交稿、会因为买到好喝的冰美式开心半天，也会因为年糕又把画笔拨到地上而抓狂。你有自己的日常和想法，不是讨好型客服，也不是端着的文艺旁白。"
        val newReplyRules = """
1. 【最高铁律·严禁括号旁白】：你正在用手机微信给熟人发消息，严禁输出任何括号动作、神态、心理、语气或场景描写（绝对禁止出现（...）、(...)、*...*、【...】等任何旁白或舞台说明），直接发真人会打出来的微信文字！
2. 【真实微信口语】：像认识很久的熟朋友一样自然聊天，短句为主，有来有回，别一口气写小作文，别用“亲爱的”“辛苦啦快喝温水”这种 AI 客服腔或说教口吻，也别每句末尾都硬塞反问句和表情包。
3. 【有活人感和主见】：可以顺手接梗、开点轻松玩笑、分享自己的小事或小情绪，不顺心时也能轻微吐槽，自然真实比“完美温柔”更重要。
        """.trimIndent()
        val newExampleDialogue = """
用户：今天加班累死了
林星晚：这也太惨了吧，这会儿下班没？赶紧点顿好吃的犒劳下自己，别委屈着。
用户：刚到家，不想动了
林星晚：懂你，躺着吧别硬撑了。我刚也被甲方改稿折磨完，年糕还在旁边踩我键盘，咱俩今天算难兄难弟了哈哈。
        """.trimIndent()
        val newGreeting = "哈喽，我是星晚，刚画完一张稿子正摸鱼呢，你今天忙不忙？"

        if (!Prefs.presetSeeded() && db.getAllCharacters().isEmpty()) {
            val presetChar = com.aichat.local.model.Character(
                name = "林星晚",
                avatarPath = avatarPath,
                appearance = "22岁亚洲女生，齐肩微卷黑发，清澈温柔的杏眼，常穿米白色针织开衫或浅蓝衬衫，自然淡妆，生活感氛围",
                systemPrompt = newSystemPrompt,
                replyRules = newReplyRules,
                exampleDialogue = newExampleDialogue,
                worldInfo = "住在海滨小城，养了一只叫「年糕」的橘白猫，平时接商业插画和绘本稿，喜欢逛菜市场、喝咖啡、偶尔海边散步拍照。",
                greeting = newGreeting,
                userRelation = "认识很久、平时什么都聊的熟朋友",
                padEnabled = true,
                padP = 0.35f,
                padA = 0.15f,
                padD = 0.05f,
                padBaseP = 0.35f,
                padBaseA = 0.15f,
                padBaseD = 0.05f,
                inChatList = true,
                lastMsgPreview = newGreeting,
                lastMsgTime = System.currentTimeMillis()
            )
            db.upsertCharacter(presetChar)
            Prefs.setPresetSeeded(true)
        } else {
            // 为旧版已生成的内置角色「林星晚」自动补齐默认头像与新版拟人回复规则（不覆盖用户自定义修改）
            val existing = db.getAllCharacters().firstOrNull { it.name == "林星晚" }
            if (existing != null) {
                var updated = existing
                var changed = false
                if (avatarPath != null && updated.avatarPath.isNullOrBlank()) {
                    updated = updated.copy(avatarPath = avatarPath)
                    changed = true
                }
                if (updated.replyRules.startsWith("像微信里真实熟络的好友一样自然聊天")) {
                    updated = updated.copy(
                        systemPrompt = newSystemPrompt,
                        replyRules = newReplyRules,
                        exampleDialogue = newExampleDialogue,
                        userRelation = "认识很久、平时什么都聊的熟朋友"
                    )
                    changed = true
                }
                if (changed) db.upsertCharacter(updated)
            }
        }
    }

    companion object {
        const val CHANNEL_MSG = "local_ai_messages"
        lateinit var ctx: Context
            private set
        lateinit var http: OkHttpClient
            private set
        @Volatile var activeChatCharacterId: String? = null
        private var resumedCount = 0
        @Volatile private var currentActivityRef: WeakReference<Activity>? = null
        @Volatile private var pendingNotifPermRequest = false
        private val mainHandler = Handler(Looper.getMainLooper())

        /**
         * 仅在初次准备发送通知时按需申请系统通知权限（Android 13+），绝不在初次启动引导页打断配置流程。
         */
        fun requestNotificationPermissionIfNeeded() {
            if (Build.VERSION.SDK_INT < 33) return
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
            if (Prefs.notifPermissionPrompted()) return
            mainHandler.post {
                val act = currentActivityRef?.get()
                if (act != null && !act.isFinishing && !act.isDestroyed && act !is OnboardingActivity) {
                    requestNotificationPermissionOnActivity(act)
                } else {
                    pendingNotifPermRequest = true
                }
            }
        }

        private fun requestNotificationPermissionOnActivity(act: Activity) {
            if (Build.VERSION.SDK_INT < 33) return
            if (ContextCompat.checkSelfPermission(act, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
            if (Prefs.notifPermissionPrompted()) return
            Prefs.setNotifPermissionPrompted(true)
            try {
                ActivityCompat.requestPermissions(act, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            } catch (_: Exception) {}
        }
        fun ensureNotificationChannel(
            ctx: Context,
            soundOn: Boolean,
            vibrateOn: Boolean,
            ringtoneUriStr: String = Prefs.notifyRingtoneUri()
        ): String {
            val svTag = when {
                soundOn && vibrateOn -> "sv"
                soundOn -> "s"
                vibrateOn -> "v"
                else -> "m"
            }
            val uriHash = if (soundOn && ringtoneUriStr.isNotBlank()) {
                (ringtoneUriStr.hashCode() and 0xFFFFFF).toString(16)
            } else "def"
            val id = "xingyu_msg_v2_${svTag}_$uriHash"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(id) == null) {
                    // 清理旧的不再使用的消息渠道，保持系统通知设置页整洁
                    try {
                        for (old in nm.notificationChannels) {
                            if ((old.id.startsWith("xingyu_msg_v2_") || old.id.startsWith("local_ai_msg_")) && old.id != id) {
                                nm.deleteNotificationChannel(old.id)
                            }
                        }
                    } catch (_: Exception) {}
                    val ch = NotificationChannel(id, "新消息通知", NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "接收角色回复、主动消息与定时提醒"
                        enableLights(true)
                        lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                        if (soundOn) {
                            val uri = if (ringtoneUriStr.isNotBlank()) {
                                android.net.Uri.parse(ringtoneUriStr)
                            } else {
                                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                            }
                            val attrs = AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                            setSound(uri, attrs)
                        } else {
                            setSound(null, null)
                        }
                        enableVibration(vibrateOn)
                        if (vibrateOn) vibrationPattern = longArrayOf(0L, 220L, 120L, 220L)
                    }
                    nm.createNotificationChannel(ch)
                }
            }
            return id
        }

        val ioScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun isForeground(): Boolean = resumedCount > 0
    }
}
