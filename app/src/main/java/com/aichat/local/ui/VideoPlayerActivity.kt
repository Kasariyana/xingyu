package com.aichat.local.ui

import android.graphics.Color
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.util.FileDownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * 全屏沉浸式本地视频播放器（支持播放/暂停、进度拖动、保存到手机下载目录、外部应用打开与分享）。
 */
class VideoPlayerActivity : AppCompatActivity() {

    private lateinit var videoView: VideoView
    private lateinit var seekBar: SeekBar
    private lateinit var tvPos: TextView
    private lateinit var tvDur: TextView
    private lateinit var btnPlayPause: ImageView
    private var videoFile: File? = null
    private var displayName: String = "video.mp4"
    private var isUserSeeking = false
    private var totalDurationMs = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        val path = intent.getStringExtra("path").orEmpty()
        displayName = intent.getStringExtra("name").orEmpty().ifBlank { File(path).name.ifBlank { "video.mp4" } }
        val file = File(path)
        if (path.isBlank() || !file.exists()) {
            Toast.makeText(this, "视频文件不存在", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        videoFile = file

        val d = resources.displayMetrics.density
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        videoView = VideoView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }
        root.addView(videoView)

        // 顶部返回按钮
        val topBar = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }
        val btnClose = ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(Color.WHITE)
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = FrameLayout.LayoutParams((48 * d).toInt(), (48 * d).toInt(), Gravity.START or Gravity.CENTER_VERTICAL)
            setOnClickListener { finish() }
        }
        topBar.addView(btnClose)
        root.addView(topBar)

        // 底部控制栏（播放/暂停 + 进度条 + 右下角三点菜单）
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#88000000"))
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        btnPlayPause = ImageView(this).apply {
            setImageResource(R.drawable.ic_music_pause)
            setColorFilter(Color.WHITE)
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt())
            setOnClickListener { togglePlayPause() }
        }
        tvPos = TextView(this).apply {
            text = "00:00"
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding((4 * d).toInt(), 0, (6 * d).toInt(), 0)
        }
        seekBar = SeekBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) tvPos.text = formatTime(progress)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { isUserSeeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isUserSeeking = false
                    videoView.seekTo(sb?.progress ?: 0)
                }
            })
        }
        tvDur = TextView(this).apply {
            text = "00:00"
            textSize = 12f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            setPadding((6 * d).toInt(), 0, (4 * d).toInt(), 0)
        }
        val btnMore = ImageView(this).apply {
            setImageResource(R.drawable.ic_more)
            setColorFilter(Color.WHITE)
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
            layoutParams = LinearLayout.LayoutParams((40 * d).toInt(), (40 * d).toInt())
            setOnClickListener { showMoreMenu() }
        }

        bottomBar.addView(btnPlayPause)
        bottomBar.addView(tvPos)
        bottomBar.addView(seekBar)
        bottomBar.addView(tvDur)
        bottomBar.addView(btnMore)
        root.addView(bottomBar)

        ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(0, top, 0, 0)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(bottomBar) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (12 * d).toInt() + bottom)
            insets
        }

        videoView.setOnClickListener { togglePlayPause() }
        videoView.setVideoURI(Uri.fromFile(file))
        videoView.setOnPreparedListener { mp: MediaPlayer ->
            mp.isLooping = true
            totalDurationMs = mp.duration.coerceAtLeast(0)
            seekBar.max = totalDurationMs
            tvDur.text = formatTime(totalDurationMs)
            videoView.start()
            btnPlayPause.setImageResource(R.drawable.ic_music_pause)
        }
        videoView.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, "当前视频编码无法内置播放，可点击右下角用外部播放器打开", Toast.LENGTH_LONG).show()
            true
        }

        setContentView(root)

        lifecycleScope.launch {
            while (isActive) {
                if (!isUserSeeking && videoView.isPlaying) {
                    val pos = videoView.currentPosition
                    seekBar.progress = pos
                    tvPos.text = formatTime(pos)
                }
                delay(250L)
            }
        }
    }

    private fun togglePlayPause() {
        if (videoView.isPlaying) {
            videoView.pause()
            btnPlayPause.setImageResource(R.drawable.ic_music_play)
        } else {
            videoView.start()
            btnPlayPause.setImageResource(R.drawable.ic_music_pause)
        }
    }

    private fun showMoreMenu() {
        val file = videoFile ?: return
        ModernSheet.showActionMenu(
            this,
            title = displayName,
            items = arrayOf("保存到手机「下载/XingYu」", "用其他播放器打开", "分享视频")
        ) { which ->
            when (which) {
                0 -> lifecycleScope.launch {
                    val res = withContext(Dispatchers.IO) {
                        FileDownloadManager.saveToPublicDownloads(this@VideoPlayerActivity, file, displayName)
                    }
                    res.onSuccess { dest ->
                        Toast.makeText(this@VideoPlayerActivity, "已保存到 $dest", Toast.LENGTH_LONG).show()
                    }.onFailure { err ->
                        Toast.makeText(this@VideoPlayerActivity, "保存失败：${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
                1 -> if (!FileDownloadManager.openWithExternalApp(this, file, "video/*")) {
                    Toast.makeText(this, "未找到可用的外部播放器", Toast.LENGTH_SHORT).show()
                }
                2 -> FileDownloadManager.shareFile(this, file, displayName, "video/*")
            }
        }
    }

    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", totalSec / 60, totalSec % 60)
    }

    override fun onPause() {
        super.onPause()
        if (videoView.isPlaying) {
            videoView.pause()
            btnPlayPause.setImageResource(R.drawable.ic_music_play)
        }
    }
}
