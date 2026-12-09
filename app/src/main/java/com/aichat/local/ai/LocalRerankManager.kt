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
import kotlin.math.exp

/**
 * 本机离线 Rerank 重排序引擎（ONNX Runtime 量化版 Cross-Encoder，~23MB）：
 * - 按需通过国内加速镜像下载，离线运行，零 API 费用
 */
object LocalRerankManager {
    private val dlClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val MODEL_MIRRORS = listOf(
        "https://modelscope.cn/models/dengcao/ms-marco-MiniLM-L6-v2/resolve/master/onnx/model_qint8_arm64.onnx",
        "https://modelscope.cn/models/cross-encoder/ms-marco-MiniLM-L6-v2/resolve/master/onnx/model_qint8_arm64.onnx",
        "https://hf-mirror.com/Xenova/ms-marco-MiniLM-L-6-v2/resolve/main/onnx/model_quantized.onnx",
        "https://ghfast.top/https://huggingface.co/Xenova/ms-marco-MiniLM-L-6-v2/resolve/main/onnx/model_quantized.onnx"
    )

    private val VOCAB_MIRRORS = listOf(
        "https://modelscope.cn/models/dengcao/ms-marco-MiniLM-L6-v2/resolve/master/vocab.txt",
        "https://modelscope.cn/models/cross-encoder/ms-marco-MiniLM-L6-v2/resolve/master/vocab.txt",
        "https://hf-mirror.com/Xenova/ms-marco-MiniLM-L-6-v2/resolve/main/vocab.txt",
        "https://ghfast.top/https://huggingface.co/Xenova/ms-marco-MiniLM-L-6-v2/resolve/main/vocab.txt"
    )

    @Volatile private var session: OrtSession? = null
    @Volatile private var tokenizer: BertWordPieceTokenizer? = null

    fun modelDir(ctx: Context): File = File(ctx.filesDir, "local_rerank")
    private fun onnxFile(ctx: Context): File = File(modelDir(ctx), "minilm_rerank_q8.onnx")
    private fun vocabFile(ctx: Context): File = File(modelDir(ctx), "vocab.txt")

    fun isInstalled(ctx: Context): Boolean {
        val m = onnxFile(ctx)
        val v = vocabFile(ctx)
        return m.isFile && m.length() > 15_000_000L && v.isFile && v.length() > 50_000L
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
        val vTmp = File(ctx.cacheDir, "rr_vocab.tmp")
        val mTmp = File(ctx.cacheDir, "rr_model.tmp")

        val vRes = downloadWithMirrors(VOCAB_MIRRORS, vTmp, 50_000L) { pct, _ ->
            onProgress((pct * 0.08f).toInt().coerceIn(2, 8), "正在下载重排序词表...")
        }
        if (vRes.isFailure) return Result.failure(vRes.exceptionOrNull() ?: RuntimeException("词表下载失败"))

        val mRes = downloadWithMirrors(MODEL_MIRRORS, mTmp, 15_000_000L) { pct, msg ->
            onProgress(10 + (pct * 0.88f).toInt().coerceIn(0, 88), msg)
        }
        if (mRes.isFailure) {
            vTmp.delete()
            return Result.failure(mRes.exceptionOrNull() ?: RuntimeException("重排序模型下载失败"))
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
        onProgress(100, "本机离线重排序模型安装完成")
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
            val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
            env.createSession(onnxFile(ctx).absolutePath, opts).also { session = it }
        }
        val t = tokenizer ?: BertWordPieceTokenizer(vocabFile(ctx)).also { tokenizer = it }
        return s to t
    }

    fun rerank(ctx: Context, query: String, documents: List<String>, topN: Int): Result<List<Pair<Int, Float>>> {
        if (documents.isEmpty()) return Result.success(emptyList())
        val pair = try {
            ensureSession(ctx)
        } catch (e: Exception) {
            return Result.failure(RuntimeException("加载离线 Rerank 模型失败：${e.message}"))
        } ?: return Result.failure(IllegalStateException("本机离线重排序模型尚未下载"))

        val (sess, tok) = pair
        val env = OrtEnvironment.getEnvironment()
        val scored = ArrayList<Pair<Int, Float>>(documents.size)

        return try {
            documents.forEachIndexed { idx, doc ->
                val enc = tok.encodePair(query, doc, maxLen = 280)
                val shape = longArrayOf(1L, enc.inputIds.size.toLong())
                val tIds = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.inputIds), shape)
                val tMask = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.attentionMask), shape)
                val tTypes = OnnxTensor.createTensor(env, LongBuffer.wrap(enc.tokenTypeIds), shape)
                val inputs = HashMap<String, OnnxTensor>(3)
                val names = sess.inputNames
                if ("input_ids" in names) inputs["input_ids"] = tIds
                if ("attention_mask" in names) inputs["attention_mask"] = tMask
                if ("token_type_ids" in names) inputs["token_type_ids"] = tTypes
                val logit = try {
                    sess.run(inputs).use { res ->
                        val raw = res[0].value
                        when (raw) {
                            is Array<*> -> (raw[0] as FloatArray).firstOrNull() ?: 0f
                            is FloatArray -> raw.firstOrNull() ?: 0f
                            else -> 0f
                        }
                    }
                } finally {
                    tIds.close(); tMask.close(); tTypes.close()
                }
                val prob = (1.0 / (1.0 + exp(-logit.toDouble()))).toFloat()
                scored.add(idx to prob)
            }
            Result.success(scored.sortedByDescending { it.second }.take(topN))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
