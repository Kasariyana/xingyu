package com.aichat.local.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import com.aichat.local.model.Character
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * 兼容 SillyTavern（酒馆）角色卡 V2 / V1 的导入与导出：
 * - 支持 PNG 角色卡（解析与写入 PNG tEXt "chara" Base64 块，并自动提取/嵌入头像）
 * - 支持 JSON 角色卡（chara_card_v2 / V1 格式）
 */
object TavernCardCodec {

    private val PNG_SIG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    fun isPng(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        for (i in 0 until 8) if (bytes[i] != PNG_SIG[i]) return false
        return true
    }

    /**
     * 导出为 SillyTavern V2 标准 JSON
     */
    fun exportToV2Json(ch: Character): String {
        val xingyuExt = JSONObject()
            .put("appearance", ch.appearance)
            .put("user_relation", ch.userRelation)
            .put("context_turns", ch.contextTurns)
            .put("memory_enabled", ch.memoryEnabled)
            .put("memory_inject_count", ch.memoryInjectCount)
            .put("split_bubbles", ch.splitBubbles)
            .put("split_rule", ch.splitRule)
            .put("stream_segment", ch.streamSegment)
            .put("tts_voice", ch.ttsVoice)
            .put("tts_style", ch.ttsStyle)

        val data = JSONObject()
            .put("name", ch.name)
            .put("description", ch.systemPrompt)
            .put("personality", "")
            .put("scenario", ch.worldInfo)
            .put("first_mes", ch.greeting)
            .put("mes_example", ch.exampleDialogue)
            .put("system_prompt", ch.replyRules)
            .put("post_history_instructions", "")
            .put("creator_notes", "Exported from 星语 (XingYu)")
            .put("extensions", JSONObject().put("xingyu", xingyuExt))

        return JSONObject()
            .put("spec", "chara_card_v2")
            .put("spec_version", "2.0")
            .put("data", data)
            .toString(2)
    }

    /**
     * 导出为 SillyTavern PNG 角色卡（将 V2 JSON Base64 写入 tEXt "chara" 块）
     */
    fun exportToPngBytes(ch: Character): ByteArray {
        val bmp = loadOrGenerateAvatar(ch)
        val rawPng = ByteArrayOutputStream().use { bos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, bos)
            bos.toByteArray()
        }
        val jsonStr = exportToV2Json(ch)
        val b64 = Base64.encodeToString(jsonStr.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return injectCharaTextChunk(rawPng, b64)
    }

    /**
     * 自动识别 PNG 或 JSON 字节并解析为 Character（PNG 会同时保存头像文件）
     */
    fun importFromBytes(ctx: Context, bytes: ByteArray): Result<Character> {
        return try {
            var avatarPath: String? = null
            val jsonText = if (isPng(bytes)) {
                val extracted = extractCharaTextChunk(bytes)
                    ?: return Result.failure(IllegalArgumentException("该 PNG 不包含酒馆角色卡数据（缺少 chara 块）"))
                val dir = File(ctx.filesDir, "avatars").apply { mkdirs() }
                val out = File(dir, "tavern_${System.currentTimeMillis()}.png")
                out.writeBytes(bytes)
                avatarPath = out.absolutePath
                extracted
            } else {
                String(bytes, Charsets.UTF_8)
            }
            val ch = parseTavernJson(jsonText, avatarPath)
            Result.success(ch)
        } catch (e: Exception) {
            Result.failure(RuntimeException("解析酒馆角色卡失败：${e.message}"))
        }
    }

    fun parseTavernJson(rawJson: String, avatarPath: String?): Character {
        val root = JSONObject(rawJson.trim())
        val d = root.optJSONObject("data") ?: root

        val name = d.optString("name").trim().ifBlank { "酒馆角色" }
        val desc = d.optString("description").trim()
        val personality = d.optString("personality").trim()
        val combinedIdentity = buildString {
            if (desc.isNotEmpty()) append(desc)
            if (personality.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n【性格特征】\n")
                append(personality)
            }
        }
        val sysPrompt = d.optString("system_prompt").trim()
        val postHist = d.optString("post_history_instructions").trim()
        val replyRules = buildString {
            if (sysPrompt.isNotEmpty()) append(sysPrompt)
            if (postHist.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                append(postHist)
            }
        }
        val scenario = d.optString("scenario").trim()
        val firstMes = d.optString("first_mes").trim()
        val mesExample = d.optString("mes_example").trim()

        val ext = d.optJSONObject("extensions")?.optJSONObject("xingyu")
        return Character(
            name = name,
            avatarPath = avatarPath,
            appearance = ext?.optString("appearance", "") ?: "",
            systemPrompt = combinedIdentity,
            replyRules = replyRules,
            exampleDialogue = mesExample,
            worldInfo = scenario,
            greeting = firstMes,
            userRelation = ext?.optString("user_relation", "") ?: "",
            contextTurns = ext?.optInt("context_turns", 10)?.coerceIn(1, 50) ?: 10,
            memoryEnabled = ext?.optBoolean("memory_enabled", true) ?: true,
            memoryInjectCount = ext?.optInt("memory_inject_count", 5)?.coerceIn(0, 30) ?: 5,
            splitBubbles = ext?.optInt("split_bubbles", 0) ?: 0,
            splitRule = ext?.optString("split_rule", "") ?: "",
            streamSegment = ext?.optInt("stream_segment", 0) ?: 0,
            ttsVoice = ext?.optString("tts_voice", "") ?: "",
            ttsStyle = ext?.optString("tts_style", "") ?: ""
        )
    }

    private fun extractCharaTextChunk(png: ByteArray): String? {
        var offset = 8
        var fallbackV2: String? = null
        while (offset + 12 <= png.size) {
            val len = ByteBuffer.wrap(png, offset, 4).order(ByteOrder.BIG_ENDIAN).int
            if (len < 0 || offset + 12 + len > png.size) break
            val type = String(png, offset + 4, 4, Charsets.US_ASCII)
            if (type == "tEXt") {
                val dataStart = offset + 8
                var nullIdx = -1
                for (i in 0 until len) {
                    if (png[dataStart + i] == 0.toByte()) {
                        nullIdx = i
                        break
                    }
                }
                if (nullIdx > 0) {
                    val key = String(png, dataStart, nullIdx, Charsets.ISO_8859_1)
                    if (key.equals("ccv3", true) || key.equals("chara", true)) {
                        val b64 = String(png, dataStart + nullIdx + 1, len - nullIdx - 1, Charsets.ISO_8859_1).trim()
                        val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                        if (key.equals("ccv3", true)) return decoded
                        fallbackV2 = decoded
                    }
                }
            }
            if (type == "IEND") break
            offset += 12 + len
        }
        return fallbackV2
    }

    private fun injectCharaTextChunk(png: ByteArray, base64Value: String): ByteArray {
        val out = ByteArrayOutputStream(png.size + base64Value.length + 32)
        out.write(png, 0, 8)
        var offset = 8
        var inserted = false
        while (offset + 12 <= png.size) {
            val len = ByteBuffer.wrap(png, offset, 4).order(ByteOrder.BIG_ENDIAN).int
            if (len < 0 || offset + 12 + len > png.size) break
            val type = String(png, offset + 4, 4, Charsets.US_ASCII)
            val chunkTotal = 12 + len

            // 跳过旧的 chara/ccv3 块
            var skip = false
            if (type == "tEXt") {
                val dataStart = offset + 8
                val prefix = String(png, dataStart, minOf(len, 6), Charsets.ISO_8859_1)
                if (prefix.startsWith("chara\u0000") || prefix.startsWith("ccv3\u0000")) skip = true
            }
            if (type == "IEND" && !inserted) {
                writeTextChunk(out, "chara", base64Value)
                inserted = true
            }
            if (!skip) {
                out.write(png, offset, chunkTotal)
            }
            offset += chunkTotal
            if (type == "IEND") break
        }
        return out.toByteArray()
    }

    private fun writeTextChunk(out: ByteArrayOutputStream, keyword: String, value: String) {
        val keyBytes = keyword.toByteArray(Charsets.ISO_8859_1)
        val valBytes = value.toByteArray(Charsets.ISO_8859_1)
        val data = ByteArray(keyBytes.size + 1 + valBytes.size)
        System.arraycopy(keyBytes, 0, data, 0, keyBytes.size)
        data[keyBytes.size] = 0
        System.arraycopy(valBytes, 0, data, keyBytes.size + 1, valBytes.size)

        val typeBytes = "tEXt".toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }.value.toInt()

        out.write(intToBE(data.size))
        out.write(typeBytes)
        out.write(data)
        out.write(intToBE(crc))
    }

    private fun intToBE(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()

    private fun loadOrGenerateAvatar(ch: Character): Bitmap {
        val path = ch.avatarPath
        if (!path.isNullOrBlank() && File(path).exists()) {
            BitmapFactory.decodeFile(path)?.let { return it }
        }
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor("#4F46E5"))
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 220f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val fm = tp.fontMetrics
        val cy = size / 2f - (fm.ascent + fm.descent) / 2f
        val label = ch.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "A"
        c.drawText(label, size / 2f, cy, tp)
        return bmp
    }
}
