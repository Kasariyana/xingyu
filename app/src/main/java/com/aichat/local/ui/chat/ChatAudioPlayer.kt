package com.aichat.local.ui.chat

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aichat.local.App
import com.aichat.local.model.ChatMsg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * 聊天页语音消息与音乐卡片播放器（负责 MediaPlayer 生命周期与音乐流缓存）。
 */
class ChatAudioPlayer(
    private val activity: AppCompatActivity,
    private val onMsgStateChanged: (Long) -> Unit
) {
    private var mediaPlayer: MediaPlayer? = null
    var playingMsgId: Long = -1L
        private set
    var musicBufferingMsgId: Long = -1L
        private set

    fun toggleVoicePlay(msg: ChatMsg) {
        val path = msg.mediaPath
        if (path.isNullOrBlank() || !File(path).exists()) {
            Toast.makeText(activity, "语音文件不存在", Toast.LENGTH_SHORT).show()
            return
        }
        if (playingMsgId == msg.id) {
            stop()
            return
        }
        stop()
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(path)
                prepare()
                start()
                setOnCompletionListener { stop() }
            }
            playingMsgId = msg.id
            onMsgStateChanged(msg.id)
        } catch (e: Exception) {
            Toast.makeText(activity, "播放失败: ${e.message}", Toast.LENGTH_SHORT).show()
            stop()
        }
    }

    fun toggleMusicPlay(msg: ChatMsg) {
        val url = msg.mediaPath?.trim().orEmpty().ifBlank {
            try { JSONObject(msg.text).optString("url").trim() } catch (_: Exception) { "" }
        }
        if (url.isBlank()) {
            Toast.makeText(activity, "音乐链接为空", Toast.LENGTH_SHORT).show()
            return
        }
        if (playingMsgId == msg.id || musicBufferingMsgId == msg.id) {
            stop()
            return
        }
        stop()
        musicBufferingMsgId = msg.id
        onMsgStateChanged(msg.id)

        activity.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val cacheFile = File(activity.cacheDir, "music_${(url.hashCode() and 0x7FFFFFFF)}.audio")
                if (!cacheFile.exists() || cacheFile.length() < 1024L) {
                    val req = Request.Builder()
                        .url(url)
                        .header(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
                        )
                        .get()
                        .build()
                    App.http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw RuntimeException("音频链接无效 (HTTP ${resp.code})")
                        }
                        val ct = resp.header("Content-Type").orEmpty().lowercase()
                        if (ct.contains("text/html") || ct.contains("application/json")) {
                            throw RuntimeException("链接返回的不是有效音频流 ($ct)")
                        }
                        val body = resp.body ?: throw RuntimeException("音频响应为空")
                        cacheFile.outputStream().use { out ->
                            body.byteStream().copyTo(out)
                        }
                        if (cacheFile.length() < 512L) {
                            cacheFile.delete()
                            throw RuntimeException("音频文件过小或已失效")
                        }
                    }
                }
                withContext(Dispatchers.Main) {
                    if (musicBufferingMsgId != msg.id || activity.isFinishing || activity.isDestroyed) {
                        return@withContext
                    }
                    try {
                        val mp = MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build()
                            )
                            setDataSource(cacheFile.absolutePath)
                            prepare()
                            start()
                            setOnCompletionListener { stop() }
                        }
                        mediaPlayer = mp
                        musicBufferingMsgId = -1L
                        playingMsgId = msg.id
                        onMsgStateChanged(msg.id)
                    } catch (e: Exception) {
                        cacheFile.delete()
                        Toast.makeText(activity, "音频解码播放失败：${e.message}", Toast.LENGTH_LONG).show()
                        stop()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    if (musicBufferingMsgId == msg.id) {
                        Toast.makeText(activity, "播放失败：${e.message}", Toast.LENGTH_LONG).show()
                        stop()
                    }
                }
            }
        }
    }

    fun stop() {
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
        val prevPlaying = playingMsgId
        val prevBuffering = musicBufferingMsgId
        playingMsgId = -1L
        musicBufferingMsgId = -1L
        if (prevPlaying != -1L) onMsgStateChanged(prevPlaying)
        if (prevBuffering != -1L && prevBuffering != prevPlaying) onMsgStateChanged(prevBuffering)
    }
}
