package com.aichat.local.ai

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 纯逻辑消息分段与富 Markdown 判定模块（无 Android 上下文依赖，便于单元测试）：
 * - 支持多选分段规则（空行 / 换行 / 句末标点 / 多个自定义分隔符）
 * - 支持最小分段字数保护（最高优先级）与长段自然标点拆分
 * - 富 Markdown（代码块/表格/标题/列表/引用/图片）自动整段保护不拆分
 */
object MessageSplitter {

    fun parseSplitRules(raw: String): Pair<Set<String>, List<String>> {
        val s = raw.trim()
        if (s.isEmpty()) return emptySet<String>() to emptyList()
        val flags = linkedSetOf<String>()
        val customs = mutableListOf<String>()
        for (part in s.split(",")) {
            val p = part.trim()
            when {
                p == "blank_line" || p == "newline" || p == "sentence" -> flags.add(p)
                p.startsWith("custom_u:") -> {
                    val decoded = try {
                        URLDecoder.decode(p.removePrefix("custom_u:"), "UTF-8")
                    } catch (_: Exception) { "" }
                    if (decoded.isNotEmpty() && decoded !in customs) customs.add(decoded)
                }
                p.startsWith("custom:") -> {
                    val v = p.removePrefix("custom:")
                    if (v.isNotEmpty() && v !in customs) customs.add(v)
                }
                p.isNotEmpty() -> {
                    if (p !in customs) customs.add(p)
                }
            }
        }
        return flags to customs
    }

    fun encodeSplitRules(flags: Set<String>, customDelims: List<String>): String {
        val out = mutableListOf<String>()
        if ("blank_line" in flags) out.add("blank_line")
        if ("newline" in flags) out.add("newline")
        if ("sentence" in flags) out.add("sentence")
        for (raw in customDelims) {
            val c = raw.trim()
            if (c.isNotEmpty()) {
                val enc = try { URLEncoder.encode(c, "UTF-8") } catch (_: Exception) { c }
                out.add("custom_u:$enc")
            }
        }
        return out.joinToString(",")
    }

    fun splitRuleLabel(rule: String, allowGlobal: Boolean): String {
        if (rule.isBlank()) return if (allowGlobal) "跟随全局" else "按句末标点"
        val (flags, customs) = parseSplitRules(rule)
        val labels = mutableListOf<String>()
        if ("blank_line" in flags) labels.add("空行")
        if ("newline" in flags) labels.add("换行")
        if ("sentence" in flags) labels.add("句末标点")
        if (customs.isNotEmpty()) {
            val preview = if (customs.size <= 2) {
                customs.joinToString(" / ")
            } else {
                "${customs.take(2).joinToString(" / ")} 等${customs.size}项"
            }
            labels.add("自定义($preview)")
        }
        return if (labels.isEmpty()) (if (allowGlobal) "跟随全局" else "按句末标点") else labels.joinToString(" + ")
    }

    /**
     * 判断文本是否包含富 Markdown 结构（代码块、表格、标题、多行列表、引用、图片等），
     * 包含时禁止拆分为多条气泡，以免破坏 Markdown 渲染。
     */
    fun containsRichMarkdown(text: String): Boolean {
        if (text.isBlank()) return false
        if (text.contains("```")) return true
        if (RichMediaParser.MD_IMAGE_REGEX.containsMatchIn(text)) return true
        if (Regex("(?m)^#{1,6}\\s+\\S").containsMatchIn(text)) return true
        if (Regex("(?m)^\\|.+\\|\\s*$").containsMatchIn(text) && text.contains("---")) return true
        if (Regex("(?m)^>\\s+\\S").containsMatchIn(text)) return true
        val listLines = Regex("(?m)^\\s*([-*+]|\\d+\\.)\\s+\\S").findAll(text).count()
        if (listLines >= 2) return true
        return false
    }

    fun splitByRule(text: String, rule: String, minLen: Int, maxLen: Int): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return listOf(trimmed)
        if (containsRichMarkdown(trimmed)) return listOf(trimmed)

        if (minLen > 0 && trimmed.length < minLen * 2) {
            return listOf(trimmed)
        }

        val (ruleFlags, customDelims) = parseSplitRules(rule)
        var initial = listOf(trimmed)
        for (delim in customDelims) {
            if (delim.isNotEmpty()) {
                initial = initial.flatMap { it.split(delim) }.map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
        if ("blank_line" in ruleFlags) {
            initial = initial.flatMap { it.split(Regex("\\n{2,}")) }.map { it.trim() }.filter { it.isNotEmpty() }
        }
        if ("newline" in ruleFlags) {
            initial = initial.flatMap { it.split(Regex("\\n+")) }.map { it.trim() }.filter { it.isNotEmpty() }
        }
        if ("sentence" in ruleFlags || (ruleFlags.isEmpty() && customDelims.isEmpty())) {
            initial = initial.flatMap { splitNaturalSentences(it, minAnchor = minLen.coerceAtLeast(4)) }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }

        val expanded = mutableListOf<String>()
        for (seg in initial) {
            if (maxLen > 0 && seg.length > maxLen && !seg.contains("http://") && !seg.contains("https://")) {
                expanded.addAll(splitLongSegmentNaturally(seg, maxLen))
            } else {
                expanded.add(seg)
            }
        }

        if (minLen <= 0 || expanded.size <= 1) {
            return expanded.ifEmpty { listOf(trimmed) }
        }
        val merged = mutableListOf<String>()
        var carry = ""
        for (seg in expanded) {
            val cur = if (carry.isEmpty()) seg else "$carry$seg"
            if (cur.length < minLen) {
                carry = cur
            } else {
                merged.add(cur)
                carry = ""
            }
        }
        if (carry.isNotEmpty()) {
            if (merged.isNotEmpty()) {
                merged[merged.lastIndex] = "${merged.last()}$carry"
            } else {
                merged.add(carry)
            }
        }
        return merged.ifEmpty { listOf(trimmed) }
    }

    /**
     * 从流式缓冲区中提取已经完全到达边界的完整段落，剩余未完结文本留在 buf 中继续等待。
     */
    fun extractReadySegments(buf: StringBuilder, rule: String): List<String> {
        val out = mutableListOf<String>()
        val (ruleFlags, customDelims) = parseSplitRules(rule)
        while (true) {
            val s = buf.toString()
            var cutIdx = -1
            var cutLen = 0
            for (d in customDelims) {
                val i = s.indexOf(d)
                if (i >= 0 && (cutIdx < 0 || i < cutIdx)) {
                    cutIdx = i; cutLen = d.length
                }
            }
            if ("blank_line" in ruleFlags) {
                val i = s.indexOf("\n\n")
                if (i >= 0 && (cutIdx < 0 || i < cutIdx)) {
                    var end = i + 2
                    while (end < s.length && s[end] == '\n') end++
                    cutIdx = i; cutLen = end - i
                }
            }
            if ("newline" in ruleFlags) {
                val i = s.indexOf('\n')
                if (i >= 0 && (cutIdx < 0 || i < cutIdx)) {
                    var end = i + 1
                    while (end < s.length && s[end] == '\n') end++
                    cutIdx = i; cutLen = end - i
                }
            }
            if ("sentence" in ruleFlags || (ruleFlags.isEmpty() && customDelims.isEmpty())) {
                for (i in s.indices) {
                    if (s[i] in charArrayOf('。', '！', '？', '!', '?') && i >= 4) {
                        val end = i + 1
                        if (cutIdx < 0 || end < cutIdx) {
                            cutIdx = end; cutLen = 0
                        }
                        break
                    }
                }
            }
            if (cutIdx < 0) return out
            val seg = s.substring(0, cutIdx).trim()
            buf.delete(0, cutIdx + cutLen)
            if (seg.isNotEmpty()) out.add(seg)
        }
    }

    private fun splitNaturalSentences(text: String, minAnchor: Int): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            sb.append(c)
            val isEnd = c in charArrayOf('。', '！', '？', '!', '?', '~', '～', '…')
            if (isEnd) {
                while (i + 1 < text.length && text[i + 1] in charArrayOf('。', '！', '？', '!', '?', '~', '～', '…', '”', '」', ')', '）')) {
                    i++
                    sb.append(text[i])
                }
                if (sb.length >= minAnchor) {
                    val s = sb.toString().trim()
                    if (s.isNotEmpty()) out.add(s)
                    sb.setLength(0)
                }
            }
            i++
        }
        val rem = sb.toString().trim()
        if (rem.isNotEmpty()) out.add(rem)
        return out
    }

    private fun splitLongSegmentNaturally(seg: String, maxLen: Int): List<String> {
        val out = mutableListOf<String>()
        var rest = seg.trim()
        val strongEnds = charArrayOf('。', '！', '？', '!', '?', '…', '~', '～', '\n')
        val softEnds = charArrayOf('；', ';', '，', ',', '、')
        while (rest.length > maxLen) {
            val searchLimit = (maxLen * 1.15f).toInt().coerceAtMost(rest.length - 1)
            val minCut = (maxLen * 0.45f).toInt().coerceAtLeast(8)
            var cut = -1
            for (i in searchLimit downTo minCut) {
                if (rest[i] in strongEnds) {
                    cut = i + 1
                    break
                }
            }
            if (cut < 0) {
                for (i in searchLimit downTo minCut) {
                    if (rest[i] in softEnds) {
                        cut = i + 1
                        break
                    }
                }
            }
            if (cut < 0) {
                out.add(rest)
                return out
            }
            val head = rest.substring(0, cut).trim()
            if (head.isNotEmpty()) out.add(head)
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }
}
