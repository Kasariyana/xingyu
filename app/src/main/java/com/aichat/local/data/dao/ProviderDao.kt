package com.aichat.local.data.dao

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.ProviderConfig

/**
 * 供应商与模型渠道表 DAO。
 */
class ProviderDao(private val db: AppDatabase) {

    fun getProviders(kind: String): List<ProviderConfig> {
        val out = mutableListOf<ProviderConfig>()
        db.readableDatabase.query("providers", null, "kind=?", arrayOf(kind), null, null, "is_default DESC, name ASC").use { c ->
            while (c.moveToNext()) out.add(readProvider(c))
        }
        return out
    }

    fun getProvider(id: String): ProviderConfig? {
        if (id.isBlank()) return null
        db.readableDatabase.query("providers", null, "id=?", arrayOf(id), null, null, null).use { c ->
            if (c.moveToFirst()) return readProvider(c)
        }
        return null
    }

    fun getDefaultProvider(kind: String): ProviderConfig? {
        val list = getProviders(kind)
        return (list.firstOrNull { it.isDefault } ?: list.firstOrNull())?.withModel(null)
    }

    fun resolveProviderSpec(spec: String, fallbackKind: String? = null): ProviderConfig? {
        if (spec.isNotBlank()) {
            val (pid, mid) = ProviderConfig.splitSpec(spec)
            getProvider(pid)?.let { return it.withModel(mid) }
        }
        return if (fallbackKind != null) getDefaultProvider(fallbackKind) else null
    }

    fun listSelectableModels(kind: String): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (p in getProviders(kind)) {
            val models = p.parsedModels()
            if (models.isEmpty()) {
                out.add(p.id to "${p.name} (${p.model.ifBlank { "未命名" }})")
            } else {
                for (m in models) {
                    out.add(ProviderConfig.makeSpec(p.id, m.id) to "${p.name} (${m.id})")
                }
            }
        }
        return out
    }

    fun formatProviderSpec(spec: String, fallbackLabel: String): String {
        if (spec.isBlank()) return fallbackLabel
        val p = resolveProviderSpec(spec) ?: return fallbackLabel
        return "${p.name} (${p.model})"
    }

    fun upsertProvider(p: ProviderConfig) {
        val existing = getProviders(p.kind)
        val shouldDefault = p.isDefault || existing.isEmpty() || (existing.size == 1 && existing[0].id == p.id)
        if (shouldDefault) {
            db.writableDatabase.execSQL("UPDATE providers SET is_default=0 WHERE kind=?", arrayOf(p.kind))
        }
        val cv = ContentValues().apply {
            put("id", p.id)
            put("kind", p.kind)
            put("name", p.name)
            put("preset_key", p.presetKey)
            put("protocol", p.protocol)
            put("base_url", p.baseUrl)
            put("api_key", com.aichat.local.util.KeyVault.encrypt(p.apiKey))
            put("model", p.model)
            put("default_voice", p.defaultVoice)
            put("temperature", p.temperature)
            put("max_tokens", p.maxTokens)
            put("support_vision", if (p.supportVision) 1 else 0)
            put("is_default", if (shouldDefault) 1 else 0)
            put("models_json", p.modelsJson)
        }
        db.writableDatabase.insertWithOnConflict("providers", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        db.bump()
    }

    fun setDefaultProvider(kind: String, id: String) {
        db.writableDatabase.execSQL("UPDATE providers SET is_default=0 WHERE kind=?", arrayOf(kind))
        db.writableDatabase.execSQL("UPDATE providers SET is_default=1 WHERE id=?", arrayOf(id))
        db.bump()
    }

    fun deleteProvider(id: String) {
        db.writableDatabase.delete("providers", "id=?", arrayOf(id))
        db.bump()
    }

    private fun readProvider(c: Cursor) = ProviderConfig(
        id = c.getString(c.getColumnIndexOrThrow("id")),
        kind = c.getString(c.getColumnIndexOrThrow("kind")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        presetKey = c.getString(c.getColumnIndexOrThrow("preset_key")),
        protocol = c.getString(c.getColumnIndexOrThrow("protocol")),
        baseUrl = c.getString(c.getColumnIndexOrThrow("base_url")),
        apiKey = com.aichat.local.util.KeyVault.decrypt(c.getString(c.getColumnIndexOrThrow("api_key"))),
        model = c.getString(c.getColumnIndexOrThrow("model")),
        defaultVoice = c.getString(c.getColumnIndexOrThrow("default_voice")),
        temperature = c.getFloat(c.getColumnIndexOrThrow("temperature")),
        maxTokens = c.getInt(c.getColumnIndexOrThrow("max_tokens")),
        supportVision = c.getInt(c.getColumnIndexOrThrow("support_vision")) != 0,
        isDefault = c.getInt(c.getColumnIndexOrThrow("is_default")) != 0,
        modelsJson = c.getColumnIndex("models_json").let { if (it >= 0) c.getString(it) ?: "" else "" }
    )
}
