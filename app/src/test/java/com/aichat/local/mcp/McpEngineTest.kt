package com.aichat.local.mcp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class McpEngineTest {

    @Test
    fun parseMcpTag_supportsServerToolAndArgsFormats() {
        val p1 = McpEngine.parseMcpTag("高德地图|search_poi|{\"city\":\"北京\"}")
        assertNotNull(p1)
        assertEquals("高德地图", p1!!.serverName)
        assertEquals("search_poi", p1.toolName)
        assertEquals("{\"city\":\"北京\"}", p1.argsJson)

        val p2 = McpEngine.parseMcpTag("search_poi|{\"q\":\"coffee\"}")
        assertNotNull(p2)
        assertEquals("", p2!!.serverName)
        assertEquals("search_poi", p2.toolName)
        assertEquals("{\"q\":\"coffee\"}", p2.argsJson)

        val p3 = McpEngine.parseMcpTag("ping")
        assertNotNull(p3)
        assertEquals("", p3!!.serverName)
        assertEquals("ping", p3.toolName)
        assertEquals("{}", p3.argsJson)

        assertNull(McpEngine.parseMcpTag("   "))
    }

    @Test
    fun parseJsonOrSse_handlesDirectJsonAndEventStream() {
        val direct = McpClient.parseJsonOrSse("""{"jsonrpc":"2.0","id":1,"result":{"tools":[]}}""")
        assertNotNull(direct)
        assertNotNull(direct!!.optJSONObject("result"))

        val sse = """
            event: message
            data: {"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"hello mcp"}]}}
        """.trimIndent()
        val parsed = McpClient.parseJsonOrSse(sse)
        assertNotNull(parsed)
        assertEquals("hello mcp", McpClient.extractToolResultText(parsed!!.optJSONObject("result")))
    }

    @Test
    fun compactSchemaHint_formatsProperties() {
        val schema = JSONObject(
            """{"type":"object","properties":{"city":{"type":"string"},"limit":{"type":"number"}}}"""
        ).toString()
        val hint = McpEngine.compactSchemaHint(schema)
        assertEquals(true, hint.contains("\"city\":\"...\""))
        assertEquals(true, hint.contains("\"limit\":\"...\""))
    }
}
