package com.aichat.local.ai

import com.aichat.local.model.MemoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class MemoryEngineTest {

    private fun msOf(year: Int, month: Int, day: Int): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun extractExplicitTargetDates_resolvesRelativeAndYearDisambiguation() {
        val now = msOf(2026, 6, 15)
        assertEquals(setOf("2026-06-14"), MemoryEngine.extractExplicitTargetDates("昨天我们聊了什么", now))
        assertEquals(setOf("2026-06-13"), MemoryEngine.extractExplicitTargetDates("前天去吃了什么", now))
        assertEquals(setOf("2025-12-05"), MemoryEngine.extractExplicitTargetDates("12月5号发生的事", now))
        assertEquals(setOf("2026-03-08"), MemoryEngine.extractExplicitTargetDates("3月8日那天", now))
        assertEquals(setOf("2024-05-01"), MemoryEngine.extractExplicitTargetDates("2024年5月1日去旅游", now))
        assertEquals(setOf("2025-05-01"), MemoryEngine.extractExplicitTargetDates("去年5月1号", now))
    }

    @Test
    fun preFilterCandidates_keepsDateAndKeywordHitsUnderLargeScale() {
        val now = msOf(2026, 6, 15)
        val targetTs = msOf(2025, 1, 10)
        val items = (1..600).map { i ->
            MemoryItem(
                id = i.toLong(),
                characterId = "c1",
                content = "普通日常记录 #$i",
                importance = 3,
                createdAt = now - (i.toLong() + 120L) * 24 * 3600_000L
            )
        } + listOf(
            MemoryItem(
                id = 999L,
                characterId = "c1",
                content = "在北海道看雪吃拉面",
                keywords = "北海道,拉面",
                importance = 5,
                createdAt = targetTs
            )
        )

        val filtered = MemoryEngine.preFilterCandidates(
            candidates = items,
            targetDates = setOf("2025-01-10"),
            queryCoreChars = setOf('北', '海', '道'),
            nowMs = now,
            maxPool = 100
        )
        assertEquals(100, filtered.size)
        assertTrue(filtered.any { it.id == 999L })
    }

    @Test
    fun cosineSim_handlesIdenticalOrthogonalAndNullVectors() {
        assertEquals(1f, EmbeddingClient.cosineSim(floatArrayOf(1f, 2f, 3f), floatArrayOf(1f, 2f, 3f)), 0.001f)
        assertEquals(0f, EmbeddingClient.cosineSim(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 0.001f)
        assertEquals(0f, EmbeddingClient.cosineSim(floatArrayOf(1f, 2f), null), 0.001f)
    }
}
