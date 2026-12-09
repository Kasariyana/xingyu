package com.aichat.local.ai

import android.content.Context
import android.util.Base64
import com.aichat.local.App
import com.aichat.local.model.ProviderConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File

/**
 * OpenAI 兼容图片生成客户端（POST /images/generations）
 * 支持返回 b64_json 或图片 URL 自动下载到本地。
 */
object ImageGenClient {

    /**
     * 构造真实手机拍摄画质的英文自然语言提示词：
     * - 自拍/本人出镜：iPhone 前置镜头真实自拍视角与质感
     * - 其余所有画面：iPhone 后置镜头真实随手拍画质
     */
    fun buildRealisticPhotoPrompt(isSelfie: Boolean, appearance: String, desc: String): String {
        val cleanDesc = desc.trim().trimEnd(',', '.', '，', '。')
        val cleanApp = appearance.trim().trimEnd(',', '.', '，', '。')
        return if (isSelfie) {
            buildList {
                add("candid iPhone front-facing camera selfie")
                if (cleanApp.isNotEmpty()) add(cleanApp)
                if (cleanDesc.isNotEmpty()) add(cleanDesc)
                add("handheld arm's-length angle, natural unedited skin texture, realistic ambient lighting, slight smartphone front-camera perspective, authentic everyday snapshot, natural colors, no studio lighting, no heavy filter")
            }.joinToString(", ")
        } else {
            buildList {
                add("candid iPhone rear camera photograph")
                if (cleanDesc.isNotEmpty()) add(cleanDesc)
                add("26mm smartphone wide lens, natural ambient lighting, realistic depth of field, unedited everyday life snapshot, true-to-life colors with subtle natural grain, authentic smartphone camera quality")
            }.joinToString(", ")
        }
    }

    fun generate(ctx: Context, provider: ProviderConfig, prompt: String, size: String = "1024x1024"): Result<File> {
        val base = provider.baseUrl.trim().trimEnd('/')
        if (base.isBlank() || provider.model.isBlank()) {
            return Result.failure(IllegalStateException("生图供应商配置不完整"))
        }
        val url = if (base.endsWith("/images/generations")) base else "$base/images/generations"
        val body = JSONObject()
            .put("model", provider.model)
            .put("prompt", prompt.trim())
            .put("n", 1)
            .put("size", size)

        val rb = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (provider.apiKey.isNotBlank()) {
            rb.header("Authorization", "Bearer ${provider.apiKey.trim()}")
        }

        return try {
            App.http.newCall(rb.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return Result.failure(RuntimeException("生图错误 (${resp.code}): ${raw.take(180)}"))
                }
                val root = JSONObject(raw)
                val first = root.optJSONArray("data")?.optJSONObject(0)
                    ?: root.optJSONArray("images")?.optJSONObject(0)
                    ?: return Result.failure(RuntimeException("生图接口未返回图片数据"))

                val dir = File(ctx.filesDir, "media/images").apply { mkdirs() }
                val outFile = File(dir, "gen_${System.currentTimeMillis()}.png")

                val b64 = first.optString("b64_json").trim()
                val imgUrl = first.optString("url").trim()
                if (b64.isNotEmpty()) {
                    outFile.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                    Result.success(outFile)
                } else if (imgUrl.isNotEmpty()) {
                    val dlReq = Request.Builder().url(imgUrl).get().build()
                    App.http.newCall(dlReq).execute().use { dlResp ->
                        if (!dlResp.isSuccessful) {
                            return Result.failure(RuntimeException("下载生成图片失败 (${dlResp.code})"))
                        }
                        val bytes = dlResp.body?.bytes() ?: return Result.failure(RuntimeException("空图片内容"))
                        outFile.writeBytes(bytes)
                        Result.success(outFile)
                    }
                } else {
                    Result.failure(RuntimeException("返回中缺少 url 或 b64_json"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
