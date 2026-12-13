package com.aichat.local.data.dao

import android.content.ContentValues
import android.database.Cursor
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.MomentComment
import com.aichat.local.model.MomentPost
import org.json.JSONArray

/**
 * 星圈动态与评论表 DAO。
 */
class MomentsDao(private val db: AppDatabase) {

    fun recordMomentSent(characterId: String, dateStr: String, nowMs: Long = System.currentTimeMillis()) {
        val ch = db.getCharacter(characterId) ?: return
        val nextCnt = if (ch.momentsSentDate == dateStr) ch.momentsSentToday + 1 else 1
        val cv = ContentValues().apply {
            put("moments_sent_today", nextCnt)
            put("moments_sent_date", dateStr)
            put("last_moment_at", nowMs)
        }
        db.writableDatabase.update("characters", cv, "id=?", arrayOf(characterId))
        db.bump()
    }

    fun insertMoment(post: MomentPost): MomentPost {
        val likesArr = JSONArray().apply { post.likes.forEach { put(it) } }
        val cv = ContentValues().apply {
            put("author_id", post.authorId)
            put("author_name", post.authorName)
            put("author_avatar", post.authorAvatar)
            put("text", post.text)
            put("image_path", post.imagePath)
            put("likes_json", likesArr.toString())
            put("created_at", post.createdAt)
        }
        val id = db.writableDatabase.insert("moments", null, cv)
        db.bump()
        return post.copy(id = id)
    }

    fun getMoments(limit: Int = 100): List<MomentPost> {
        val out = mutableListOf<MomentPost>()
        db.readableDatabase.query("moments", null, null, null, null, null, "id DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out.add(readMoment(c))
        }
        return out
    }

    fun getMoment(id: Long): MomentPost? {
        db.readableDatabase.query("moments", null, "id=?", arrayOf(id.toString()), null, null, null).use { c ->
            if (c.moveToFirst()) return readMoment(c)
        }
        return null
    }

    fun toggleMomentLike(momentId: Long, likerName: String): Boolean {
        val m = getMoment(momentId) ?: return false
        val list = m.likes.toMutableList()
        val added = if (list.contains(likerName)) {
            list.remove(likerName)
            false
        } else {
            list.add(likerName)
            true
        }
        val arr = JSONArray().apply { list.forEach { put(it) } }
        val cv = ContentValues().apply { put("likes_json", arr.toString()) }
        db.writableDatabase.update("moments", cv, "id=?", arrayOf(momentId.toString()))
        db.bump()
        return added
    }

    fun addMomentLike(momentId: Long, likerName: String) {
        val m = getMoment(momentId) ?: return
        if (m.likes.contains(likerName)) return
        val arr = JSONArray().apply {
            m.likes.forEach { put(it) }
            put(likerName)
        }
        val cv = ContentValues().apply { put("likes_json", arr.toString()) }
        db.writableDatabase.update("moments", cv, "id=?", arrayOf(momentId.toString()))
        db.bump()
    }

    fun deleteMoment(momentId: Long) {
        db.writableDatabase.delete("moment_comments", "moment_id=?", arrayOf(momentId.toString()))
        db.writableDatabase.delete("moments", "id=?", arrayOf(momentId.toString()))
        db.bump()
    }

    fun insertMomentComment(comment: MomentComment): MomentComment {
        val cv = ContentValues().apply {
            put("moment_id", comment.momentId)
            put("author_id", comment.authorId)
            put("author_name", comment.authorName)
            put("reply_to_name", comment.replyToName)
            put("text", comment.text)
            put("created_at", comment.createdAt)
        }
        val id = db.writableDatabase.insert("moment_comments", null, cv)
        db.bump()
        return comment.copy(id = id)
    }

    fun getMomentsByAuthor(authorId: String, limit: Int = 200): List<MomentPost> {
        val out = mutableListOf<MomentPost>()
        db.readableDatabase.query("moments", null, "author_id=?", arrayOf(authorId), null, null, "created_at DESC", limit.toString()).use { c ->
            while (c.moveToNext()) out.add(readMoment(c))
        }
        return out
    }

    fun updateMoment(id: Long, text: String, imagePath: String?) {
        val cv = ContentValues().apply {
            put("text", text)
            put("image_path", imagePath)
        }
        db.writableDatabase.update("moments", cv, "id=?", arrayOf(id.toString()))
        db.bump()
    }

    fun getMomentComments(momentId: Long): List<MomentComment> {
        val out = mutableListOf<MomentComment>()
        db.readableDatabase.query("moment_comments", null, "moment_id=?", arrayOf(momentId.toString()), null, null, "id ASC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    MomentComment(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        momentId = c.getLong(c.getColumnIndexOrThrow("moment_id")),
                        authorId = c.getString(c.getColumnIndexOrThrow("author_id")),
                        authorName = c.getString(c.getColumnIndexOrThrow("author_name")),
                        replyToName = c.getString(c.getColumnIndexOrThrow("reply_to_name")),
                        text = c.getString(c.getColumnIndexOrThrow("text")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    private fun readMoment(c: Cursor): MomentPost {
        val likes = mutableListOf<String>()
        try {
            val arr = JSONArray(c.getString(c.getColumnIndexOrThrow("likes_json")))
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) likes.add(s)
            }
        } catch (_: Exception) {}
        return MomentPost(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            authorId = c.getString(c.getColumnIndexOrThrow("author_id")),
            authorName = c.getString(c.getColumnIndexOrThrow("author_name")),
            authorAvatar = c.getString(c.getColumnIndexOrThrow("author_avatar")),
            text = c.getString(c.getColumnIndexOrThrow("text")),
            imagePath = c.getString(c.getColumnIndexOrThrow("image_path")),
            likes = likes,
            createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
        )
    }
}
