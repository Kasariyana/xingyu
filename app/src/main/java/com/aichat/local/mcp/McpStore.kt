package com.aichat.local.mcp

import android.content.Context
import com.aichat.local.App
import com.aichat.local.util.AppLogger
import com.aichat.local.util.KeyVault
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 独立的 MCP 服务配置本地存储模块（JSON 文件 + KeyVault 密钥加密，不侵入 AppDatabase 表结构）。
 */
object McpStore {
    private const val TAG = "McpStore"
    private const val FILE_NAME = "mcp_servers.json"

    private fun storeFile(ctx: Context = App.ctx): File = File(ctx.filesDir, FILE_NAME)

    @Synchronized
    fun listServers(ctx: Context = App.ctx): List<McpServerConfig> {
        val f = storeFile(ctx)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val toolsArr = o.optJSONArray("tools")
                    val tools = buildList {
                        if (toolsArr != null) {
                            for (j in 0 until toolsArr.length()) {
                                val t = toolsArr.optJSONObject(j) ?: continue
                                val tName = t.optString("name").trim()
                                if (tName.isNotEmpty()) {
                                    add(
                                        McpToolDef(
                                            name = tName,
                                            description = t.optString("description"),
                                            inputSchemaJson = t.optString("inputSchemaJson", "{}")
                                        )
                                    )
                                }
                            }
                        }
                    }
                    add(
                        McpServerConfig(
                            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            name = o.optString("name"),
                            url = o.optString("url"),
                            apiKey = KeyVault.decrypt(o.optString("apiKey")),
                            headersJson = o.optString("headersJson"),
                            enabled = o.optBoolean("enabled", true),
                            tools = tools,
                            lastSyncedAt = o.optLong("lastSyncedAt", 0L)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Failed to read mcp_servers.json: ${e.message}")
            emptyList()
        }
    }

    @Synchronized
    fun getServer(id: String, ctx: Context = App.ctx): McpServerConfig? =
        listServers(ctx).firstOrNull { it.id == id }

    @Synchronized
    fun upsertServer(server: McpServerConfig, ctx: Context = App.ctx) {
        val list = listServers(ctx).toMutableList()
        val idx = list.indexOfFirst { it.id == server.id }
        if (idx >= 0) list[idx] = server else list.add(0, server)
        saveAll(list, ctx)
    }

    @Synchronized
    fun deleteServer(id: String, ctx: Context = App.ctx) {
        val list = listServers(ctx).filterNot { it.id == id }
        saveAll(list, ctx)
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean, ctx: Context = App.ctx) {
        val list = listServers(ctx).map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveAll(list, ctx)
    }

    private fun saveAll(list: List<McpServerConfig>, ctx: Context) {
        try {
            val arr = JSONArray()
            for (s in list) {
                val toolsArr = JSONArray()
                for (t in s.tools) {
                    toolsArr.put(
                        JSONObject()
                            .put("name", t.name)
                            .put("description", t.description)
                            .put("inputSchemaJson", t.inputSchemaJson)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("name", s.name)
                        .put("url", s.url)
                        .put("apiKey", KeyVault.encrypt(s.apiKey))
                        .put("headersJson", s.headersJson)
                        .put("enabled", s.enabled)
                        .put("tools", toolsArr)
                        .put("lastSyncedAt", s.lastSyncedAt)
                )
            }
            storeFile(ctx).writeText(arr.toString(2), Charsets.UTF_8)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to save mcp_servers.json: ${e.message}")
        }
    }
}
