package com.aichat.local.ai

import com.aichat.local.model.Character
import org.junit.Assert.assertEquals
import org.junit.Test

class PadEngineTest {

    @Test
    fun computeDecayedPad_decaysHalfWayAtHalfLife() {
        val t0 = 1_700_000_000_000L
        val ch = Character(
            id = "c1",
            name = "测试角色",
            padBaseP = 0.0f,
            padBaseA = 0.0f,
            padBaseD = 0.0f,
            padP = 0.8f,
            padA = -0.6f,
            padD = 0.4f,
            padUpdatedAt = t0
        )
        val afterHalfLife = PadEngine.computeDecayedPad(ch, t0 + 6 * 3600_000L, halfLifeHours = 6f)
        assertEquals(0.4f, afterHalfLife.p, 0.01f)
        assertEquals(-0.3f, afterHalfLife.a, 0.01f)
        assertEquals(0.2f, afterHalfLife.d, 0.01f)
    }

    @Test
    fun computeDecayedPad_returnsBaselineWhenNeverUpdated() {
        val ch = Character(
            id = "c2",
            name = "测试角色",
            padBaseP = 0.2f,
            padBaseA = 0.1f,
            padBaseD = -0.1f,
            padP = 0.9f,
            padUpdatedAt = 0L
        )
        val s = PadEngine.computeDecayedPad(ch, 1_700_000_000_000L, halfLifeHours = 6f)
        assertEquals(0.2f, s.p, 0.001f)
        assertEquals(0.1f, s.a, 0.001f)
        assertEquals(-0.1f, s.d, 0.001f)
    }

    @Test
    fun describeLabel_mapsKeyRegionsAccurately() {
        assertEquals("开心兴奋", PadEngine.describeLabel(PadState(0.6f, 0.5f, 0.1f)))
        assertEquals("气炸冷战", PadEngine.describeLabel(PadState(-0.75f, 0.4f, 0.2f)))
        assertEquals("极度委屈", PadEngine.describeLabel(PadState(-0.75f, 0.1f, -0.3f)))
        assertEquals("平和自然", PadEngine.describeLabel(PadState(0.0f, 0.0f, 0.0f)))
    }

    @Test
    fun influenceLabel_clampsOutOfRange() {
        assertEquals(PadEngine.INFLUENCE_LABELS[0], PadEngine.influenceLabel(-3))
        assertEquals(PadEngine.INFLUENCE_LABELS[4], PadEngine.influenceLabel(99))
    }
}
