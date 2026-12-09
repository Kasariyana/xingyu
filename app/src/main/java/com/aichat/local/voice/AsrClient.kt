package com.aichat.local.voice

import com.aichat.local.App
import com.aichat.local.model.ProviderConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * OpenAI 兼容在线语音识别客户端（POST /audio/transcriptions）
 * 支持 OpenAI Whisper、硅基流动 SenseVoiceSmall / TeleSpeech、Groq Whisper 及自定义兼容接口。
 */
object AsrClient {

    fun transcribe(provider: ProviderConfig, audioFile: File, language: String = "zh"): Result<String> {
        val base = provider.baseUrl.trim().trimEnd('/')
        if (base.isBlank()) return Result.failure(IllegalArgumentException("ASR 地址为空"))
        val url = if (base.endsWith("/audio/transcriptions")) base else "$base/audio/transcriptions"
        val model = provider.model.ifBlank { "whisper-1" }

        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("language", language)
            .addFormDataPart(
                "file",
                audioFile.name,
                audioFile.asRequestBody("audio/wav".toMediaType())
            )
            .build()

        val rb = Request.Builder().url(url).post(body)
        if (provider.apiKey.isNotBlank()) {
            rb.header("Authorization", "Bearer ${provider.apiKey.trim()}")
        }

        return try {
            App.http.newCall(rb.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(RuntimeException("ASR 错误 (${resp.code}): ${raw.take(180)}"))
                }
                val text = try {
                    JSONObject(raw).optString("text").trim()
                } catch (_: Exception) {
                    raw.trim()
                }
                Result.success(text)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 发送 0.5 秒静音 WAV 测试 ASR 供应商连通性与鉴权
     */
    fun test(cacheDir: File, provider: ProviderConfig): Result<String> {
        val tmp = File(cacheDir, "asr_test_${System.currentTimeMillis()}.wav")
        return try {
            val silence = ByteArray(16000) // 0.5s 16kHz 16-bit mono
            writeWav(tmp, silence, 16000)
            transcribe(provider, tmp).map { txt ->
                if (txt.isBlank()) "连接与鉴权成功" else "连接成功（返回：$txt）"
            }
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            tmp.delete()
        }
    }

    fun writeWav(outFile: File, pcm16: ByteArray, sampleRate: Int = 16000) {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val dataSize = pcm16.size
        val totalSize = 36 + dataSize

        val header = ByteArrayOutputStream(44)
        fun writeStr(s: String) = header.write(s.toByteArray(Charsets.US_ASCII))
        fun writeIntLE(v: Int) {
            header.write(v and 0xFF)
            header.write((v shr 8) and 0xFF)
            header.write((v shr 16) and 0xFF)
            header.write((v shr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            header.write(v and 0xFF)
            header.write((v shr 8) and 0xFF)
        }

        writeStr("RIFF")
        writeIntLE(totalSize)
        writeStr("WAVE")
        writeStr("fmt ")
        writeIntLE(16)
        writeShortLE(1) // PCM
        writeShortLE(channels)
        writeIntLE(sampleRate)
        writeIntLE(byteRate)
        writeShortLE(channels * bitsPerSample / 8)
        writeShortLE(bitsPerSample)
        writeStr("data")
        writeIntLE(dataSize)

        FileOutputStream(outFile).use { fos ->
            fos.write(header.toByteArray())
            fos.write(pcm16)
        }
    }
}
