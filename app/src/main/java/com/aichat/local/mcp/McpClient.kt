package com.aichat.local.mcp

import com.aichat.local.App
import com.aichat.local.util.AppLogger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * 标准 MCP (Model Context Protocol) Streamable HTTP / JSON-RPC 2.0 客户端：
 * - 支持 initialize -> notifications/initialized -> tools/list / tools/call 完整握手
 * - 自动兼容 application/json 与 text/event-stream (SSE) 两种响应格式
 * - 自动透传 Mcp-Session-Id、Bearer Token 与自定义请求头
 */
object McpClient {
    private const val TAG = "McpClient"
    private val JSON_MT = "application/json; charset=utf-8".toMediaType()
    private val rpcId = AtomicInteger(1)

    private data class RpcResponse(val json: JSONObject?, val sessionId: String?)

    fun initializeAndListTools(server: McpServerConfig): Result<List<McpToolDef>> {
        return try {
            val sessionId = handshake(server)
            val listReq = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", rpcId.getAndIncrement())
                .put("method", "tools/list")
                .put("params", JSONObject())
            val resp = postJsonRpc(server, listReq, sessionId)
                .getOrElse { return Result.failure(it) }
            val body = resp.json ?: return Result.failure(RuntimeException("MCP 服务未返回工具列表"))
            body.optJSONObject("error")?.let { err ->
                return Result.failure(RuntimeException("MCP 错误: ${err.optString("message", err.toString())}"))
            }
            val toolsArr = body.optJSONObject("result")?.optJSONArray("tools") ?: JSONArray()
            val out = mutableListOf<McpToolDef>()
            for (i in 0 until toolsArr.length()) {
                val t = toolsArr.optJSONObject(i) ?: continue
                val name = t.optString("name").trim()
                if (name.isNotEmpty()) {
                    out.add(
                        McpToolDef(
                            name = name,
                            description = t.optString("description").trim(),
                            inputSchemaJson = t.optJSONObject("inputSchema")?.toString() ?: "{}"
                        )
                    )
                }
            }
            AppLogger.i(TAG, "Synced MCP [${server.name}]: ${out.size} tools")
            Result.success(out)
        } catch (e: Exception) {
            AppLogger.w(TAG, "initializeAndListTools failed [${server.name}]: ${e.message}")
            Result.failure(e)
        }
    }

    fun callTool(server: McpServerConfig, toolName: String, argumentsJson: String): Result<String> {
        return try {
            val sessionId = handshake(server)
            val argsObj = try {
                if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            } catch (_: Exception) {
                JSONObject()
            }
            val callReq = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", rpcId.getAndIncrement())
                .put("method", "tools/call")
                .put(
                    "params",
                    JSONObject()
                        .put("name", toolName)
                        .put("arguments", argsObj)
                )
            val resp = postJsonRpc(server, callReq, sessionId)
                .getOrElse { return Result.failure(it) }
            val body = resp.json ?: return Result.failure(RuntimeException("MCP 工具调用无返回"))
            body.optJSONObject("error")?.let { err ->
                return Result.failure(RuntimeException("MCP 工具报错: ${err.optString("message", err.toString())}"))
            }
            val resultObj = body.optJSONObject("result")
            val text = extractToolResultText(resultObj)
            AppLogger.i(TAG, "MCP call [${server.name}/$toolName] -> ${text.length} chars")
            Result.success(text.ifBlank { "(工具执行成功，无文本输出)" })
        } catch (e: Exception) {
            AppLogger.w(TAG, "callTool failed [${server.name}/$toolName]: ${e.message}")
            Result.failure(e)
        }
    }

    private fun handshake(server: McpServerConfig): String? {
        val initReq = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", rpcId.getAndIncrement())
            .put("method", "initialize")
            .put(
                "params",
                JSONObject()
                    .put("protocolVersion", "2024-11-05")
                    .put("capabilities", JSONObject())
                    .put(
                        "clientInfo",
                        JSONObject()
                            .put("name", "XingYu")
                            .put("version", "1.4.1")
                    )
            )
        val initRes = postJsonRpc(server, initReq, null).getOrNull()
        val sessionId = initRes?.sessionId
        // 发送 notifications/initialized（部分服务要求）
        val notif = JSONObject()
            .put("jsonrpc", "2.0")
            .put("method", "notifications/initialized")
        postJsonRpc(server, notif, sessionId)
        return sessionId
    }

    private fun postJsonRpc(
        server: McpServerConfig,
        payload: JSONObject,
        sessionId: String?
    ): Result<RpcResponse> {
        val url = server.url.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return Result.failure(IllegalArgumentException("MCP 服务地址必须以 http:// 或 https:// 开头"))
        }
        val rb = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .post(payload.toString().toRequestBody(JSON_MT))

        if (server.apiKey.isNotBlank()) {
            val token = server.apiKey.trim()
            val headerVal = if (token.startsWith("Bearer ", true)) token else "Bearer $token"
            rb.header("Authorization", headerVal)
        }
        if (!sessionId.isNullOrBlank()) {
            rb.header("Mcp-Session-Id", sessionId)
        }
        if (server.headersJson.isNotBlank()) {
            try {
                val hObj = JSONObject(server.headersJson)
                val keys = hObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = hObj.optString(k)
                    if (k.isNotBlank() && v.isNotBlank()) rb.header(k, v)
                }
            } catch (_: Exception) {}
        }

        return try {
            App.http.newCall(rb.build()).execute().use { resp ->
                val respSession = resp.header("Mcp-Session-Id") ?: sessionId
                val raw = resp.body?.string().orEmpty().trim()
                if (!resp.isSuccessful) {
                    return Result.failure(RuntimeException("HTTP ${resp.code}: ${raw.take(200)}"))
                }
                if (raw.isEmpty()) {
                    return Result.success(RpcResponse(null, respSession))
                }
                val parsed = parseJsonOrSse(raw)
                Result.success(RpcResponse(parsed, respSession))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun parseJsonOrSse(raw: String): JSONObject? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            return try { JSONObject(trimmed) } catch (_: Exception) { null }
        }
        // 兼容 Streamable HTTP 返回的 text/event-stream（取最后一条合法 JSON-RPC data）
        var lastObj: JSONObject? = null
        for (line in trimmed.lines()) {
            val l = line.trim()
            if (l.startsWith("data:")) {
                val data = l.removePrefix("data:").trim()
                if (data.startsWith("{")) {
                    try {
                        val obj = JSONObject(data)
                        if (obj.has("result") || obj.has("error")) lastObj = obj
                        else if (lastObj == null) lastObj = obj
                    } catch (_: Exception) {}
                }
            }
        }
        return lastObj
    }

    internal fun extractToolResultText(resultObj: JSONObject?): String {
        if (resultObj == null) return ""
        val contentArr = resultObj.optJSONArray("content")
        if (contentArr != null) {
            val parts = mutableListOf<String>()
            for (i in 0 until contentArr.length()) {
                val item = contentArr.optJSONObject(i) ?: continue
                when (item.optString("type")) {
                    "text" -> item.optString("text").takeIf { it.isNotBlank() }?.let { parts.add(it) }
                    "resource" -> {
                        val res = item.optJSONObject("resource")
                        val txt = res?.optString("text").orEmpty().ifBlank { res?.optString("uri").orEmpty() }
                        if (txt.isNotBlank()) parts.add(txt)
                    }
                    "image" -> {
                        val uri = item.optString("url").ifBlank { item.optString("uri") }
                        if (uri.isNotBlank()) parts.add("![image]($uri)")
                    }
                    else -> {
                        val txt = item.optString("text")
                        if (txt.isNotBlank()) parts.add(txt)
                    }
                }
            }
            if (parts.isNotEmpty()) return parts.joinToString("\n").take(6000)
        }
        return resultObj.toString().take(6000)
    }
}
