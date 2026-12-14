package com.aichat.local.mcp

import android.content.Context
import com.aichat.local.App
import org.json.JSONObject

/**
 * MCP 工具编排引擎（负责系统提示词注入与对话中的 [MCP:...] 往返工具调用拦截）。
 */
object McpEngine {

    private val MCP_TAG_REGEX = Regex("\\[MCP:([^\\]]+)\\]")

    fun hasEnabledTools(ctx: Context = App.ctx): Boolean =
        McpStore.listServers(ctx).any { it.enabled && it.tools.isNotEmpty() }

    fun buildMcpPrompt(ctx: Context = App.ctx): String {
        val activeServers = McpStore.listServers(ctx).filter { it.enabled && it.tools.isNotEmpty() }
        if (activeServers.isEmpty()) return ""
        return buildString {
            append("【可用 MCP 工具服务 (Model Context Protocol)】\n")
            for (s in activeServers) {
                append("- 服务「${s.name}」：\n")
                for (t in s.tools.take(24)) {
                    val desc = t.description.replace('\n', ' ').take(120)
                    val paramsHint = compactSchemaHint(t.inputSchemaJson)
                    append("  * [MCP:${s.name}|${t.name}|$paramsHint]")
                    if (desc.isNotBlank()) append("：$desc")
                    append("\n")
                }
            }
            append("（需要调用 MCP 工具时，单独只输出 `[MCP:服务名|工具名|{\"参数名\":\"值\"}]` 即可，系统执行并返回结果后再由你自然回复用户。）\n\n")
        }
    }

    fun tryHandleRoundTripTool(rawReply: String, ctx: Context = App.ctx): Pair<String, String>? {
        val m = MCP_TAG_REGEX.find(rawReply) ?: return null
        val parsed = parseMcpTag(m.groupValues[1]) ?: return null
        val servers = McpStore.listServers(ctx).filter { it.enabled }

        val targetServer: McpServerConfig?
        val targetTool: String
        if (parsed.serverName.isNotBlank()) {
            targetServer = servers.firstOrNull { it.name.equals(parsed.serverName, true) }
            targetTool = parsed.toolName
        } else {
            targetServer = servers.firstOrNull { s -> s.tools.any { it.name.equals(parsed.toolName, true) } }
            targetTool = parsed.toolName
        }
        if (targetServer == null) {
            return m.value to "【MCP 调用失败】未找到已启用的 MCP 服务或工具：${m.groupValues[1]}"
        }
        val output = McpClient.callTool(targetServer, targetTool, parsed.argsJson)
            .getOrElse { "MCP 工具调用失败（${it.message}）" }
        return m.value to "【MCP 工具返回（${targetServer.name} / $targetTool）】\n$output"
    }

    internal data class ParsedMcpCall(val serverName: String, val toolName: String, val argsJson: String)

    internal fun parseMcpTag(inner: String): ParsedMcpCall? {
        val trimmed = inner.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('|', limit = 3).map { it.trim() }
        return when (parts.size) {
            1 -> ParsedMcpCall("", parts[0], "{}")
            2 -> if (parts[1].startsWith("{")) {
                ParsedMcpCall("", parts[0], parts[1])
            } else {
                ParsedMcpCall(parts[0], parts[1], "{}")
            }
            else -> ParsedMcpCall(parts[0], parts[1], parts[2].ifBlank { "{}" })
        }
    }

    internal fun compactSchemaHint(schemaJson: String): String {
        return try {
            val obj = JSONObject(schemaJson)
            val props = obj.optJSONObject("properties") ?: return "{}"
            val keys = mutableListOf<String>()
            val it = props.keys()
            while (it.hasNext() && keys.size < 4) {
                keys.add("\"${it.next()}\":\"...\"")
            }
            if (keys.isEmpty()) "{}" else "{${keys.joinToString(",")}}"
        } catch (_: Exception) {
            "{}"
        }
    }
}
