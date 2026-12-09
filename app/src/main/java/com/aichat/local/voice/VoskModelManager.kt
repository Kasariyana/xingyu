package com.aichat.local.voice

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * 本地离线语音识别模型管理器（内置多条中国大陆可访问加速镜像，自动轮询回退，不在 UI 外显地址）。
 */
object VoskModelManager {
    private val dlClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // 多条中国大陆可用镜像源（优先魔搭社区 ModelScope 阿里云 CDN，自动轮询回退）
    private val CHINA_MIRRORS = listOf(
        "https://modelscope.cn/models/Bovin12/vosk-model-small-cn-0.22/resolve/master/vosk-model-small-cn-0.22.zip",
        "https://ghfast.top/https://github.com/kercre123/vosk-models/raw/main/vosk-model-small-cn-0.22.zip",
        "https://gh-proxy.com/https://github.com/kercre123/vosk-models/raw/main/vosk-model-small-cn-0.22.zip",
        "https://hf-mirror.com/localstack/vosk-models/resolve/main/vosk-model-small-cn-0.22.zip",
        "https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip"
    )

    fun modelDir(ctx: Context): File = File(ctx.filesDir, "vosk_model")

    fun isInstalled(ctx: Context): Boolean {
        val dir = modelDir(ctx)
        return dir.isDirectory && File(dir, "am").exists() && File(dir, "conf").exists()
    }

    fun installedSizeMb(ctx: Context): String {
        val dir = modelDir(ctx)
        if (!dir.exists()) return "未安装"
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return String.format("%.1f MB", total / (1024.0 * 1024.0))
    }

    fun deleteModel(ctx: Context) {
        modelDir(ctx).deleteRecursively()
    }

    fun downloadAndInstall(
        ctx: Context,
        onProgress: (Int, String) -> Unit
    ): Result<File> {
        val zipFile = File(ctx.cacheDir, "vosk_model_dl.zip")
        var lastErr: Exception? = null
        var downloaded = false

        for ((idx, mirrorUrl) in CHINA_MIRRORS.withIndex()) {
            try {
                val hint = if (idx == 0) {
                    "正在连接国内加速节点..."
                } else {
                    "正在切换备用加速线路 (${idx + 1}/${CHINA_MIRRORS.size})..."
                }
                onProgress(0, hint)
                val req = Request.Builder().url(mirrorUrl).header("User-Agent", "Mozilla/5.0").build()
                dlClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
                    val body = resp.body ?: throw RuntimeException("空响应")
                    val total = body.contentLength()
                    var readSum = 0L
                    val buf = ByteArray(16384)
                    body.byteStream().use { ins ->
                        FileOutputStream(zipFile).use { fos ->
                            while (true) {
                                val n = ins.read(buf)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                                readSum += n
                                val pct = if (total > 0) ((readSum * 85L) / total).toInt() else 40
                                val mb = readSum / (1024.0 * 1024.0)
                                val totalStr = if (total > 0) String.format("/%.1fMB", total / (1024.0 * 1024.0)) else ""
                                onProgress(pct.coerceIn(1, 85), String.format("正在下载 %.1fMB%s", mb, totalStr))
                            }
                        }
                    }
                }
                if (zipFile.length() > 10 * 1024 * 1024) {
                    downloaded = true
                    break
                } else {
                    throw RuntimeException("下载文件不完整")
                }
            } catch (e: Exception) {
                lastErr = e
                zipFile.delete()
            }
        }

        if (!downloaded) {
            return Result.failure(lastErr ?: RuntimeException("所有国内镜像线路均连接失败，请检查网络"))
        }

        return try {
            onProgress(88, "正在解压语音模型...")
            val target = modelDir(ctx)
            target.deleteRecursively()
            target.mkdirs()

            ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                var entry = zis.nextEntry
                val buf = ByteArray(16384)
                while (entry != null) {
                    val rawName = entry.name.replace('\\', '/')
                    val relName = if (rawName.contains('/')) rawName.substringAfter('/') else rawName
                    if (relName.isNotEmpty() && !relName.contains("..")) {
                        val outFile = File(target, relName)
                        if (entry.isDirectory) outFile.mkdirs()
                        else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                while (true) {
                                    val n = zis.read(buf)
                                    if (n <= 0) break
                                    fos.write(buf, 0, n)
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            zipFile.delete()
            if (!isInstalled(ctx)) {
                target.deleteRecursively()
                return Result.failure(RuntimeException("模型文件校验失败"))
            }
            onProgress(100, "安装完成")
            Result.success(target)
        } catch (e: Exception) {
            zipFile.delete()
            Result.failure(e)
        }
    }
}
