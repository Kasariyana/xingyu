package com.aichat.local.mcp

import java.util.UUID

/**
 * MCP (Model Context Protocol) 工具定义。
 */
data class McpToolDef(
    val name: String,
    val description: String = "",
    val inputSchemaJson: String = "{}"
)

/**
 * MCP 远程服务配置（支持 Streamable HTTP / JSON-RPC 2.0，API Key 通过 KeyVault 加密存储）。
 */
data class McpServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val apiKey: String = "",
    val headersJson: String = "",
    val enabled: Boolean = true,
    val tools: List<McpToolDef> = emptyList(),
    val lastSyncedAt: Long = 0L
)
