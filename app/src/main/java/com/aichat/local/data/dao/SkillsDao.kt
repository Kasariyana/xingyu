package com.aichat.local.data.dao

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.ReminderItem
import com.aichat.local.model.SkillItem
import com.aichat.local.model.TodoItem

/**
 * 自定义技能、定时提醒与待办表 DAO。
 */
class SkillsDao(private val db: AppDatabase) {

    fun getSkills(): List<SkillItem> {
        val out = mutableListOf<SkillItem>()
        db.readableDatabase.query("skills", null, null, null, null, null, "created_at DESC").use { c ->
            while (c.moveToNext()) out.add(readSkill(c))
        }
        return out
    }

    fun getSkill(id: String): SkillItem? {
        db.readableDatabase.query("skills", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (c.moveToFirst()) return readSkill(c)
        }
        return null
    }

    fun upsertSkill(s: SkillItem) {
        val cv = ContentValues().apply {
            put("id", s.id)
            put("name", s.name)
            put("kind", s.kind)
            put("description", s.description)
            put("triggers", s.triggers)
            put("content", s.content)
            put("http_method", s.httpMethod)
            put("http_url", s.httpUrl)
            put("http_headers", s.httpHeaders)
            put("enabled", if (s.enabled) 1 else 0)
            put("created_at", s.createdAt)
        }
        db.writableDatabase.insertWithOnConflict("skills", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        db.bump()
    }

    fun setSkillEnabled(id: String, enabled: Boolean) {
        val cv = ContentValues().apply { put("enabled", if (enabled) 1 else 0) }
        db.writableDatabase.update("skills", cv, "id=?", arrayOf(id))
        db.bump()
    }

    fun deleteSkill(id: String) {
        db.writableDatabase.delete("skills", "id=?", arrayOf(id))
        db.bump()
    }

    private fun readSkill(c: Cursor) = SkillItem(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        kind = c.getString(c.getColumnIndexOrThrow("kind")),
        description = c.getString(c.getColumnIndexOrThrow("description")),
        triggers = c.getString(c.getColumnIndexOrThrow("triggers")),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        httpMethod = c.getString(c.getColumnIndexOrThrow("http_method")),
        httpUrl = c.getString(c.getColumnIndexOrThrow("http_url")),
        httpHeaders = c.getString(c.getColumnIndexOrThrow("http_headers")),
        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) != 0,
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
    )

    fun insertReminder(r: ReminderItem): ReminderItem {
        val cv = ContentValues().apply {
            put("character_id", r.characterId)
            put("character_name", r.characterName)
            put("content", r.content)
            put("trigger_at", r.triggerAt)
            put("done", if (r.done) 1 else 0)
            put("created_at", r.createdAt)
        }
        val id = db.writableDatabase.insert("reminders", null, cv)
        db.bump()
        return r.copy(id = id)
    }

    fun getReminders(): List<ReminderItem> {
        val out = mutableListOf<ReminderItem>()
        db.readableDatabase.query("reminders", null, null, null, null, null, "done ASC, trigger_at ASC").use { c ->
            while (c.moveToNext()) out.add(readReminder(c))
        }
        return out
    }

    fun getDueReminders(nowMs: Long = System.currentTimeMillis()): List<ReminderItem> {
        val out = mutableListOf<ReminderItem>()
        db.readableDatabase.query("reminders", null, "done=0 AND trigger_at<=?", arrayOf(nowMs.toString()), null, null, "trigger_at ASC").use { c ->
            while (c.moveToNext()) out.add(readReminder(c))
        }
        return out
    }

    fun markReminderDone(id: Long, done: Boolean = true) {
        val cv = ContentValues().apply { put("done", if (done) 1 else 0) }
        db.writableDatabase.update("reminders", cv, "id=?", arrayOf(id.toString()))
        db.bump()
    }

    fun deleteReminder(id: Long) {
        db.writableDatabase.delete("reminders", "id=?", arrayOf(id.toString()))
        db.bump()
    }

    private fun readReminder(c: Cursor) = ReminderItem(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
        characterName = c.getString(c.getColumnIndexOrThrow("character_name")),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        triggerAt = c.getLong(c.getColumnIndexOrThrow("trigger_at")),
        done = c.getInt(c.getColumnIndexOrThrow("done")) != 0,
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
    )

    fun insertTodo(t: TodoItem): TodoItem {
        val cv = ContentValues().apply {
            put("content", t.content)
            put("done", if (t.done) 1 else 0)
            put("character_id", t.characterId)
            put("created_at", t.createdAt)
        }
        val id = db.writableDatabase.insert("todos", null, cv)
        db.bump()
        return t.copy(id = id)
    }

    fun getTodos(): List<TodoItem> {
        val out = mutableListOf<TodoItem>()
        db.readableDatabase.query("todos", null, null, null, null, null, "done ASC, id DESC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    TodoItem(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        content = c.getString(c.getColumnIndexOrThrow("content")),
                        done = c.getInt(c.getColumnIndexOrThrow("done")) != 0,
                        characterId = c.getString(c.getColumnIndexOrThrow("character_id")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    fun toggleTodo(id: Long, done: Boolean) {
        val cv = ContentValues().apply { put("done", if (done) 1 else 0) }
        db.writableDatabase.update("todos", cv, "id=?", arrayOf(id.toString()))
        db.bump()
    }

    fun deleteTodo(id: Long) {
        db.writableDatabase.delete("todos", "id=?", arrayOf(id.toString()))
        db.bump()
    }
}
