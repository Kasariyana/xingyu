package com.aichat.local.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.aichat.local.R
import com.aichat.local.ai.ChatEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.util.AvatarHelper
import com.aichat.local.voice.AsrClient
import com.aichat.local.voice.TtsRouter
import com.aichat.local.voice.VoskModelManager
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

/**
 * 实时语音通话页面（沉浸跟随 App 浅色/深色主题）：
 * - 本地离线 Vosk 中文语音识别 + AEC/NS 降噪 + 说话打断/截断
 * - 直接调用 ChatEngine.sendVoiceCallTurn + TtsRouter（不留存文字聊天记录）
 * - 挂断时仅在聊天列表插入一条微信风格的语音通话时长气泡
 */
class VoiceCallActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private var ch: Character? = null

    private lateinit var tvTimer: TextView
    private lateinit var callAvatar: ImageView
    private lateinit var callName: TextView
    private lateinit var callVoiceTag: TextView
    private lateinit var callStatus: TextView
    private lateinit var tvTranscript: TextView
    private lateinit var btnInterrupt: TextView
    private lateinit var btnMute: ImageView
    private lateinit var tvMute: TextView
    private lateinit var btnSpeaker: ImageView
    private lateinit var tvSpeaker: TextView

    private val bgExec = Executors.newCachedThreadPool()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val muted = AtomicBoolean(false)
    private val speakerOn = AtomicBoolean(true)
    private val aiBusy = AtomicBoolean(false)
    private val turnId = AtomicInteger(0)

    private var voskModel: Model? = null
    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var mediaPlayer: MediaPlayer? = null
    private var audioManager: AudioManager? = null

    private var callStartMs = 0L
    private var connected = false
    private var callRecordInserted = false

    private val timerTick = object : Runnable {
        override fun run() {
            if (!running.get()) return
            val sec = ((SystemClock.elapsedRealtime() - callStartMs) / 1000L).toInt().coerceAtLeast(0)
            tvTimer.text = String.format("%02d:%02d", sec / 60, sec % 60)
            uiHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voice_call)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }
        ch = db.getCharacter(charId) ?: run { finish(); return }

        tvTimer = findViewById(R.id.tvTimer)
        callAvatar = findViewById(R.id.callAvatar)
        callName = findViewById(R.id.callName)
        callVoiceTag = findViewById(R.id.callVoiceTag)
        callStatus = findViewById(R.id.callStatus)
        tvTranscript = findViewById(R.id.tvTranscript)
        btnInterrupt = findViewById(R.id.btnInterrupt)
        btnMute = findViewById(R.id.btnMute)
        tvMute = findViewById(R.id.tvMute)
        btnSpeaker = findViewById(R.id.btnSpeaker)
        tvSpeaker = findViewById(R.id.tvSpeaker)

        val c = ch!!
        AvatarHelper.load(callAvatar, c.id, c.name, c.avatarPath, 16)
        callName.text = c.name
        val tts = ChatEngine.resolveTts(db, c)
        val voiceLabel = c.ttsVoice.ifBlank { tts?.defaultVoice?.ifBlank { "默认音色" } ?: "未配置 TTS" }
        callVoiceTag.text = "音色：$voiceLabel"

        findViewById<View>(R.id.btnVoiceSettings).setOnClickListener {
            startActivity(Intent(this, VoiceConfigActivity::class.java))
        }
        findViewById<View>(R.id.btnHangup).setOnClickListener { hangupAndFinish() }
        btnInterrupt.setOnClickListener { interruptAiSpeech("已打断，请继续说...") }
        btnMute.setOnClickListener {
            val m = !muted.get()
            muted.set(m)
            btnMute.alpha = if (m) 0.45f else 1f
            tvMute.text = if (m) "已静音" else "静音"
        }
        btnSpeaker.setOnClickListener {
            val s = !speakerOn.get()
            speakerOn.set(s)
            applyAudioRoute(s)
            btnSpeaker.alpha = if (s) 1f else 0.55f
            tvSpeaker.text = if (s) "免提" else "听筒"
        }

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 301)
        } else {
            startVoiceSession()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 301 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startVoiceSession()
        } else {
            Toast.makeText(this, "需要麦克风权限才能进行语音通话", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun applyAudioRoute(speaker: Boolean) {
        try {
            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            audioManager?.isSpeakerphoneOn = speaker
        } catch (_: Exception) {}
    }

    private fun startVoiceSession() {
        val c = ch ?: return
        if (ChatEngine.resolveLlm(db, c) == null) {
            Toast.makeText(this, "请先配置至少一个聊天模型 (LLM)", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (ChatEngine.resolveTts(db, c) == null) {
            Toast.makeText(this, "请先在「模型与供应商管理」中配置 TTS 语音供应商", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (Prefs.asrMode() == 1) {
            val asrProvider = db.getDefaultProvider(ProviderKind.ASR)
            if (asrProvider == null) {
                callStatus.text = "尚未配置在线 ASR 供应商"
                tvTranscript.text = "请点击右上角「语音设置」配置在线 ASR 或切换为离线模型"
                return
            }
            running.set(true)
            applyAudioRoute(speakerOn.get())
            callStartMs = SystemClock.elapsedRealtime()
            uiHandler.post(timerTick)
            connected = true
            callStatus.text = "正在聆听（在线 ASR）..."
            bgExec.execute { runOnlineAsrLoop(asrProvider) }
            return
        }

        if (!VoskModelManager.isInstalled(this)) {
            callStatus.text = "尚未下载本地语音识别模型"
            tvTranscript.text = "请点击右上角「语音设置」下载中文离线模型，或切换为在线 ASR 供应商"
            return
        }

        running.set(true)
        applyAudioRoute(speakerOn.get())
        callStartMs = SystemClock.elapsedRealtime()
        uiHandler.post(timerTick)

        bgExec.execute {
            try {
                runOnUiThread { callStatus.text = "正在加载离线语音模型..." }
                val model = Model(VoskModelManager.modelDir(this).absolutePath)
                voskModel = model
                connected = true
                runOnUiThread { callStatus.text = "正在聆听..." }
                runAsrLoop(model)
            } catch (e: Exception) {
                runOnUiThread {
                    callStatus.text = "语音初始化失败"
                    tvTranscript.text = e.message ?: "未知错误"
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun runAsrLoop(model: Model) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(4096)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        audioRecord = rec
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {}

        val recognizer = Recognizer(model, sampleRate.toFloat())
        val buf = ShortArray(2048)
        val byteBuf = ByteArray(buf.size * 2)
        var loudFrames = 0

        try {
            rec.startRecording()
            while (running.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                if (muted.get()) continue

                // 计算 RMS，支持在 AI 说话时直接开口截断/打断
                var sum = 0.0
                for (i in 0 until n) {
                    val v = buf[i].toDouble()
                    sum += v * v
                }
                val rms = sqrt(sum / n)

                if (aiBusy.get()) {
                    if (rms > Prefs.bargeInThreshold()) {
                        loudFrames++
                        if (loudFrames >= 4) {
                            loudFrames = 0
                            interruptAiSpeech("已打断，正在聆听...")
                            recognizer.reset()
                        }
                    } else {
                        loudFrames = 0
                    }
                    continue
                }
                loudFrames = 0

                for (i in 0 until n) {
                    val s = buf[i].toInt()
                    byteBuf[i * 2] = (s and 0xFF).toByte()
                    byteBuf[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
                }

                if (recognizer.acceptWaveForm(byteBuf, n * 2)) {
                    val text = JSONObject(recognizer.result).optString("text").replace(" ", "").trim()
                    if (text.length >= 2) {
                        handleUserUtterance(text)
                    }
                } else {
                    val partial = JSONObject(recognizer.partialResult).optString("partial").replace(" ", "").trim()
                    if (partial.isNotEmpty()) {
                        runOnUiThread { tvTranscript.text = "我：$partial" }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { recognizer.close() } catch (_: Exception) {}
            try { rec.stop() } catch (_: Exception) {}
            try { rec.release() } catch (_: Exception) {}
        }
    }

    @SuppressLint("MissingPermission")
    private fun runOnlineAsrLoop(asrProvider: ProviderConfig) {
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(4096)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        audioRecord = rec
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {}

        val buf = ShortArray(2048) // ~128ms per frame
        val pcmOut = ByteArrayOutputStream()
        var speaking = false
        var silentFrames = 0
        var loudFrames = 0

        try {
            rec.startRecording()
            while (running.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                if (muted.get()) continue

                var sum = 0.0
                for (i in 0 until n) {
                    val v = buf[i].toDouble()
                    sum += v * v
                }
                val rms = sqrt(sum / n)

                if (aiBusy.get()) {
                    if (rms > Prefs.bargeInThreshold()) {
                        loudFrames++
                        if (loudFrames >= 4) {
                            loudFrames = 0
                            pcmOut.reset()
                            speaking = false
                            silentFrames = 0
                            interruptAiSpeech("已打断，正在聆听...")
                        }
                    } else {
                        loudFrames = 0
                    }
                    continue
                }
                loudFrames = 0

                if (rms > 850.0) {
                    if (!speaking) {
                        speaking = true
                        runOnUiThread { callStatus.text = "正在听你说话..." }
                    }
                    silentFrames = 0
                    for (i in 0 until n) {
                        val s = buf[i].toInt()
                        pcmOut.write(s and 0xFF)
                        pcmOut.write((s ushr 8) and 0xFF)
                    }
                    // 最长单句 15 秒强制截断识别
                    if (pcmOut.size() >= sampleRate * 2 * 15) {
                        val bytes = pcmOut.toByteArray()
                        pcmOut.reset()
                        speaking = false
                        silentFrames = 0
                        submitOnlineAsr(asrProvider, bytes)
                    }
                } else if (speaking) {
                    for (i in 0 until n) {
                        val s = buf[i].toInt()
                        pcmOut.write(s and 0xFF)
                        pcmOut.write((s ushr 8) and 0xFF)
                    }
                    silentFrames++
                    if (silentFrames >= 7) { // ~0.9s 静音结束
                        val bytes = pcmOut.toByteArray()
                        pcmOut.reset()
                        speaking = false
                        silentFrames = 0
                        if (bytes.size >= sampleRate * 2 / 3) { // 至少 ~0.33s 有效语音
                            submitOnlineAsr(asrProvider, bytes)
                        } else {
                            runOnUiThread { callStatus.text = "正在聆听（在线 ASR）..." }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { rec.stop() } catch (_: Exception) {}
            try { rec.release() } catch (_: Exception) {}
        }
    }

    private fun submitOnlineAsr(asrProvider: ProviderConfig, pcmBytes: ByteArray) {
        aiBusy.set(true)
        runOnUiThread { callStatus.text = "正在识别语音..." }
        val wav = File(cacheDir, "asr_turn_${System.currentTimeMillis()}.wav")
        try {
            AsrClient.writeWav(wav, pcmBytes, 16000)
            val res = AsrClient.transcribe(asrProvider, wav)
            wav.delete()
            res.onSuccess { text ->
                val clean = text.trim()
                if (clean.length >= 2 && running.get()) {
                    handleUserUtterance(clean)
                } else {
                    aiBusy.set(false)
                    runOnUiThread { callStatus.text = "正在聆听（在线 ASR）..." }
                }
            }.onFailure { err ->
                aiBusy.set(false)
                runOnUiThread {
                    callStatus.text = "ASR 识别失败，继续聆听"
                    tvTranscript.text = err.message ?: "识别出错"
                }
            }
        } catch (e: Exception) {
            wav.delete()
            aiBusy.set(false)
            runOnUiThread { callStatus.text = "正在聆听（在线 ASR）..." }
        }
    }

    private fun handleUserUtterance(spoken: String) {
        val myTurn = turnId.incrementAndGet()
        aiBusy.set(true)
        runOnUiThread {
            callStatus.text = "对方正在思考..."
            tvTranscript.text = "我：$spoken"
            btnInterrupt.visibility = View.VISIBLE
        }

        ChatEngine.sendVoiceCallTurn(
            ctx = this,
            characterId = charId,
            spokenText = spoken,
            onReplyText = { reply ->
                if (!running.get() || turnId.get() != myTurn) return@sendVoiceCallTurn
                val latestChar = db.getCharacter(charId) ?: ch ?: return@sendVoiceCallTurn
                val ttsProvider = ChatEngine.resolveTts(db, latestChar)
                if (ttsProvider == null) {
                    aiBusy.set(false)
                    runOnUiThread {
                        callStatus.text = "未配置 TTS 供应商"
                        btnInterrupt.visibility = View.GONE
                    }
                    return@sendVoiceCallTurn
                }
                runOnUiThread {
                    callStatus.text = "正在合成语音..."
                    tvTranscript.text = "${latestChar.name}：$reply"
                }
                val (cleanReply, llmStyle) = TtsRouter.extractMimoStyleTag(reply)
            val resolvedStyle = if (TtsRouter.isMiMoProvider(ttsProvider) && TtsRouter.isMimoAutoStyleEnabled(latestChar)) {
                llmStyle ?: TtsRouter.fallbackMimoStyle(latestChar, null)
            } else null
            val synth = TtsRouter.synthesize(this, ttsProvider, cleanReply, latestChar.ttsVoice, resolvedStyle)
                if (!running.get() || turnId.get() != myTurn) {
                    synth.getOrNull()?.delete()
                    return@sendVoiceCallTurn
                }
                synth.onSuccess { mp3 ->
                    playTtsFile(mp3, myTurn)
                }.onFailure { err ->
                    aiBusy.set(false)
                    runOnUiThread {
                        callStatus.text = "TTS 失败，继续聆听"
                        tvTranscript.text = err.message ?: "语音合成失败"
                        btnInterrupt.visibility = View.GONE
                    }
                }
            },
            onError = { err ->
                if (turnId.get() != myTurn) return@sendVoiceCallTurn
                aiBusy.set(false)
                runOnUiThread {
                    callStatus.text = "对话出错，继续聆听"
                    tvTranscript.text = err
                    btnInterrupt.visibility = View.GONE
                }
            }
        )
    }

    private fun playTtsFile(file: File, myTurn: Int) {
        runOnUiThread {
            if (!running.get() || turnId.get() != myTurn) {
                file.delete()
                return@runOnUiThread
            }
            stopPlayerOnly()
            callStatus.text = "对方正在说话..."
            try {
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    setOnCompletionListener {
                        file.delete()
                        if (turnId.get() == myTurn) {
                            aiBusy.set(false)
                            callStatus.text = "正在聆听..."
                            btnInterrupt.visibility = View.GONE
                        }
                    }
                    prepare()
                    start()
                }
            } catch (e: Exception) {
                file.delete()
                aiBusy.set(false)
                callStatus.text = "播放失败，正在聆听..."
                btnInterrupt.visibility = View.GONE
            }
        }
    }

    private fun interruptAiSpeech(statusLabel: String) {
        turnId.incrementAndGet()
        TtsRouter.cancelActive()
        aiBusy.set(false)
        runOnUiThread {
            stopPlayerOnly()
            callStatus.text = statusLabel
            btnInterrupt.visibility = View.GONE
        }
    }

    private fun stopPlayerOnly() {
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
    }

    private fun hangupAndFinish() {
        if (!callRecordInserted) {
            callRecordInserted = true
            val sec = if (connected && callStartMs > 0L) {
                ((SystemClock.elapsedRealtime() - callStartMs) / 1000L).toInt().coerceAtLeast(0)
            } else 0
            val label = if (sec > 0) {
                String.format("通话时长 %02d:%02d", sec / 60, sec % 60)
            } else {
                "已取消"
            }
            db.insertMessage(
                ChatMsg(characterId = charId, fromBot = false, kind = MsgKind.CALL, text = label, durationSec = sec),
                incrementUnread = false
            )
        }
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        running.set(false)
        uiHandler.removeCallbacks(timerTick)
        TtsRouter.cancelActive()
        stopPlayerOnly()
        try { aec?.release() } catch (_: Exception) {}
        try { ns?.release() } catch (_: Exception) {}
        try { voskModel?.close() } catch (_: Exception) {}
        try { audioManager?.mode = AudioManager.MODE_NORMAL } catch (_: Exception) {}
    }
}
