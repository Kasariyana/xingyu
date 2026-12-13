package com.aichat.local.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelFetcherTest {

    @Test
    fun `route JSON declarations override ID heuristics`() {
        val obj = JSONObject()
            .put("id", "custom-model-v1")
            .put("capabilities", JSONObject()
                .put("vision", true)
                .put("reasoning", true)
                .put("tools", false)
                .put("web_search", true)
            )
        assertTrue(ModelFetcher.detectVisionFromRouteJson(obj, "custom-model-v1"))
        assertTrue(ModelFetcher.detectThinkingFromRouteJson(obj, "custom-model-v1"))
        assertFalse(ModelFetcher.detectToolsFromRouteJson(obj, "custom-model-v1"))
        assertTrue(ModelFetcher.detectWebSearchFromRouteJson(obj, "custom-model-v1"))
    }

    @Test
    fun `architecture input_modalities detects vision accurately`() {
        val withImg = JSONObject().put("architecture", JSONObject().put("input_modalities", JSONArray(listOf("text", "image"))))
        val textOnly = JSONObject().put("architecture", JSONObject().put("input_modalities", JSONArray(listOf("text"))))
        assertTrue(ModelFetcher.detectVisionFromRouteJson(withImg, "unknown-x"))
        assertFalse(ModelFetcher.detectVisionFromRouteJson(textOnly, "gpt-4o"))
    }

    @Test
    fun `model ID heuristics infer vision, thinking, and tools`() {
        assertTrue(ModelFetcher.inferVisionByModelId("deepseek-flash"))
        assertTrue(ModelFetcher.inferVisionByModelId("gemini-2.5-flash"))
        assertTrue(ModelFetcher.inferThinkingByModelId("deepseek-r1"))
        assertTrue(ModelFetcher.inferThinkingByModelId("o3-mini"))
        assertFalse(ModelFetcher.inferThinkingByModelId("gpt-4o-mini"))
        assertFalse(ModelFetcher.inferToolsByModelId("text-embedding-3-small"))
        assertTrue(ModelFetcher.inferToolsByModelId("gpt-4o"))
    }
}
