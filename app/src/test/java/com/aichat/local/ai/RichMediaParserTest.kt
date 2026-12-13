package com.aichat.local.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RichMediaParserTest {

    @Test
    fun `extractMusicTags parses pipe format and strips tag`() {
        val raw = "听听这首歌吧 [MUSIC:晴天|周杰伦|https://cdn.example.com/qt.mp3|https://cdn.example.com/qt.jpg]"
        val (clean, cards) = RichMediaParser.extractMusicTags(raw)
        assertEquals("听听这首歌吧", clean)
        assertEquals(1, cards.size)
        assertEquals("晴天", cards[0].title)
        assertEquals("周杰伦", cards[0].artist)
        assertEquals("https://cdn.example.com/qt.mp3", cards[0].url)
        assertEquals("https://cdn.example.com/qt.jpg", cards[0].cover)
    }

    @Test
    fun `extractMusicTags parses JSON format`() {
        val raw = """分享给你 [MUSIC:{"title":"夜曲","artist":"周杰伦","url":"https://a.com/yq.mp3","cover":"https://a.com/c.jpg"}]"""
        val (clean, cards) = RichMediaParser.extractMusicTags(raw)
        assertEquals("分享给你", clean)
        assertEquals(1, cards.size)
        assertEquals("夜曲", cards[0].title)
        assertEquals("https://a.com/yq.mp3", cards[0].url)
    }

    @Test
    fun `extractMarkdownImageUrls handles standard, angle-bracket and titled URLs`() {
        val raw = "看图：\n![a](https://img.test/1.jpg)\n![b](<https://img.test/2.png> \"nice\")"
        val (clean, urls) = RichMediaParser.extractMarkdownImageUrls(raw)
        assertEquals("看图：", clean)
        assertEquals(listOf("https://img.test/1.jpg", "https://img.test/2.png"), urls)
    }

    @Test
    fun `extractImageTags builds iPhone front selfie vs rear camera English prompts`() {
        val raw = "刚拍的 [IMAGE:SELF:smiling by the window with coffee] [IMAGE:SCENE:rainy street at dusk]"
        val (clean, prompts) = RichMediaParser.extractImageTags(raw, appearance = "young woman with shoulder-length black hair")
        assertEquals("刚拍的", clean)
        assertEquals(2, prompts.size)
        assertTrue(prompts[0].contains("front-facing camera selfie"))
        assertTrue(prompts[0].contains("shoulder-length black hair"))
        assertTrue(prompts[1].contains("rear camera photograph"))
        assertTrue(prompts[1].contains("rainy street at dusk"))
    }

    @Test
    fun `stripActionBrackets removes parenthetical and asterisk stage directions`() {
        val raw = "（轻轻一笑）今天辛苦啦 *拍拍你的肩* 早点休息吧(眨眨眼)"
        assertEquals("今天辛苦啦 早点休息吧", RichMediaParser.stripActionBrackets(raw))
    }
}
