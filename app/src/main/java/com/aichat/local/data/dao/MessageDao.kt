package com.aichat.local.data.dao

import android.content.ContentValues
import android.database.Cursor
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import org.json.JSONObject
import java.io.File

/**
 * 聊天消息表 DAO（插入、查询、按类型/链接/日期检索、删除与清空）。
 */
class MessageDao(private val db: AppDatabase) {

    fun insertMessage(msg: ChatMsg, incrementUnread: Boolean): ChatMsg {
        val cv = ContentValues().apply {
            put("character_id", msg.characterId)
            put("from_bot", if (msg.fromBot) 1 else 0)
            put("kind", msg.kind)
            put("text", msg.text)
            put("media_path", msg.mediaPath)
            put("duration_sec", msg.durationSec)
            put("file_size", msg.fileSize)
            put("quote_text", msg.quoteText)
            put("timestamp", msg.timestamp)
        }
        val rowId = db.writableDatabase.insert("messages", null, cv)
        val preview = buildPreview(msg)
        if (incrementUnread) {
            db.writableDatabase.execSQL(
                "UPDATE characters SET in_chat_list=1, last_msg_preview=?, last_msg_time=?, unread=unread+1 WHERE id=?",
                arrayOf(preview, msg.timestamp, msg.characterId)
            )
        } else {
            db.writableDatabase.execSQL(
                "UPDATE characters SET in_chat_list=1, last_msg_preview=?, last_msg_time=? WHERE id=?",
                arrayOf(preview, msg.timestamp, msg.characterId)
            )
        }
        db.bump()
        return msg.copy(id = rowId)
    }

    fun getMessages(characterId: String, limit: Int = 300): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        db.readableDatabase.query(
            "messages", null, "character_id=?", arrayOf(characterId),
            null, null, "id DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        out.reverse()
        return out
    }

    fun getMessagesAfter(characterId: String, afterId: Long): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        db.readableDatabase.query(
            "messages", null, "character_id=? AND id>? AND kind IN (0, 2)",
            arrayOf(characterId, afterId.toString()), null, null, "id ASC"
        ).use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    fun searchMessages(keyword: String, characterId: String? = null): List<ChatMsg> {
        if (keyword.isBlank()) return emptyList()
        val out = mutableListOf<ChatMsg>()
        val like = "%$keyword%"
        val sel = if (characterId != null) "character_id=? AND text LIKE ?" else "text LIKE ?"
        val args = if (characterId != null) arrayOf(characterId, like) else arrayOf(like)
        db.readableDatabase.query("messages", null, sel, args, null, null, "id DESC", "150").use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    fun getMessagesByKind(kind: Int, characterId: String? = null, limit: Int = 200): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        val sel = if (characterId != null) "character_id=? AND kind=?" else "kind=?"
        val args = if (characterId != null) arrayOf(characterId, kind.toString()) else arrayOf(kind.toString())
        db.readableDatabase.query("messages", null, sel, args, null, null, "id DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    fun getMessagesWithLinks(characterId: String? = null, limit: Int = 200): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        val sel = if (characterId != null) {
            "character_id=? AND (text LIKE '%http://%' OR text LIKE '%https://%')"
        } else {
            "text LIKE '%http://%' OR text LIKE '%https://%'"
        }
        val args = if (characterId != null) arrayOf(characterId) else null
        db.readableDatabase.query("messages", null, sel, args, null, null, "id DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    fun getMessagesInRange(startMs: Long, endMs: Long, characterId: String? = null): List<ChatMsg> {
        val out = mutableListOf<ChatMsg>()
        val sel = if (characterId != null) {
            "character_id=? AND timestamp>=? AND timestamp<?"
        } else {
            "timestamp>=? AND timestamp<?"
        }
        val args = if (characterId != null) {
            arrayOf(characterId, startMs.toString(), endMs.toString())
        } else {
            arrayOf(startMs.toString(), endMs.toString())
        }
        db.readableDatabase.query("messages", null, sel, args, null, null, "id ASC", "300").use { c ->
            while (c.moveToNext()) out.add(readMsg(c))
        }
        return out
    }

    fun getAllMessageTimestamps(characterId: String? = null): List<Long> {
        val out = mutableListOf<Long>()
        val sel = if (characterId != null) "character_id=?" else null
        val args = if (characterId != null) arrayOf(characterId) else null
        db.readableDatabase.query("messages", arrayOf("timestamp"), sel, args, null, null, null).use { c ->
            while (c.moveToNext()) out.add(c.getLong(0))
        }
        return out
    }

    fun deleteMessage(msgId: Long, characterId: String) {
        db.writableDatabase.delete("messages", "id=?", arrayOf(msgId.toString()))
        refreshLastMsg(characterId)
        db.bump()
    }

    fun clearMessages(characterId: String) {
        getMessages(characterId, 5000).forEach { m ->
            m.mediaPath?.let { p -> try { File(p).delete() } catch (_: Exception) {} }
        }
        db.writableDatabase.delete("messages", "character_id=?", arrayOf(characterId))
        val cv = ContentValues().apply {
            put("last_msg_preview", "")
            put("last_msg_time", 0L)
            put("unread", 0)
            put("last_summarized_msg_id", 0L)
        }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        db.bump()
    }

    private fun refreshLastMsg(characterId: String) {
        db.readableDatabase.query("messages", null, "character_id=?", arrayOf(characterId), null, null, "id DESC", "1").use { c ->
            val cv = ContentValues()
            if (c.moveToFirst()) {
                val m = readMsg(c)
                cv.put("last_msg_preview", buildPreview(m))
                cv.put("last_msg_time", m.timestamp)
            } else {
                cv.put("last_msg_preview", "")
                cv.put("last_msg_time", 0L)
            }
            db.writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        }
    }

    private fun buildPreview(msg: ChatMsg): String = when (msg.kind) {
        MsgKind.IMAGE -> "[图片]"
        MsgKind.VOICE -> "[语音]"
        MsgKind.FILE -> "[文件] ${msg.text}"
        MsgKind.CALL -> "[语音通话]"
        MsgKind.MUSIC -> {
            val t = try { JSONObject(msg.text).optString("title", "音乐") } catch (_: Exception) { "音乐" }
            "[音乐] $t"
        }
        MsgKind.VIDEO -> "[视频]"
        else -> msg.text.replace('\n', ' ')
    }

    private fun readMsg(c: Cursor) = ChatMsg(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
        fromBot = c.getInt(c.getColumnIndexOrThrow("from_bot")) != 0,
        kind = c.getInt(c.getColumnIndexOrThrow("kind")),
        text = c.getString(c.getColumnIndexOrThrow("text")),
        mediaPath = c.getString(c.getColumnIndexOrThrow("media_path")),
        durationSec = c.getInt(c.getColumnIndexOrThrow("duration_sec")),
        fileSize = c.getLong(c.getColumnIndexOrThrow("file_size")),
        quoteText = c.getString(c.getColumnIndexOrThrow("quote_text")),
        timestamp = c.getLong(c.getColumnIndexOrThrow("timestamp"))
    )
}
