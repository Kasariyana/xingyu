package com.aichat.local.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.aichat.local.App
import okhttp3.Request
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

enum class DownloadedKind {
    IMAGE,
    VIDEO,
    FILE
}

data class DownloadedFile(
    val file: File,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val kind: DownloadedKind,
    val durationSec: Int = 0
)

/**
 * 统一内置下载与本地文件沙箱管理器：
 * - 使用 OkHttp 流式下载网络图片、视频及通用文件到应用私有目录，避免外链失效与内存溢出
 * - 自动识别 MIME / 文件名 / 媒体类型（图片 -> IMAGE、视频 -> VIDEO、其余 -> FILE）
 * - 提供系统 FileProvider 外部打开、分享与写入系统「下载/XingYu」目录能力
 */
object FileDownloadManager {

    private const val TAG = "FileDownload"
    const val MAX_IMAGE_BYTES = 20L * 1024 * 1024
    const val MAX_FILE_BYTES = 80L * 1024 * 1024

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif")
    private val VIDEO_EXTS = setOf("mp4", "webm", "mov", "mkv", "m4v", "3gp")
    private val TEXT_EXTS = setOf(
        "txt", "md", "markdown", "json", "csv", "xml", "yaml", "yml",
        "log", "ini", "conf", "kt", "java", "py", "js", "ts", "html", "htm", "css", "sh", "sql"
    )

    fun download(
        ctx: Context,
        url: String,
        preferredName: String? = null,
        expectKind: DownloadedKind? = null,
        maxBytes: Long = if (expectKind == DownloadedKind.IMAGE) MAX_IMAGE_BYTES else MAX_FILE_BYTES
    ): Result<DownloadedFile> {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            return Result.failure(IllegalArgumentException("仅支持 http/https 下载链接"))
        }
        return try {
            val origin = try {
                val u = URI(cleanUrl)
                "${u.scheme}://${u.host}"
            } catch (_: Exception) {
                ""
            }
            val reqBuilder = Request.Builder()
                .url(cleanUrl)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
                )
            if (origin.isNotBlank()) {
                reqBuilder.header("Referer", "$origin/")
            }
            App.http.newCall(reqBuilder.get().build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(RuntimeException("下载失败 (HTTP ${resp.code})"))
                }
                val body = resp.body ?: return Result.failure(RuntimeException("响应内容为空"))
                val rawCt = resp.header("Content-Type").orEmpty().substringBefore(";").trim().lowercase(Locale.US)
                val contentDisp = resp.header("Content-Disposition").orEmpty()
                val contentLen = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                if (contentLen > maxBytes) {
                    return Result.failure(RuntimeException("文件过大（超过 ${maxBytes / (1024 * 1024)}MB 限制）"))
                }

                val inferredName = resolveDisplayName(cleanUrl, preferredName, contentDisp, rawCt)
                val ext = inferredName.substringAfterLast('.', "").lowercase(Locale.US)
                val detectedKind = detectKind(rawCt, ext, expectKind)

                if ((expectKind == DownloadedKind.IMAGE || expectKind == DownloadedKind.VIDEO) &&
                    (rawCt.contains("text/html") || rawCt.contains("application/json"))
                ) {
                    return Result.failure(RuntimeException("链接返回的不是有效的媒体文件 ($rawCt)"))
                }
                if (detectedKind == DownloadedKind.FILE && rawCt.contains("text/html") &&
                    !ext.equals("html", true) && !ext.equals("htm", true)
                ) {
                    return Result.failure(RuntimeException("链接返回的是网页而非可下载文件"))
                }

                val subDir = when (detectedKind) {
                    DownloadedKind.IMAGE -> "media/images"
                    DownloadedKind.VIDEO -> "media/videos"
                    DownloadedKind.FILE -> "media/files"
                }
                val dir = File(ctx.filesDir, subDir).apply { mkdirs() }
                val safeDiskName = "${System.currentTimeMillis()}_${(100..999).random()}_${sanitizeFileName(inferredName)}"
                val outFile = File(dir, safeDiskName)

                var total = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    outFile.outputStream().use { output ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > maxBytes) {
                                outFile.delete()
                                return Result.failure(RuntimeException("文件超过 ${maxBytes / (1024 * 1024)}MB 大小限制"))
                            }
                            output.write(buf, 0, n)
                        }
                    }
                }
                if (total < 64L && detectedKind != DownloadedKind.FILE) {
                    outFile.delete()
                    return Result.failure(RuntimeException("下载的媒体文件过小或已失效"))
                }
                val durSec = if (detectedKind == DownloadedKind.VIDEO) probeVideoDurationSec(outFile) else 0
                val finalMime = rawCt.ifBlank { guessMimeType(inferredName) }
                AppLogger.i(TAG, "Downloaded $detectedKind: $inferredName (${total}B)")
                Result.success(
                    DownloadedFile(
                        file = outFile,
                        displayName = inferredName,
                        mimeType = finalMime,
                        sizeBytes = total,
                        kind = detectedKind,
                        durationSec = durSec
                    )
                )
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Download failed ($cleanUrl): ${e.message}")
            Result.failure(e)
        }
    }

    fun createLocalTextFile(ctx: Context, fileName: String, content: String): Result<DownloadedFile> {
        return try {
            val cleanName = sanitizeFileName(fileName.trim().ifBlank { "document.txt" }).let {
                if (it.contains('.')) it else "$it.txt"
            }
            val dir = File(ctx.filesDir, "media/files").apply { mkdirs() }
            val outFile = File(dir, "${System.currentTimeMillis()}_${(100..999).random()}_$cleanName")
            val bytes = content.toByteArray(Charsets.UTF_8)
            outFile.writeBytes(bytes)
            Result.success(
                DownloadedFile(
                    file = outFile,
                    displayName = cleanName,
                    mimeType = guessMimeType(cleanName),
                    sizeBytes = bytes.size.toLong(),
                    kind = DownloadedKind.FILE
                )
            )
        } catch (e: Exception) {
            AppLogger.w(TAG, "createLocalTextFile failed: ${e.message}")
            Result.failure(e)
        }
    }

    fun isTextPreviewable(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in TEXT_EXTS
    }

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext == "md" || ext == "markdown") return "text/markdown"
        if (ext == "json") return "application/json"
        if (ext == "csv") return "text/csv"
        if (ext == "mp4") return "video/mp4"
        if (ext == "webm") return "video/webm"
        if (ext == "pdf") return "application/pdf"
        if (ext == "zip") return "application/zip"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun openWithExternalApp(ctx: Context, file: File, mimeType: String? = null): Boolean {
        return try {
            val uri: Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val mime = mimeType?.takeIf { it.isNotBlank() } ?: guessMimeType(file.name)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, "选择应用打开"))
            true
        } catch (e: Exception) {
            AppLogger.w(TAG, "openWithExternalApp failed: ${e.message}")
            false
        }
    }

    fun shareFile(ctx: Context, file: File, displayName: String, mimeType: String? = null): Boolean {
        return try {
            val uri: Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val mime = mimeType?.takeIf { it.isNotBlank() } ?: guessMimeType(displayName)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, displayName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, "分享文件"))
            true
        } catch (e: Exception) {
            AppLogger.w(TAG, "shareFile failed: ${e.message}")
            false
        }
    }

    fun saveToPublicDownloads(ctx: Context, sourceFile: File, displayName: String, mimeType: String? = null): Result<String> {
        return try {
            val safeName = sanitizeFileName(displayName.ifBlank { sourceFile.name })
            val mime = mimeType?.takeIf { it.isNotBlank() } ?: guessMimeType(safeName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/XingYu")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return Result.failure(RuntimeException("无法创建下载文件"))
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: return Result.failure(RuntimeException("无法写入下载文件"))
                Result.success("下载/XingYu/$safeName")
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "XingYu").apply { mkdirs() }
                val dest = File(dir, safeName)
                sourceFile.copyTo(dest, overwrite = true)
                Result.success(dest.absolutePath)
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "saveToPublicDownloads failed: ${e.message}")
            Result.failure(e)
        }
    }

    internal fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
            .replace("..", "_")
            .replace(Regex("_+"), "_")
            .trim('.', ' ')
        return cleaned.ifBlank { "file_${System.currentTimeMillis()}" }.take(96)
    }

    internal fun resolveDisplayName(
        url: String,
        preferredName: String?,
        contentDisposition: String,
        mimeType: String
    ): String {
        val pref = preferredName?.trim().orEmpty()
        if (pref.isNotEmpty()) {
            return ensureExtension(sanitizeFileName(pref), mimeType)
        }
        val cdMatch = Regex("filename\\*?=(?:UTF-8''|\"?)([^\";\\r\\n]+)", RegexOption.IGNORE_CASE).find(contentDisposition)
        if (cdMatch != null) {
            val decoded = try {
                URLDecoder.decode(cdMatch.groupValues[1].trim('"', ' '), "UTF-8")
            } catch (_: Exception) {
                cdMatch.groupValues[1].trim('"', ' ')
            }
            if (decoded.isNotBlank()) return ensureExtension(sanitizeFileName(decoded), mimeType)
        }
        val urlSegment = try {
            val path = URI(url).path.orEmpty()
            val seg = path.substringAfterLast('/').trim()
            if (seg.isNotBlank()) URLDecoder.decode(seg, "UTF-8") else ""
        } catch (_: Exception) {
            ""
        }
        if (urlSegment.isNotBlank() && urlSegment.contains('.')) {
            return ensureExtension(sanitizeFileName(urlSegment), mimeType)
        }
        val ext = extFromMime(mimeType).ifBlank { "bin" }
        return "file_${System.currentTimeMillis()}.$ext"
    }

    private fun ensureExtension(name: String, mimeType: String): String {
        if (name.contains('.') && name.substringAfterLast('.').length in 1..6) return name
        val ext = extFromMime(mimeType)
        return if (ext.isNotBlank()) "$name.$ext" else name
    }

    private fun extFromMime(mime: String): String = when (mime.lowercase(Locale.US)) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/quicktime" -> "mov"
        "application/pdf" -> "pdf"
        "application/zip" -> "zip"
        "text/plain" -> "txt"
        "text/markdown" -> "md"
        "application/json" -> "json"
        "text/csv" -> "csv"
        else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty()
    }

    internal fun detectKind(mimeType: String, ext: String, expectKind: DownloadedKind?): DownloadedKind {
        val m = mimeType.lowercase(Locale.US)
        val e = ext.lowercase(Locale.US)
        if (m.startsWith("image/") || e in IMAGE_EXTS) return DownloadedKind.IMAGE
        if (m.startsWith("video/") || e in VIDEO_EXTS) return DownloadedKind.VIDEO
        return expectKind ?: DownloadedKind.FILE
    }

    private fun probeVideoDurationSec(file: File): Int {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            ((ms + 500L) / 1000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            0
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }
}
