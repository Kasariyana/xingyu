package com.aichat.local.ui.chat

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderKind
import com.aichat.local.voice.AsrClient
import com.aichat.local.voice.VoskModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 聊天页按住说话录音与离线/在线语音识别（ASR）控制器。
 */
class ChatVoiceRecorder(
    private val activity: AppCompatActivity,
    private val db: AppDatabase,
    private val btnHoldToTalk: TextView,
    private val recordOverlay: View,
    private val tvRecordState: TextView,
    private val tvRecordHint: TextView,
    private val isAsrReady: () -> Boolean,
    private val onAsrNotConfigured: () -> Unit,
    private val onTranscribedText: (String) -> Unit
) {
    private var pcmRecord: AudioRecord? = null
    private val isRecordingAudio = AtomicBoolean(false)
    private var pcmBuffer = ByteArrayOutputStream()
    private var recordStartMs = 0L
    private var recordCancelled = false
    private var cachedVoskModel: Model? = null

    @SuppressLint("ClickableViewAccessibility")
    fun attach() {
        var downY = 0f
        btnHoldToTalk.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    if (!isAsrReady()) {
                        onAsrNotConfigured()
                        return@setOnTouchListener true
                    }
                    if (ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        ActivityCompat.requestPermissions(activity, arrayOf(Manifest.permission.RECORD_AUDIO), 202)
                        return@setOnTouchListener true
                    }
                    downY = ev.y
                    recordCancelled = false
                    btnHoldToTalk.text = "松开 结束"
                    startRecording()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val cancel = (downY - ev.y) > 120f
                    if (cancel != recordCancelled) {
                        recordCancelled = cancel
                        tvRecordState.text = if (cancel) "松开取消发送" else "正在录音..."
                        tvRecordHint.text = if (cancel) "已取消" else "上滑取消"
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    btnHoldToTalk.text = "按住 说话"
                    finishRecording()
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRecording() {
        cancel()
        try {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                Toast.makeText(activity, "麦克风初始化失败", Toast.LENGTH_SHORT).show()
                return
            }
            pcmRecord = rec
            pcmBuffer = ByteArrayOutputStream()
            isRecordingAudio.set(true)
            recordStartMs = SystemClock.elapsedRealtime()
            recordOverlay.visibility = View.VISIBLE
            tvRecordState.text = "正在录音..."
            tvRecordHint.text = "上滑取消，松开识别发送"

            rec.startRecording()
            activity.lifecycleScope.launch(Dispatchers.IO) {
                val buf = ByteArray(2048)
                while (isRecordingAudio.get()) {
                    val n = try { rec.read(buf, 0, buf.size) } catch (_: Exception) { -1 }
                    if (n > 0) {
                        synchronized(pcmBuffer) { pcmBuffer.write(buf, 0, n) }
                    }
                }
            }
        } catch (e: Exception) {
            Toast.makeText(activity, "录音启动失败: ${e.message}", Toast.LENGTH_SHORT).show()
            cancel()
        }
    }

    private fun finishRecording() {
        val wasRecording = isRecordingAudio.getAndSet(false)
        val rec = pcmRecord
        pcmRecord = null
        try { rec?.stop() } catch (_: Exception) {}
        try { rec?.release() } catch (_: Exception) {}

        val durMs = SystemClock.elapsedRealtime() - recordStartMs
        val pcmBytes = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        pcmBuffer = ByteArrayOutputStream()

        if (!wasRecording || recordCancelled) {
            recordOverlay.visibility = View.GONE
            return
        }
        if (durMs < 400L || pcmBytes.size < 3200) {
            recordOverlay.visibility = View.GONE
            Toast.makeText(activity, "说话时间太短", Toast.LENGTH_SHORT).show()
            return
        }

        tvRecordState.text = "正在识别语音..."
        tvRecordHint.text = "识别后自动发送"

        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { transcribePcmBlocking(pcmBytes) }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            recordOverlay.visibility = View.GONE
            result.onSuccess { text ->
                val cleaned = text.trim()
                if (cleaned.isEmpty()) {
                    Toast.makeText(activity, "未识别到有效语音内容", Toast.LENGTH_SHORT).show()
                } else {
                    onTranscribedText(cleaned)
                }
            }.onFailure { err ->
                Toast.makeText(activity, err.message ?: "语音识别失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun transcribePcmBlocking(pcmBytes: ByteArray): Result<String> {
        val onlineProvider = db.getDefaultProvider(ProviderKind.ASR)
        val useOnline = Prefs.asrMode() == 1 || (!VoskModelManager.isInstalled(activity) && onlineProvider != null)

        if (useOnline) {
            val provider = onlineProvider
                ?: return Result.failure(IllegalStateException("请先在「模型与供应商 -> 语音识别 (ASR)」配置在线 ASR，或在语音设置中下载离线模型"))
            val tmpWav = File(activity.cacheDir, "chat_asr_${System.currentTimeMillis()}.wav")
            return try {
                AsrClient.writeWav(tmpWav, pcmBytes, 16000)
                AsrClient.transcribe(provider, tmpWav)
            } finally {
                tmpWav.delete()
            }
        }

        if (!VoskModelManager.isInstalled(activity)) {
            return Result.failure(IllegalStateException("尚未配置 ASR：请在「设置 -> 语音通话与识别」下载离线语音模型，或配置在线 ASR 供应商"))
        }

        return try {
            val model = cachedVoskModel ?: Model(VoskModelManager.modelDir(activity).absolutePath).also {
                cachedVoskModel = it
            }
            val recognizer = Recognizer(model, 16000f)
            try {
                var offset = 0
                val chunk = 4096
                while (offset < pcmBytes.size) {
                    val len = minOf(chunk, pcmBytes.size - offset)
                    recognizer.acceptWaveForm(pcmBytes.copyOfRange(offset, offset + len), len)
                    offset += len
                }
                val text = JSONObject(recognizer.finalResult).optString("text").replace(" ", "").trim()
                Result.success(text)
            } finally {
                try { recognizer.close() } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            Result.failure(RuntimeException("离线语音识别失败：${e.message}"))
        }
    }

    fun cancel() {
        isRecordingAudio.set(false)
        recordOverlay.visibility = View.GONE
        try { pcmRecord?.stop() } catch (_: Exception) {}
        try { pcmRecord?.release() } catch (_: Exception) {}
        pcmRecord = null
        pcmBuffer = ByteArrayOutputStream()
    }

    fun release() {
        cancel()
        try { cachedVoskModel?.close() } catch (_: Exception) {}
        cachedVoskModel = null
    }
}
