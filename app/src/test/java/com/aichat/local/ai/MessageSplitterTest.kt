package com.aichat.local.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageSplitterTest {

    @Test
    fun `encode and parse multiple custom delimiters with flags`() {
        val encoded = MessageSplitter.encodeSplitRules(
            flags = setOf("sentence", "blank_line"),
            customDelims = listOf("|||", "---", "a,b")
        )
        val (flags, customs) = MessageSplitter.parseSplitRules(encoded)
        assertEquals(setOf("blank_line", "sentence"), flags)
        assertEquals(listOf("|||", "---", "a,b"), customs)
    }

    @Test
    fun `parse legacy single custom delimiter remains compatible`() {
        val (flags, customs) = MessageSplitter.parseSplitRules("sentence,custom:|||")
        assertEquals(setOf("sentence"), flags)
        assertEquals(listOf("|||"), customs)
    }

    @Test
    fun `rich markdown messages are never split`() {
        val codeBlock = "这是一段示例：\n```kotlin\nfun hi() = println(\"hi\")\n```\n结束啦。"
        assertTrue(MessageSplitter.containsRichMarkdown(codeBlock))
        assertEquals(listOf(codeBlock), MessageSplitter.splitByRule(codeBlock, "sentence,newline", minLen = 0, maxLen = 30))

        val mdTable = "| 名称 | 数值 |\n| --- | --- |\n| 苹果 | 10 |\n| 香蕉 | 20 |"
        assertTrue(MessageSplitter.containsRichMarkdown(mdTable))
        assertEquals(listOf(mdTable), MessageSplitter.splitByRule(mdTable, "newline", minLen = 0, maxLen = 20))

        val mdImg = "给你看照片 ![cat](https://example.com/cat.jpg)"
        assertTrue(MessageSplitter.containsRichMarkdown(mdImg))
        assertEquals(listOf(mdImg), MessageSplitter.splitByRule(mdImg, "sentence", minLen = 0, maxLen = 20))

        assertFalse(MessageSplitter.containsRichMarkdown("今天天气真不错，下午一起去喝咖啡吧！"))
    }

    @Test
    fun `minLen protection takes highest priority over punctuation split`() {
        val shortTwoSentences = "你好呀！今天吃了吗？" // 10 chars < 30 * 2
        val res = MessageSplitter.splitByRule(shortTwoSentences, "sentence", minLen = 30, maxLen = 100)
        assertEquals(1, res.size)
        assertEquals(shortTwoSentences, res[0])
    }

    @Test
    fun `multiple custom delimiters split sequentially when minLen is 0`() {
        val text = "第一段消息内容|||第二段消息内容---第三段消息内容"
        val rule = MessageSplitter.encodeSplitRules(emptySet(), listOf("|||", "---"))
        val res = MessageSplitter.splitByRule(text, rule, minLen = 0, maxLen = 100)
        assertEquals(listOf("第一段消息内容", "第二段消息内容", "第三段消息内容"), res)
    }

    @Test
    fun `extractReadySegments extracts complete segments and leaves incomplete tail`() {
        val buf = StringBuilder("今天天气真的很好。但是下午可能会")
        val ready = MessageSplitter.extractReadySegments(buf, "sentence")
        assertEquals(listOf("今天天气真的很好。"), ready)
        assertEquals("但是下午可能会", buf.toString())
    }
}
