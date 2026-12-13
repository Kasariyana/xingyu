package com.aichat.local.data.dao

import android.content.ContentValues
import android.database.Cursor
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.FavoriteItem
import com.aichat.local.model.MemoryItem

/**
 * 长期记忆与收藏表 DAO。
 */
class MemoryDao(private val db: AppDatabase) {

    fun getMemories(characterId: String): List<MemoryItem> {
        val out = mutableListOf<MemoryItem>()
        db.readableDatabase.query(
            "memories", null, "character_id=?", arrayOf(characterId),
            null, null, "pinned DESC, importance DESC, updated_at DESC"
        ).use { c ->
            while (c.moveToNext()) out.add(readMemory(c))
        }
        return out
    }

    fun getMemoryCount(characterId: String): Int {
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM memories WHERE character_id=?", arrayOf(characterId)).use { c ->
            if (c.moveToFirst()) return c.getInt(0)
        }
        return 0
    }

    fun insertMemory(m: MemoryItem): MemoryItem {
        val id = db.writableDatabase.insert("memories", null, memoryToCv(m))
        db.bump()
        return m.copy(id = id)
    }

    fun updateMemory(m: MemoryItem) {
        db.writableDatabase.update("memories", memoryToCv(m), "id=?", arrayOf(m.id.toString()))
        db.bump()
    }

    fun markMemoriesRecalled(ids: List<Long>) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        for (id in ids) {
            db.writableDatabase.execSQL(
                "UPDATE memories SET last_recalled_at=?, recall_count=recall_count+1 WHERE id=?",
                arrayOf(now, id)
            )
        }
    }

    fun deleteMemory(id: Long) {
        db.writableDatabase.delete("memories", "id=?", arrayOf(id.toString()))
        db.bump()
    }

    fun clearMemories(characterId: String) {
        db.writableDatabase.delete("memories", "character_id=?", arrayOf(characterId))
        db.bump()
    }

    fun addFavorite(characterId: String, characterName: String, msg: ChatMsg) {
        val sender = if (msg.fromBot) characterName else Prefs.myName()
        val cv = ContentValues().apply {
            put("character_id", characterId)
            put("character_name", characterName)
            put("sender_name", sender)
            put("kind", msg.kind)
            put("text", msg.text)
            put("media_path", msg.mediaPath)
            put("created_at", System.currentTimeMillis())
        }
        db.writableDatabase.insert("favorites", null, cv)
        db.bump()
    }

    fun getFavorites(): List<FavoriteItem> {
        val out = mutableListOf<FavoriteItem>()
        db.readableDatabase.query("favorites", null, null, null, null, null, "id DESC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    FavoriteItem(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
                        characterName = c.getString(c.getColumnIndexOrThrow("character_name")),
                        senderName = c.getString(c.getColumnIndexOrThrow("sender_name")),
                        kind = c.getInt(c.getColumnIndexOrThrow("kind")),
                        text = c.getString(c.getColumnIndexOrThrow("text")),
                        mediaPath = c.getString(c.getColumnIndexOrThrow("media_path")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    fun deleteFavorite(id: Long) {
        db.writableDatabase.delete("favorites", "id=?", arrayOf(id.toString()))
        db.bump()
    }

    private fun memoryToCv(m: MemoryItem) = ContentValues().apply {
        put("character_id", m.characterId)
        put("content", m.content)
        put("keywords", m.keywords)
        put("category", m.category)
        put("importance", m.importance.coerceIn(1, 10))
        put("pinned", if (m.pinned) 1 else 0)
        put("embedding", AppDatabase.floatArrayToBytes(m.embedding))
        put("created_at", m.createdAt)
        put("updated_at", m.updatedAt)
        put("last_recalled_at", m.lastRecalledAt)
        put("recall_count", m.recallCount)
    }

    private fun readMemory(c: Cursor) = MemoryItem(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        keywords = c.getString(c.getColumnIndexOrThrow("keywords")),
        category = c.getString(c.getColumnIndexOrThrow("category")),
        importance = c.getInt(c.getColumnIndexOrThrow("importance")),
        pinned = c.getInt(c.getColumnIndexOrThrow("pinned")) != 0,
        embedding = AppDatabase.bytesToFloatArray(c.getBlob(c.getColumnIndexOrThrow("embedding"))),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
        lastRecalledAt = c.getLong(c.getColumnIndexOrThrow("last_recalled_at")),
        recallCount = c.getInt(c.getColumnIndexOrThrow("recall_count"))
    )
}
