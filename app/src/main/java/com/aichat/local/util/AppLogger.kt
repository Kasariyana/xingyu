package com.aichat.local.util

import android.content.Context
import android.util.Log
import com.aichat.local.data.Prefs
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 本机分级日志引擎：
 * - 支持 DEBUG(0) / INFO(1) / WARN(2) / ERROR(3) / OFF(4) 五档级别可配置
 * - 按自然日滚动存储（filesDir/logs/xingyu_yyyy-MM-dd.log），自动清理 7 天前旧日志
 * - 自动脱敏 API Key，异步单线程写入不阻塞业务
 */
object AppLogger {

    const val LEVEL_DEBUG = 0
    const val LEVEL_INFO = 1
    const val LEVEL_WARN = 2
    const val LEVEL_ERROR = 3
    const val LEVEL_OFF = 4

    val LEVEL_LABELS = arrayOf(
        "DEBUG（最详细 · 调试用）",
        "INFO（常规 · 默认推荐）",
        "WARN（仅警告与错误）",
        "ERROR（仅错误）",
        "关闭日志记录"
    )

    private const val RETENTION_DAYS = 7L
    private val exec = Executors.newSingleThreadExecutor()
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val keyMaskRegex = Regex("(sk-[A-Za-z0-9_\\-]{6})[A-Za-z0-9_\\-]+")

    @Volatile private var appCtx: Context? = null
    @Volatile private var lastPrunedDay: String = ""

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        exec.execute { pruneOldLogsLocked() }
    }

    fun levelShortName(level: Int): String = when (level) {
        LEVEL_DEBUG -> "DEBUG"
        LEVEL_INFO -> "INFO"
        LEVEL_WARN -> "WARN"
        LEVEL_ERROR -> "ERROR"
        else -> "OFF"
    }

    fun d(tag: String, msg: String) = log(LEVEL_DEBUG, tag, msg)
    fun i(tag: String, msg: String) = log(LEVEL_INFO, tag, msg)
    fun w(tag: String, msg: String) = log(LEVEL_WARN, tag, msg)
    fun e(tag: String, msg: String, tr: Throwable? = null) {
        val full = if (tr != null) "$msg | ${tr.javaClass.simpleName}: ${tr.message}" else msg
        log(LEVEL_ERROR, tag, full)
    }

    fun log(level: Int, tag: String, msg: String) {
        val safeMsg = maskSecrets(msg)
        when (level) {
            LEVEL_DEBUG -> Log.d("XY/$tag", safeMsg)
            LEVEL_INFO -> Log.i("XY/$tag", safeMsg)
            LEVEL_WARN -> Log.w("XY/$tag", safeMsg)
            LEVEL_ERROR -> Log.e("XY/$tag", safeMsg)
        }
        val minLevel = try { Prefs.logLevel() } catch (_: Exception) { LEVEL_INFO }
        if (minLevel >= LEVEL_OFF || level < minLevel) return
        val ctx = appCtx ?: return
        val now = System.currentTimeMillis()
        val line = "${timeFmt.format(Date(now))} [${levelShortName(level)}] [$tag] $safeMsg\n"
        exec.execute {
            try {
                val today = dayFmt.format(Date(now))
                if (today != lastPrunedDay) {
                    pruneOldLogsLocked()
                    lastPrunedDay = today
                }
                val dir = logDir(ctx)
                val f = File(dir, "xingyu_$today.log")
                FileOutputStream(f, true).use { it.write(line.toByteArray(Charsets.UTF_8)) }
            } catch (_: Exception) {}
        }
    }

    fun logDir(ctx: Context): File = File(ctx.filesDir, "logs").apply { mkdirs() }

    fun listLogDates(ctx: Context): List<String> {
        val dir = logDir(ctx)
        return dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("xingyu_") && it.name.endsWith(".log") }
            ?.map { it.name.removePrefix("xingyu_").removeSuffix(".log") }
            ?.sortedDescending()
            ?: emptyList()
    }

    fun readLogLines(ctx: Context, dateStr: String, maxLines: Int = 800): List<String> {
        val f = File(logDir(ctx), "xingyu_$dateStr.log")
        if (!f.exists()) return emptyList()
        return try {
            val all = f.readLines(Charsets.UTF_8)
            if (all.size > maxLines) all.takeLast(maxLines) else all
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clearAllLogs(ctx: Context) {
        try {
            logDir(ctx).listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {}
    }

    fun totalSizeText(ctx: Context): String {
        val bytes = logDir(ctx).listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
        return TimeUtil.formatSize(bytes)
    }

    private fun pruneOldLogsLocked() {
        val ctx = appCtx ?: return
        val cutoff = System.currentTimeMillis() - RETENTION_DAYS * 24L * 3600L * 1000L
        val dir = logDir(ctx)
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.endsWith(".log")) {
                val datePart = f.name.removePrefix("xingyu_").removeSuffix(".log")
                val parsedMs = try { dayFmt.parse(datePart)?.time } catch (_: Exception) { null }
                val refTime = parsedMs ?: f.lastModified()
                if (refTime < cutoff) {
                    f.delete()
                }
            }
        }
    }

    private fun maskSecrets(s: String): String =
        keyMaskRegex.replace(s) { "${it.groupValues[1]}***" }
}
