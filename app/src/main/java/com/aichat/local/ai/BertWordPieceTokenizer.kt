package com.aichat.local.ai

import java.io.File

/**
 * 纯 Kotlin BERT WordPiece 分词器：
 * 同时服务于本机 ONNX Embedding（bge-small-zh-v1.5）与本机 ONNX Rerank 模型。
 */
class BertWordPieceTokenizer(vocabFile: File) {

    data class Encoded(
        val inputIds: LongArray,
        val attentionMask: LongArray,
        val tokenTypeIds: LongArray
    )

    private val vocab = HashMap<String, Int>(24000)
    private val clsId: Int
    private val sepId: Int
    private val unkId: Int

    init {
        var idx = 0
        vocabFile.forEachLine(Charsets.UTF_8) { line ->
            val t = line.trim()
            if (t.isNotEmpty()) vocab[t] = idx
            idx++
        }
        clsId = vocab["[CLS]"] ?: 101
        sepId = vocab["[SEP]"] ?: 102
        unkId = vocab["[UNK]"] ?: 100
    }

    fun encodeSingle(text: String, maxLen: Int = 256): Encoded {
        val tokens = tokenize(text).take((maxLen - 2).coerceAtLeast(1))
        val len = tokens.size + 2
        val ids = LongArray(len)
        val mask = LongArray(len) { 1L }
        val types = LongArray(len) { 0L }
        ids[0] = clsId.toLong()
        for (i in tokens.indices) ids[i + 1] = tokens[i].toLong()
        ids[len - 1] = sepId.toLong()
        return Encoded(ids, mask, types)
    }

    fun encodePair(query: String, doc: String, maxLen: Int = 320): Encoded {
        val qTokens = tokenize(query).take(96)
        val dMax = (maxLen - 3 - qTokens.size).coerceAtLeast(16)
        val dTokens = tokenize(doc).take(dMax)
        val len = qTokens.size + dTokens.size + 3
        val ids = LongArray(len)
        val mask = LongArray(len) { 1L }
        val types = LongArray(len)
        var p = 0
        ids[p] = clsId.toLong(); types[p] = 0L; p++
        for (t in qTokens) { ids[p] = t.toLong(); types[p] = 0L; p++ }
        ids[p] = sepId.toLong(); types[p] = 0L; p++
        for (t in dTokens) { ids[p] = t.toLong(); types[p] = 1L; p++ }
        ids[p] = sepId.toLong(); types[p] = 1L
        return Encoded(ids, mask, types)
    }

    private fun tokenize(raw: String): List<Int> {
        val basic = basicTokenize(raw)
        val out = ArrayList<Int>(basic.size + 8)
        for (word in basic) {
            if (word.length == 1 && isCjk(word[0])) {
                out.add(vocab[word] ?: unkId)
                continue
            }
            val direct = vocab[word]
            if (direct != null) {
                out.add(direct)
                continue
            }
            var start = 0
            val subIds = ArrayList<Int>()
            var bad = false
            while (start < word.length) {
                var end = word.length
                var found: Int? = null
                while (start < end) {
                    var sub = word.substring(start, end)
                    if (start > 0) sub = "##$sub"
                    val id = vocab[sub]
                    if (id != null) {
                        found = id
                        break
                    }
                    end--
                }
                if (found == null) {
                    bad = true
                    break
                }
                subIds.add(found)
                start = end
            }
            if (bad) out.add(unkId) else out.addAll(subIds)
        }
        return out
    }

    private fun basicTokenize(raw: String): List<String> {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw.lowercase()) {
            when {
                isCjk(ch) -> sb.append(' ').append(ch).append(' ')
                ch.isWhitespace() -> sb.append(' ')
                isPunct(ch) -> sb.append(' ').append(ch).append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString().split(' ').filter { it.isNotEmpty() }
    }

    private fun isCjk(c: Char): Boolean = c in '\u4e00'..'\u9fff' || c in '\u3400'..'\u4dbf'

    private fun isPunct(c: Char): Boolean {
        val t = Character.getType(c)
        return t == Character.CONNECTOR_PUNCTUATION.toInt() ||
            t == Character.DASH_PUNCTUATION.toInt() ||
            t == Character.START_PUNCTUATION.toInt() ||
            t == Character.END_PUNCTUATION.toInt() ||
            t == Character.OTHER_PUNCTUATION.toInt() ||
            t == Character.MATH_SYMBOL.toInt()
    }
}
