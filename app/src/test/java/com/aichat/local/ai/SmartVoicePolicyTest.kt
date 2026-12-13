package com.aichat.local.ai

import com.aichat.local.model.Character
import com.aichat.local.model.ScheduleAvailability
import com.aichat.local.model.ScheduleSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartVoicePolicyTest {

    private fun baseChar(mode: Int) = Character(
        id = "voice_test_$mode",
        name = "测试",
        ttsAutoVoiceMode = mode,
        ttsAutoFreq = 2
    )

    @Test
    fun modeOffAndNoProvider_alwaysFalse() {
        assertFalse(SmartVoicePolicy.shouldReplyAsVoice(baseChar(SmartVoicePolicy.MODE_OFF), "今天天气真不错呀", null, true))
        assertFalse(SmartVoicePolicy.shouldReplyAsVoice(baseChar(SmartVoicePolicy.MODE_ALWAYS), "今天天气真不错呀", null, false))
    }

    @Test
    fun modeAlways_returnsTrueForNonBlankText() {
        assertTrue(SmartVoicePolicy.shouldReplyAsVoice(baseChar(SmartVoicePolicy.MODE_ALWAYS), "好呀，待会见", null, true))
        assertFalse(SmartVoicePolicy.shouldReplyAsVoice(baseChar(SmartVoicePolicy.MODE_ALWAYS), "   ", null, true))
    }

    @Test
    fun smartMode_blocksSleepingAndQuietScenes() {
        val ch = baseChar(SmartVoicePolicy.MODE_SMART)
        val sleeping = ScheduleSlot(characterId = ch.id, dateStr = "2026-12-13", startHour = 23, endHour = 24, activity = "睡觉", availability = ScheduleAvailability.SLEEPING)
        val meeting = ScheduleSlot(characterId = ch.id, dateStr = "2026-12-13", startHour = 14, endHour = 15, activity = "公司开会讨论项目", availability = ScheduleAvailability.BUSY)
        assertFalse(SmartVoicePolicy.shouldReplyAsVoice(ch, "我现在刚忙完手头的事", sleeping, true))
        assertFalse(SmartVoicePolicy.shouldReplyAsVoice(ch, "我现在刚忙完手头的事", meeting, true))
    }

    @Test
    fun contentSuitability_rejectsLinksCodeListsAndExtremes() {
        assertTrue(SmartVoicePolicy.isContentSuitableForVoice("晚上要不要一起去吃火锅呀？"))
        assertFalse(SmartVoicePolicy.isContentSuitableForVoice("好"))
        assertFalse(SmartVoicePolicy.isContentSuitableForVoice("看这个链接 https://example.com/a"))
        assertFalse(SmartVoicePolicy.isContentSuitableForVoice("```kotlin\nval x = 1\n```"))
        assertFalse(SmartVoicePolicy.isContentSuitableForVoice("- 第一条\n- 第二条"))
        assertFalse(SmartVoicePolicy.isContentSuitableForVoice("这是一段非常长的回复".repeat(15)))
    }

    @Test
    fun splitForVoice_keepsShortAndSplitsLongCleanly() {
        val short = "今天晚上风挺舒服的，出来走走吗？"
        assertEquals(listOf(short), SmartVoicePolicy.splitForVoice(short))

        val long = "今天下午去公园散步的时候看到一只特别可爱的橘猫，它一直在路边晒太阳，完全不怕人，还主动过来蹭我的裤脚。我赶紧去旁边小卖部买了一根火腿肠喂给它，它吃完还一路跟着我走了好长一段路，心情一下子变得超级好，真希望下次你也能一起来看它。"
        val parts = SmartVoicePolicy.splitForVoice(long)
        assertTrue(parts.size == 2)
        assertTrue(parts.all { it.isNotBlank() })
    }
}
