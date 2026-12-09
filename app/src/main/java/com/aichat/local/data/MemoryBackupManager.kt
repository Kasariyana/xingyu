package com.aichat.local.data

import android.content.Context
import android.util.Log
import com.aichat.local.model.MemoryItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 长期记忆自动备份与恢复管理器：
 * - 按设定频率（每 6h / 12h / 24h / 72h / 168h）自动将全角色长期记忆备份到本机私有目录
 * - 自动保留最近 10 份历史快照，支持一键手动备份与从任意快照恢复
 */
object MemoryBackupManager {
    private const val TAG = "MemoryBackup"
    private val fileFmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())

    fun backupDir(ctx: Context): File = File(ctx.filesDir, "memory_backups").apply { mkdirs() }

    fun listBackups(ctx: Context): List<File> =
        backupDir(ctx).listFiles()?.filter { it.isFile && it.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun tickAutoBackup(ctx: Context) {
        if (!Prefs.memoryAutoBackupEnabled()) return
        val intervalMs = Prefs.memoryBackupIntervalHours().coerceAtLeast(1) * 3600_000L
        val last = Prefs.lastMemoryBackupAt()
        val now = System.currentTimeMillis()
        if (last > 0L && (now - last) < intervalMs) return
        backupAllMemories(ctx).onSuccess {
            Log.i(TAG, "自动备份长期记忆成功：${it.name}")
        }
    }

    fun backupAllMemories(ctx: Context): Result<File> {
        return try {
            val db = AppDatabase.get(ctx)
            val root = JSONObject()
                .put("version", 1)
                .put("backedUpAt", System.currentTimeMillis())
            val arr = JSONArray()
            var total = 0
            for (ch in db.getAllCharacters()) {
                val mems = db.getMemories(ch.id)
                for (m in mems) {
                    arr.put(
                        JSONObject()
                            .put("characterId", m.characterId)
                            .put("content", m.content)
                            .put("keywords", m.keywords)
                            .put("category", m.category)
                            .put("importance", m.importance)
                            .put("pinned", m.pinned)
                            .put("createdAt", m.createdAt)
                            .put("updatedAt", m.updatedAt)
                            .put("recallCount", m.recallCount)
                    )
                    total++
                }
            }
            root.put("count", total)
            root.put("memories", arr)

            val out = File(backupDir(ctx), "memories_${fileFmt.format(Date())}.json")
            out.writeText(root.toString(2), Charsets.UTF_8)
            Prefs.setLastMemoryBackupAt(System.currentTimeMillis())

            // 仅保留最新 10 份备份
            listBackups(ctx).drop(10).forEach { it.delete() }
            Result.success(out)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun restoreFromFile(ctx: Context, file: File): Result<String> {
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("memories") ?: return Result.failure(IllegalArgumentException("备份文件无记忆数据"))
            val db = AppDatabase.get(ctx)
            val existingByChar = HashMap<String, MutableSet<String>>()
            var added = 0
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val cid = o.optString("characterId").trim()
                val content = o.optString("content").trim()
                if (cid.isEmpty() || content.isEmpty()) continue
                val set = existingByChar.getOrPut(cid) {
                    db.getMemories(cid).map { it.content }.toMutableSet()
                }
                if (set.contains(content)) continue
                db.insertMemory(
                    MemoryItem(
                        characterId = cid,
                        content = content,
                        keywords = o.optString("keywords", ""),
                        category = o.optString("category", "事件"),
                        importance = o.optInt("importance", 5),
                        pinned = o.optBoolean("pinned", false),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                        recallCount = o.optInt("recallCount", 0)
                    )
                )
                set.add(content)
                added++
            }
            Result.success("已恢复 $added 条缺失的长期记忆（重复条目已自动跳过）")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
