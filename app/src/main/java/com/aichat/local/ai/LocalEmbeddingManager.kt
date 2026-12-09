package com.aichat.local.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.nio.LongBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * 本机离线深度语义向量引擎（ONNX Runtime + bge-small-zh-v1.5 量化版，512 维真实中文语义向量）：
 * - 模型文件（~24MB）通过国内加速镜像按需下载，不占 APK 体积，下载后永久离线推理
 */
object LocalEmbeddingManager {
    private val dlClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val MODEL_MIRRORS = listOf(
        "https://modelscope.cn/models/Xenova/bge-small-zh-v1.5/resolve/master/onnx/model_quantized.onnx",
        "https://modelscope.cn/models/Maiteka/bge-small-zh-v1.5-onnx/resolve/master/model_qint8.onnx",
        "https://hf-mirror.com/Xenova/bge-small-zh-v1.5/resolve/main/onnx/model_quantized.onnx",
        "https://ghfast.top/https://huggingface.co/Xenova/bge-small-zh-v1.5/resolve/main/onnx/model_quantized.onnx"
    )

    private val VOCAB_MIRRORS = listOf(
        "https://modelscope.cn/models/Xenova/bge-small-zh-v1.5/resolve/master/vocab.txt",
        "https://modelscope.cn/models/Maiteka/bge-small-zh-v1.5-onnx/resolve/master/vocab.txt",
        "https://hf-mirror.com/Xenova/bge-small-zh-v1.5/resolve/main/vocab.txt",
        "https://ghfast.top/https://huggingface.co/Xenova/bge-small-zh-v1.5/resolve/main/vocab.txt"
    )

    @Volatile private var session: OrtSession? = null
    @Volatile private var tokenizer: BertWordPieceTokenizer? = null

    fun modelDir(ctx: Context): File = File(ctx.filesDir, "local_embedding")
    private fun onnxFile(ctx: Context): File = File(modelDir(ctx), "bge_small_zh_q8.onnx")
    private fun vocabFile(ctx: Context): File = File(modelDir(ctx), "vocab.txt")

    fun isInstalled(ctx: Context): Boolean {
        val m = onnxFile(ctx)
        val v = vocabFile(ctx)
        return m.isFile && m.length() > 15_000_000L && v.isFile && v.length() > 30_000L
    }

    fun installedSizeMb(ctx: Context): String {
        val m = onnxFile(ctx)
        if (!m.exists()) return "未安装"
        val total = m.length() + vocabFile(ctx).length()
        return String.format("%.1f MB", total / (1024.0 * 1024.0))
    }

    @Synchronized
    fun deleteModel(ctx: Context) {
        try { session?.close() } catch (_: Exception) {}
        session = null
        tokenizer = null
        modelDir(ctx).deleteRecursively()
    }

    fun downloadAndInstall(
        ctx: Context,
        onProgress: (Int, String) -> Unit
    ): Result<File> {
        val dir = modelDir(ctx).apply { mkdirs() }
        val vTmp = File(ctx.cacheDir, "bge_vocab.tmp")
        val mTmp = File(ctx.cacheDir, "bge_model.tmp")

        val vRes = downloadWithMirrors(VOCAB_MIRRORS, vTmp, 30_000L) { pct, _ ->
            onProgress((pct * 0.08f).toInt().coerceIn(2, 8), "正在下载中文词表...")
        }
        if (vRes.isFailure) return Result.failure(vRes.exceptionOrNull() ?: RuntimeException("词表下载失败"))

        val mRes = downloadWithMirrors(MODEL_MIRRORS, mTmp, 15_000_000L) { pct, msg ->
            onProgress(10 + (pct * 0.88f).toInt().coerceIn(0, 88), msg)
        }
        if (mRes.isFailure) {
            vTmp.delete()
            return Result.failure(mRes.exceptionOrNull() ?: RuntimeException("向量模型下载失败"))
        }

        synchronized(this) {
            try { session?.close() } catch (_: Exception) {}
            session = null
            tokenizer = null
        }
        vTmp.copyTo(vocabFile(ctx), overwrite = true)
        mTmp.copyTo(onnxFile(ctx), overwrite = true)
        vTmp.delete()
        mTmp.delete()
        onProgress(100, "BGE 中文离线向量模型安装完成")
        return Result.success(dir)
    }

    private fun downloadWithMirrors(
        mirrors: List<String>,
        outFile: File,
        minBytes: Long,
        onProgress: (Int, String) -> Unit
    ): Result<File> {
        var lastErr: Exception? = null
        for ((idx, url) in mirrors.withIndex()) {
            try {
                val hint = if (idx == 0) "正在连接国内加速节点..." else "正在切换备用镜像 (${idx + 1}/${mirrors.size})..."
                onProgress(0, hint)
                dlClient.newCall(
                    Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
                ).execute().use { resp ->
                    if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
                    val body = resp.body ?: throw RuntimeException("空响应")
                    val total = body.contentLength()
                    var readSum = 0L
                    val buf = ByteArray(16384)
                    body.byteStream().use { ins ->
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val n = ins.read(buf)
                                if (n <= 0) break
                                fos.write(buf, 0, n)
                                readSum += n
                                val pct = if (total > 0) ((readSum * 100L) / total).toInt().coerceIn(1, 99) else 50
                                val mb = readSum / (1024.0 * 1024.0)
                                val totalStr = if (total > 0) String.format("/%.1fMB", total / (1024.0 * 1024.0)) else ""
                                onProgress(pct, String.format("正在下载 %.1fMB%s", mb, totalStr))
                            }
                        }
                    }
                }
                if (outFile.length() >= minBytes) return Result.success(outFile)
                throw RuntimeException("下载文件不完整")
            } catch (e: Exception) {
                lastErr = e
                outFile.delete()
            }
        }
        return Result.failure(lastErr ?: RuntimeException("所有镜像线路下载失败"))
    }

    @Synchronized
    private fun ensureSession(ctx: Context): Pair<OrtSession, BertWordPieceTokenizer>? {
        if (!isInstalled(ctx)) return null
        val s = session ?: run {
            val env = OrtEnvironment.getEnvironment()
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
            }
            env.createSession(onnxFile(ctx).absolutePath, opts).also { session = it }
        }
        val t = tokenizer ?: BertWordPieceTokenizer(vocabFile(ctx)).also { tokenizer = it }
        return s to t
    }

    fun embed(ctx: Context, input: String): Result<FloatArray> {
        val pair = try {
            ensureSession(ctx)
        } catch (e: Exception) {
            return Result.failure(RuntimeException("加载 ONNX 向量模型失败：${e.message}"))
        } ?: return Result.failure(IllegalStateException("本机离线向量模型尚未下载，请前往向量模型设置下载"))

        val (sess, tok) = pair
        val text = input.trim()
        if (text.isEmpty()) return Result.failure(IllegalArgumentException("输入文本为空"))

        return try {
            val enc = tok.encodeSingle(text, maxLen = 256)
            val env = OrtEnvironment.getEnvironment()
            val shape = longArrayOf(1L, enc.inputIds.size.toLong())
            val tIds = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.inputIds), shape)
            val tMask = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.attentionMask), shape)
            val tTypes = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.tokenTypeIds), shape)
            val inputs = HashMap<String, OnnxTensor>(3)
            val names = sess.inputNames
            if ("input_ids" in names) inputs["input_ids"] = tIds
            if ("attention_mask" in names) inputs["attention_mask"] = tMask
            if ("token_type_ids" in names) inputs["token_type_ids"] = tTypes

            try {
                sess.run(inputs).use { res ->
                    val raw = res[0].value
                    val clsVec: FloatArray = when (raw) {
                        is Array<*> -> {
                            val seq = raw[0]
                            when (seq) {
                                is Array<*> -> (seq[0] as FloatArray).copyOf()
                                is FloatArray -> seq.copyOf()
                                else -> return Result.failure(RuntimeException("不支持的向量输出维度"))
                            }
                        }
                        else -> return Result.failure(RuntimeException("向量输出解析失败"))
                    }
                    // L2 归一化
                    var normSq = 0.0
                    for (v in clsVec) normSq += v * v
                    val norm = sqrt(normSq).toFloat()
                    if (norm > 1e-6f) {
                        for (i in clsVec.indices) clsVec[i] /= norm
                    }
                    Result.success(clsVec)
                }
            } finally {
                tIds.close(); tMask.close(); tTypes.close()
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
