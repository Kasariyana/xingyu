package com.aichat.local.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.ExifInterface
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.App
import com.aichat.local.R
import com.aichat.local.ai.ChatEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.model.ProviderKind
import com.aichat.local.util.AvatarHelper
import com.aichat.local.util.TimeUtil
import com.aichat.local.voice.AsrClient
import com.aichat.local.voice.VoskModelManager
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import io.noties.markwon.Markwon
import io.noties.markwon.linkify.LinkifyPlugin
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class ChatActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private var character: Character? = null
    private lateinit var markwon: Markwon
    private var initialScrollDone = false
    private var pendingJumpMsgId: Long = -1L
    private var lastMaxMsgId: Long = 0L
    private var forceScrollToBottomOnce = false
    private lateinit var btnNewMsgTip: TextView
    private val imageDimCache = HashMap<String, Pair<Int, Int>>()

    private lateinit var tvTitle: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var lm: LinearLayoutManager
    private lateinit var etInput: EditText
    private lateinit var btnVoiceMode: ImageButton
    private lateinit var btnHoldToTalk: TextView
    private lateinit var btnEmoji: ImageButton
    private lateinit var btnPlus: ImageButton
    private lateinit var btnSend: TextView
    private lateinit var emojiPanel: RecyclerView
    private lateinit var plusPanel: View
    private lateinit var quotePreviewBar: View
    private lateinit var tvQuotePreview: TextView
    private lateinit var recordOverlay: View
    private lateinit var tvRecordState: TextView
    private lateinit var tvRecordHint: TextView

    private val adapter = MsgAdapter()
    private var quoteMsg: ChatMsg? = null
    private var isVoiceMode = false
    private var lastBotAvatarTap = 0L

    private var pcmRecord: AudioRecord? = null
    private val isRecordingAudio = AtomicBoolean(false)
    private var pcmBuffer = ByteArrayOutputStream()
    private var recordStartMs = 0L
    private var recordCancelled = false
    private val asrExec = Executors.newSingleThreadExecutor()
    private var cachedVoskModel: Model? = null

    private var mediaPlayer: MediaPlayer? = null
    private var playingMsgId: Long = -1L
    private var musicBufferingMsgId: Long = -1L
    private val expandedVoiceIds = mutableSetOf<Long>()

    private var cameraTempFile: File? = null

    private val editChatImage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            val out = res.data?.getStringExtra(ImageEditActivity.EXTRA_OUT_PATH)
            if (!out.isNullOrBlank()) {
                ChatEngine.sendUserMessage(this, charId, "[图片]", quoteMsg, out) { err ->
                    runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
                }
                clearQuote()
            }
        }
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            editChatImage.launch(
                Intent(this, ImageEditActivity::class.java)
                    .putExtra(ImageEditActivity.EXTRA_URI, uri.toString())
                    .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_CHAT)
            )
        }
    }

    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraTempFile
        if (ok && f != null && f.exists()) {
            editChatImage.launch(
                Intent(this, ImageEditActivity::class.java)
                    .putExtra(ImageEditActivity.EXTRA_PATH, f.absolutePath)
                    .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_CHAT)
            )
        }
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) sendPickedFile(uri)
    }

    private val emojis = listOf(
        "😀", "😄", "😁", "😆", "😅", "😂", "🤣", "😊",
        "😇", "🙂", "😉", "😍", "🥰", "😘", "😋", "😜",
        "🤔", "🤨", "😐", "😶", "😏", "😒", "🙄", "😬",
        "😌", "😔", "😪", "😴", "😷", "🤒", "🥵", "🥶",
        "😱", "😨", "😭", "😢", "😤", "😡", "🤯", "🥳",
        "👍", "👎", "👏", "🙌", "🙏", "🤝", "❤️", "💔",
        "🔥", "✨", "🎉", "💯", "🌙", "⭐", "☕", "🍀"
    )

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_chat)
        val chatRoot = findViewById<View>(R.id.chatRoot)
        ViewCompat.setOnApplyWindowInsetsListener(chatRoot) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomPad = maxOf(sysBars.bottom, ime.bottom)
            v.setPadding(sysBars.left, sysBars.top, sysBars.right, bottomPad)
            insets
        }
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }
        character = db.getCharacter(charId) ?: run { finish(); return }

        markwon = Markwon.builder(this)
            .usePlugin(LinkifyPlugin.create())
            .build()

        tvTitle = findViewById(R.id.tvTitle)
        recycler = findViewById(R.id.recycler)
        etInput = findViewById(R.id.etInput)
        btnVoiceMode = findViewById(R.id.btnVoiceMode)
        btnHoldToTalk = findViewById(R.id.btnHoldToTalk)
        btnEmoji = findViewById(R.id.btnEmoji)
        btnPlus = findViewById(R.id.btnPlus)
        btnSend = findViewById(R.id.btnSend)
        emojiPanel = findViewById(R.id.emojiPanel)
        plusPanel = findViewById(R.id.plusPanel)
        quotePreviewBar = findViewById(R.id.quotePreviewBar)
        tvQuotePreview = findViewById(R.id.tvQuotePreview)
        recordOverlay = findViewById(R.id.recordOverlay)
        tvRecordState = findViewById(R.id.tvRecordState)
        tvRecordHint = findViewById(R.id.tvRecordHint)

        tvTitle.text = character!!.name
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnMore).setOnClickListener { showChatMenu() }
        findViewById<View>(R.id.btnCancelQuote).setOnClickListener { clearQuote() }

        lm = LinearLayoutManager(this).apply { stackFromEnd = false }
        recycler.layoutManager = lm
        recycler.adapter = adapter
        btnNewMsgTip = findViewById(R.id.btnNewMsgTip)
        ThemeManager.applyPrimaryButton(btnNewMsgTip, 17f)
        btnNewMsgTip.setOnClickListener {
            btnNewMsgTip.visibility = View.GONE
            if (adapter.itemCount > 0) {
                lm.scrollToPositionWithOffset(adapter.itemCount - 1, -10000)
            }
        }
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val nearBottom = !rv.canScrollVertically(1) ||
                    lm.findLastVisibleItemPosition() >= (adapter.itemCount - 4).coerceAtLeast(0)
                if (nearBottom && btnNewMsgTip.visibility == View.VISIBLE) {
                    btnNewMsgTip.visibility = View.GONE
                }
            }
        })
        recycler.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, oldBottom ->
            if (bottom < oldBottom && adapter.itemCount > 0) {
                recycler.post {
                    if (adapter.itemCount > 0) {
                        lm.scrollToPositionWithOffset(adapter.itemCount - 1, -10000)
                    }
                }
            }
        }
        recycler.setOnTouchListener { _, _ ->
            hideAllPanels()
            hideKeyboard()
            false
        }

        if (character!!.draft.isNotBlank()) {
            etInput.setText(character!!.draft)
            etInput.setSelection(character!!.draft.length)
        }
        updateSendToggle()

        etInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { updateSendToggle() }
        })
        etInput.setOnClickListener { hideAllPanels() }

        btnSend.setOnClickListener { sendText() }

        btnVoiceMode.setOnClickListener {
            isVoiceMode = !isVoiceMode
            hideAllPanels()
            if (isVoiceMode) {
                hideKeyboard()
                etInput.visibility = View.GONE
                btnHoldToTalk.visibility = View.VISIBLE
                btnVoiceMode.setImageResource(R.drawable.ic_keyboard)
                btnSend.visibility = View.GONE
                btnPlus.visibility = View.VISIBLE
            } else {
                btnHoldToTalk.visibility = View.GONE
                etInput.visibility = View.VISIBLE
                btnVoiceMode.setImageResource(R.drawable.ic_voice)
                updateSendToggle()
                etInput.requestFocus()
            }
        }

        setupHoldToTalk()
        setupEmojiPanel()
        setupPlusPanel()

        pendingJumpMsgId = intent.getLongExtra("jumpMsgId", -1L)

        db.setUnread(charId, 0)
        // 若是首次进入该角色对话且配置了开场白，在进入聊天时自然弹出开场白（新建角色时不再提前外显到聊天列表）
        if (db.getMessages(charId, 1).isEmpty() && character!!.greeting.isNotBlank()) {
            db.insertMessage(
                ChatMsg(characterId = charId, fromBot = true, kind = MsgKind.TEXT, text = character!!.greeting),
                incrementUnread = false
            )
        }

        lifecycleScope.launch {
            db.version.collectLatest {
                character = db.getCharacter(charId) ?: return@collectLatest
                updateTitle()
                reloadMessages()
            }
        }
        lifecycleScope.launch {
            ChatEngine.typing.collectLatest {
                updateTitle()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        App.activeChatCharacterId = charId
        character = db.getCharacter(charId)
        db.setUnread(charId, 0)
        // 若是首次进入该角色对话且配置了开场白，在进入聊天时自然弹出开场白（新建角色时不再提前外显到聊天列表）
        if (db.getMessages(charId, 1).isEmpty() && character!!.greeting.isNotBlank()) {
            db.insertMessage(
                ChatMsg(characterId = charId, fromBot = true, kind = MsgKind.TEXT, text = character!!.greeting),
                incrementUnread = false
            )
        }
        updateTitle()
        reloadMessages()
    }

    override fun onPause() {
        super.onPause()
        if (App.activeChatCharacterId == charId) App.activeChatCharacterId = null
        db.setDraft(charId, etInput.text.toString())
        stopVoicePlayback()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopVoicePlayback()
        cancelRecording()
        try { cachedVoskModel?.close() } catch (_: Exception) {}
        cachedVoskModel = null
        asrExec.shutdownNow()
    }

    private fun updateTitle() {
        val isTyping = ChatEngine.typing.value[charId] == true
        tvTitle.text = if (isTyping) "对方正在输入..." else (character?.name ?: "聊天")
    }

    private fun updateSendToggle() {
        val hasText = !isVoiceMode && etInput.text.toString().trim().isNotEmpty()
        btnSend.visibility = if (hasText) View.VISIBLE else View.GONE
        btnPlus.visibility = if (hasText) View.GONE else View.VISIBLE
    }

    private fun showUnconfiguredPrompt(title: String, msg: String, onGo: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("前去配置") { _, _ -> onGo() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun isAsrReady(): Boolean {
        return if (Prefs.asrMode() == 1) {
            db.getDefaultProvider(ProviderKind.ASR) != null
        } else {
            VoskModelManager.isInstalled(this) || db.getDefaultProvider(ProviderKind.ASR) != null
        }
    }

    private fun sendText() {
        val txt = etInput.text.toString().trim()
        if (txt.isEmpty()) return
        val ch = character ?: return
        if (ChatEngine.resolveLlm(db, ch) == null) {
            showUnconfiguredPrompt(
                "尚未配置对话模型",
                "当前未配置 LLM 对话模型，对话功能暂不可用，是否前往配置？"
            ) {
                startActivity(Intent(this, ProviderListActivity::class.java).putExtra("kind", ProviderKind.LLM))
            }
            return
        }
        etInput.setText("")
        db.setDraft(charId, "")
        val q = quoteMsg
        clearQuote()
        ChatEngine.sendUserMessage(this, charId, txt, q) { err ->
            runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
        }
    }

    private fun clearQuote() {
        quoteMsg = null
        quotePreviewBar.visibility = View.GONE
    }

    private fun showQuote(msg: ChatMsg) {
        quoteMsg = msg
        val who = if (msg.fromBot) (character?.name ?: "对方") else Prefs.myName()
        tvQuotePreview.text = "引用 $who: ${msg.text.replace('\n', ' ').take(40)}"
        quotePreviewBar.visibility = View.VISIBLE
    }

    private fun setupEmojiPanel() {
        emojiPanel.layoutManager = GridLayoutManager(this, 8)
        emojiPanel.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val tv = TextView(parent.context).apply {
                    textSize = 24f
                    gravity = Gravity.CENTER
                    setPadding(0, 14, 0, 14)
                }
                return object : RecyclerView.ViewHolder(tv) {}
            }
            override fun getItemCount() = emojis.size
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val tv = holder.itemView as TextView
                tv.text = emojis[position]
                tv.setOnClickListener {
                    if (isVoiceMode) btnVoiceMode.performClick()
                    val pos = etInput.selectionStart.coerceAtLeast(0)
                    etInput.text.insert(pos, emojis[position])
                }
            }
        }
        btnEmoji.setOnClickListener {
            if (emojiPanel.visibility == View.VISIBLE) {
                emojiPanel.visibility = View.GONE
            } else {
                hideKeyboard()
                plusPanel.visibility = View.GONE
                emojiPanel.visibility = View.VISIBLE
            }
        }
    }

    private fun setupPlusPanel() {
        btnPlus.setOnClickListener {
            if (plusPanel.visibility == View.VISIBLE) {
                plusPanel.visibility = View.GONE
            } else {
                hideKeyboard()
                emojiPanel.visibility = View.GONE
                plusPanel.visibility = View.VISIBLE
            }
        }
        findViewById<View>(R.id.actAlbum).setOnClickListener {
            hideAllPanels()
            pickImage.launch("image/*")
        }
        findViewById<View>(R.id.actCamera).setOnClickListener {
            hideAllPanels()
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 201)
                return@setOnClickListener
            }
            val dir = File(filesDir, "media/images").apply { mkdirs() }
            val f = File(dir, "cam_${System.currentTimeMillis()}.jpg")
            cameraTempFile = f
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            takePhoto.launch(uri)
        }
        findViewById<View>(R.id.actVoiceCall).setOnClickListener {
            hideAllPanels()
            if (!isAsrReady()) {
                showUnconfiguredPrompt(
                    "尚未配置语音识别模型",
                    "当前未配置语音识别模型，语音通话功能暂不可用，是否前往配置？"
                ) {
                    startActivity(Intent(this, VoiceConfigActivity::class.java))
                }
                return@setOnClickListener
            }
            startActivity(Intent(this, VoiceCallActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.actFile).setOnClickListener {
            hideAllPanels()
            pickFile.launch(arrayOf("*/*"))
        }
        findViewById<View>(R.id.actPoke).setOnClickListener {
            hideAllPanels()
            triggerPoke()
        }
    }

    private fun hideAllPanels() {
        emojiPanel.visibility = View.GONE
        plusPanel.visibility = View.GONE
    }

    private fun computeChatImageSizePx(path: String): Pair<Int, Int> {
        imageDimCache[path]?.let { return it }
        val d = resources.displayMetrics.density
        val defaultSq = (180 * d).toInt()
        val maxW = 210f * d
        val maxH = 240f * d
        val minSide = 64f * d
        val f = File(path)
        if (!f.exists()) return defaultSq to defaultSq

        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        var rawW = opts.outWidth
        var rawH = opts.outHeight
        if (rawW <= 0 || rawH <= 0) return defaultSq to defaultSq

        try {
            val ori = ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            if (ori == ExifInterface.ORIENTATION_ROTATE_90 ||
                ori == ExifInterface.ORIENTATION_ROTATE_270 ||
                ori == ExifInterface.ORIENTATION_TRANSPOSE ||
                ori == ExifInterface.ORIENTATION_TRANSVERSE
            ) {
                val tmp = rawW
                rawW = rawH
                rawH = tmp
            }
        } catch (_: Exception) {}

        val ratio = rawW.toFloat() / rawH.toFloat()
        val outW: Float
        val outH: Float
        if (kotlin.math.abs(ratio - 1f) < 0.08f) {
            outW = defaultSq.toFloat()
            outH = defaultSq.toFloat()
        } else if (ratio > 1f) {
            // 横图：优先占满 maxW，按比例算高，最低不低于 minSide
            outW = maxW
            outH = (maxW / ratio).coerceIn(minSide, maxH)
        } else {
            // 竖图：优先占满 maxH，按比例算宽，最低不低于 minSide
            outH = maxH
            outW = (maxH * ratio).coerceIn(minSide, maxW)
        }
        return (outW.toInt() to outH.toInt()).also { imageDimCache[path] = it }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etInput.windowToken, 0)
    }

    private fun triggerPoke() {
        val name = character?.name ?: "对方"
        db.insertMessage(
            ChatMsg(characterId = charId, fromBot = false, kind = MsgKind.SYSTEM, text = "你拍了拍「$name」"),
            incrementUnread = false
        )
        ChatEngine.triggerWakeUpPoke(this, charId) { err ->
            runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
        }
    }

    private fun showChatMenu() {
        startActivity(Intent(this, ChatSettingsActivity::class.java).putExtra("characterId", charId))
    }

    private fun sendPickedImage(uri: Uri) {
        try {
            val dir = File(filesDir, "media/images").apply { mkdirs() }
            val out = File(dir, "img_${System.currentTimeMillis()}.jpg")
            contentResolver.openInputStream(uri)?.use { ins -> out.outputStream().use { ins.copyTo(it) } }
            ChatEngine.sendUserMessage(this, charId, "[图片]", quoteMsg, out.absolutePath) { err ->
                runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
            }
            clearQuote()
        } catch (e: Exception) {
            Toast.makeText(this, "读取图片失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendPickedFile(uri: Uri) {
        try {
            var name = "文件"
            var size = 0L
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0) size = c.getLong(si)
                }
            }
            val dir = File(filesDir, "media/files").apply { mkdirs() }
            val out = File(dir, "${System.currentTimeMillis()}_$name")
            contentResolver.openInputStream(uri)?.use { ins -> out.outputStream().use { ins.copyTo(it) } }
            if (size <= 0L) size = out.length()
            db.insertMessage(
                ChatMsg(characterId = charId, fromBot = false, kind = MsgKind.FILE, text = name, mediaPath = out.absolutePath, fileSize = size),
                incrementUnread = false
            )
            val previewText = if (size < 64 * 1024 && (name.endsWith(".txt", true) || name.endsWith(".md", true) || name.endsWith(".json", true))) {
                "我发送了文件「$name」，内容如下：\n${out.readText().take(3000)}"
            } else {
                "我发送了文件「$name」（${TimeUtil.formatSize(size)}）"
            }
            ChatEngine.sendUserMessage(this, charId, previewText, null) { err ->
                runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "读取文件失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupHoldToTalk() {
        var downY = 0f
        btnHoldToTalk.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    if (!isAsrReady()) {
                        showUnconfiguredPrompt(
                            "尚未配置语音识别模型",
                            "当前未配置语音输入模型，按住说话转文字功能暂不可用，是否前往配置？"
                        ) {
                            startActivity(Intent(this, VoiceConfigActivity::class.java))
                        }
                        return@setOnTouchListener true
                    }
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 202)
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
        cancelRecording()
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
                Toast.makeText(this, "麦克风初始化失败", Toast.LENGTH_SHORT).show()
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
            Thread {
                val buf = ByteArray(2048)
                while (isRecordingAudio.get()) {
                    val n = try { rec.read(buf, 0, buf.size) } catch (_: Exception) { -1 }
                    if (n > 0) {
                        synchronized(pcmBuffer) { pcmBuffer.write(buf, 0, n) }
                    }
                }
            }.start()
        } catch (e: Exception) {
            Toast.makeText(this, "录音启动失败: ${e.message}", Toast.LENGTH_SHORT).show()
            cancelRecording()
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
            Toast.makeText(this, "说话时间太短", Toast.LENGTH_SHORT).show()
            return
        }

        // 保持浮层提示识别中，后台调用配置的 ASR 模型转文本后直接发送
        tvRecordState.text = "正在识别语音..."
        tvRecordHint.text = "识别后自动发送"
        val pendingQuote = quoteMsg

        asrExec.execute {
            val result = transcribePcmBlocking(pcmBytes)
            runOnUiThread {
                recordOverlay.visibility = View.GONE
                result.onSuccess { text ->
                    val cleaned = text.trim()
                    if (cleaned.isEmpty()) {
                        Toast.makeText(this, "未识别到有效语音内容", Toast.LENGTH_SHORT).show()
                    } else {
                        clearQuote()
                        ChatEngine.sendUserMessage(this, charId, cleaned, pendingQuote) { err ->
                            runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
                        }
                    }
                }.onFailure { err ->
                    Toast.makeText(this, err.message ?: "语音识别失败", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun transcribePcmBlocking(pcmBytes: ByteArray): Result<String> {
        val onlineProvider = db.getDefaultProvider(ProviderKind.ASR)
        val useOnline = Prefs.asrMode() == 1 || (!VoskModelManager.isInstalled(this) && onlineProvider != null)

        if (useOnline) {
            val provider = onlineProvider
                ?: return Result.failure(IllegalStateException("请先在「模型与供应商 -> 语音识别 (ASR)」配置在线 ASR，或在语音设置中下载离线模型"))
            val tmpWav = File(cacheDir, "chat_asr_${System.currentTimeMillis()}.wav")
            return try {
                AsrClient.writeWav(tmpWav, pcmBytes, 16000)
                AsrClient.transcribe(provider, tmpWav)
            } finally {
                tmpWav.delete()
            }
        }

        if (!VoskModelManager.isInstalled(this)) {
            return Result.failure(IllegalStateException("尚未配置 ASR：请在「设置 -> 语音通话与识别」下载离线语音模型，或配置在线 ASR 供应商"))
        }

        return try {
            val model = cachedVoskModel ?: Model(VoskModelManager.modelDir(this).absolutePath).also {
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

    private fun cancelRecording() {
        isRecordingAudio.set(false)
        recordOverlay.visibility = View.GONE
        try { pcmRecord?.stop() } catch (_: Exception) {}
        try { pcmRecord?.release() } catch (_: Exception) {}
        pcmRecord = null
        pcmBuffer = ByteArrayOutputStream()
    }

    private fun toggleVoicePlay(msg: ChatMsg) {
        val path = msg.mediaPath
        if (path.isNullOrBlank() || !File(path).exists()) {
            Toast.makeText(this, "语音文件不存在", Toast.LENGTH_SHORT).show()
            return
        }
        if (playingMsgId == msg.id) {
            stopVoicePlayback()
            return
        }
        stopVoicePlayback()
        try {
            mediaPlayer = MediaPlayer().apply {
                setDataSource(path)
                prepare()
                start()
                setOnCompletionListener { stopVoicePlayback() }
            }
            playingMsgId = msg.id
            adapter.notifyDataSetChanged()
        } catch (e: Exception) {
            Toast.makeText(this, "播放失败: ${e.message}", Toast.LENGTH_SHORT).show()
            stopVoicePlayback()
        }
    }

    private fun stopVoicePlayback() {
        try { mediaPlayer?.stop() } catch (_: Exception) {}
        try { mediaPlayer?.release() } catch (_: Exception) {}
        mediaPlayer = null
        val changed = playingMsgId != -1L || musicBufferingMsgId != -1L
        playingMsgId = -1L
        musicBufferingMsgId = -1L
        if (changed) adapter.notifyDataSetChanged()
    }

    private fun toggleMusicPlay(msg: ChatMsg) {
        val url = msg.mediaPath?.trim().orEmpty().ifBlank {
            try { JSONObject(msg.text).optString("url").trim() } catch (_: Exception) { "" }
        }
        if (url.isBlank()) {
            Toast.makeText(this, "音乐链接为空", Toast.LENGTH_SHORT).show()
            return
        }
        if (playingMsgId == msg.id || musicBufferingMsgId == msg.id) {
            stopVoicePlayback()
            return
        }
        stopVoicePlayback()
        musicBufferingMsgId = msg.id
        adapter.notifyDataSetChanged()

        asrExec.execute {
            try {
                val cacheFile = File(cacheDir, "music_${(url.hashCode() and 0x7FFFFFFF)}.audio")
                if (!cacheFile.exists() || cacheFile.length() < 1024L) {
                    val req = okhttp3.Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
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
                runOnUiThread {
                    if (musicBufferingMsgId != msg.id || isFinishing || isDestroyed) return@runOnUiThread
                    try {
                        val mp = MediaPlayer().apply {
                            setAudioAttributes(
                                android.media.AudioAttributes.Builder()
                                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build()
                            )
                            setDataSource(cacheFile.absolutePath)
                            prepare()
                            start()
                            setOnCompletionListener { stopVoicePlayback() }
                        }
                        mediaPlayer = mp
                        musicBufferingMsgId = -1L
                        playingMsgId = msg.id
                        adapter.notifyDataSetChanged()
                    } catch (e: Exception) {
                        cacheFile.delete()
                        Toast.makeText(this@ChatActivity, "音频解码播放失败：${e.message}", Toast.LENGTH_LONG).show()
                        stopVoicePlayback()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (musicBufferingMsgId == msg.id) {
                        Toast.makeText(this@ChatActivity, "播放失败：${e.message}", Toast.LENGTH_LONG).show()
                        stopVoicePlayback()
                    }
                }
            }
        }
    }

    private fun showBubblePopup(anchor: View, msg: ChatMsg) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (msg.kind == MsgKind.VOICE && msg.text.isNotBlank()) {
            val shown = expandedVoiceIds.contains(msg.id)
            actions.add((if (shown) "收起文字" else "转文字") to {
                if (shown) expandedVoiceIds.remove(msg.id) else expandedVoiceIds.add(msg.id)
                adapter.notifyDataSetChanged()
            })
        }
        if (msg.text.isNotBlank()) {
            actions.add("复制" to {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("msg", msg.text))
                Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
            })
        }
        actions.add("引用" to { showQuote(msg) })
        actions.add("收藏" to {
            val chName = character?.name ?: "角色"
            db.addFavorite(charId, chName, msg)
            Toast.makeText(this, "已收藏", Toast.LENGTH_SHORT).show()
        })
        actions.add("转发" to { forwardMessage(msg) })
        actions.add("删除" to { db.deleteMessage(msg.id, charId) })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.bg_wx_popup)
            setPadding(16, 12, 16, 12)
        }
        val pw = PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = 8f
        }
        actions.forEachIndexed { idx, (label, act) ->
            if (idx > 0) {
                val div = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(1, 36).apply { gravity = Gravity.CENTER_VERTICAL }
                    setBackgroundColor(Color.parseColor("#33FFFFFF"))
                }
                row.addView(div)
            }
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                setTextColor(Color.WHITE)
                setPadding(24, 10, 24, 10)
                setOnClickListener {
                    pw.dismiss()
                    act()
                }
            }
            row.addView(tv)
        }
        row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        val x = (loc[0] + anchor.width / 2 - row.measuredWidth / 2).coerceIn(16, resources.displayMetrics.widthPixels - row.measuredWidth - 16)
        val y = (loc[1] - row.measuredHeight - 12).coerceAtLeast(80)
        pw.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
    }

    private fun forwardMessage(msg: ChatMsg) {
        val targets = db.getAllCharacters().filter { it.id != charId }
        if (targets.isEmpty()) {
            Toast.makeText(this, "没有其他角色可转发", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("转发给")
            .setItems(targets.map { it.name }.toTypedArray()) { _, which ->
                val target = targets[which]
                ChatEngine.sendUserMessage(this, target.id, msg.text, null, if (msg.kind == MsgKind.IMAGE) msg.mediaPath else null)
                Toast.makeText(this, "已转发给 ${target.name}", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun editMyNameDialog() {
        val et = EditText(this).apply {
            setText(Prefs.myName())
            setPadding(48, 32, 48, 16)
        }
        AlertDialog.Builder(this)
            .setTitle("修改我的昵称")
            .setView(et)
            .setPositiveButton("保存") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) {
                    Prefs.setMyName(n)
                    adapter.notifyDataSetChanged()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private sealed class ChatItem {
        data class TimeHeader(val label: String) : ChatItem()
        data class Msg(val m: ChatMsg) : ChatItem()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val jid = intent.getLongExtra("jumpMsgId", -1L)
        if (jid > 0L) {
            pendingJumpMsgId = jid
            reloadMessages()
        }
    }

    private fun reloadMessages() {
        val msgs = db.getMessages(charId, 400)
        val out = mutableListOf<ChatItem>()
        var lastTs = 0L
        for (m in msgs) {
            if (m.timestamp - lastTs > 5 * 60 * 1000L) {
                out.add(ChatItem.TimeHeader(TimeUtil.formatChatTime(m.timestamp)))
                lastTs = m.timestamp
            }
            out.add(ChatItem.Msg(m))
        }
        val prevCount = adapter.itemCount
        val wasAtBottom = prevCount == 0 ||
            !recycler.canScrollVertically(1) ||
            lm.findLastVisibleItemPosition() >= (prevCount - 6).coerceAtLeast(0)
        val prevMaxId = lastMaxMsgId
        val newMaxId = msgs.lastOrNull()?.id ?: 0L
        val latestMsg = msgs.lastOrNull()
        lastMaxMsgId = newMaxId

        adapter.submit(out)
        if (out.isNotEmpty()) {
            val targetJump = pendingJumpMsgId
            if (targetJump > 0L) {
                pendingJumpMsgId = -1L
                initialScrollDone = true
                btnNewMsgTip.visibility = View.GONE
                val idx = out.indexOfFirst { it is ChatItem.Msg && it.m.id == targetJump }
                if (idx >= 0) {
                    recycler.post {
                        lm.scrollToPositionWithOffset(idx, (recycler.height * 0.28f).toInt())
                    }
                    return
                }
            }
            val isSelfSentNew = latestMsg != null && !latestMsg.fromBot && newMaxId > prevMaxId && prevMaxId > 0L
            val isBotReceivedNew = latestMsg != null && latestMsg.fromBot && newMaxId > prevMaxId && prevMaxId > 0L

            if (!initialScrollDone || forceScrollToBottomOnce || isSelfSentNew || (isBotReceivedNew && wasAtBottom)) {
                initialScrollDone = true
                forceScrollToBottomOnce = false
                btnNewMsgTip.visibility = View.GONE
                recycler.post {
                    if (out.isNotEmpty()) {
                        lm.scrollToPositionWithOffset(out.lastIndex, -10000)
                    }
                }
            } else if (isBotReceivedNew) {
                // 仅当用户正在往上翻看历史记录（不在底部）时，才不强行滚动，在右下角显示「↓ 新消息」按钮
                ThemeManager.applyPrimaryButton(btnNewMsgTip, 17f)
                btnNewMsgTip.visibility = View.VISIBLE
            }
        }
    }

    private inner class MsgAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<ChatItem> = emptyList()
        fun submit(list: List<ChatItem>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getItemViewType(pos: Int): Int = when (val it = items[pos]) {
            is ChatItem.TimeHeader -> 0
            is ChatItem.Msg -> when {
                it.m.kind == MsgKind.SYSTEM -> 0
                it.m.fromBot -> 1
                else -> 2
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return when (viewType) {
                0 -> SysVH(inf.inflate(R.layout.item_msg_system, parent, false))
                1 -> BubbleVH(inf.inflate(R.layout.item_msg_other, parent, false))
                else -> BubbleVH(inf.inflate(R.layout.item_msg_self, parent, false))
            }
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, pos: Int) {
            when (val it = items[pos]) {
                is ChatItem.TimeHeader -> (holder as SysVH).tv.text = it.label
                is ChatItem.Msg -> {
                    val m = it.m
                    if (m.kind == MsgKind.SYSTEM) {
                        (holder as SysVH).tv.text = m.text
                        return
                    }
                    val vh = holder as BubbleVH
                    val ch = character
                    if (m.fromBot) {
                        AvatarHelper.load(vh.avatar, charId, ch?.name ?: "AI", ch?.avatarPath)
                        vh.avatar.setOnClickListener {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastBotAvatarTap < 360L) {
                                lastBotAvatarTap = 0L
                                triggerPoke()
                            } else {
                                lastBotAvatarTap = now
                                vh.avatar.postDelayed({
                                    if (lastBotAvatarTap == now) {
                                        startActivity(Intent(this@ChatActivity, CharacterProfileActivity::class.java).putExtra("characterId", charId))
                                    }
                                }, 370L)
                            }
                        }
                    } else {
                        AvatarHelper.load(vh.avatar, "me", Prefs.myName(), Prefs.myAvatar())
                        vh.avatar.setOnClickListener {
                            startActivity(Intent(this@ChatActivity, MyProfileActivity::class.java))
                        }
                    }

                    vh.msgText.visibility = View.GONE
                    vh.msgText.maxLines = Int.MAX_VALUE
                    vh.msgText.ellipsize = null
                    vh.ivExpandLongText.visibility = View.GONE
                    vh.ivExpandLongText.setOnClickListener(null)
                    vh.bubble.visibility = View.VISIBLE
                    vh.msgImage.visibility = View.GONE
                    vh.mdExternalImage.visibility = View.GONE
                    vh.mdExternalImage.setOnClickListener(null)
                    vh.fileCard.visibility = View.GONE
                    vh.musicCard.visibility = View.GONE
                    vh.voiceTranscript.visibility = View.GONE
                    vh.voiceTranscript.setTextColor(ContextCompat.getColor(this@ChatActivity, R.color.wx_text_secondary))
                    vh.voiceTranscript.setOnClickListener(null)
                    vh.msgText.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0)
                    vh.msgText.minWidth = 0
                    vh.bubble.setBackgroundResource(if (m.fromBot) R.drawable.bg_bubble_other else R.drawable.bg_bubble_self)
                    vh.bubbleTail.visibility = View.VISIBLE

                    val longClick = View.OnLongClickListener { v ->
                        showBubblePopup(vh.bubble, m)
                        true
                    }
                    vh.bubble.setOnLongClickListener(longClick)
                    vh.msgText.setOnLongClickListener(longClick)
                    vh.msgImage.setOnLongClickListener(longClick)
                    vh.fileCard.setOnLongClickListener(longClick)
                    vh.musicCard.setOnLongClickListener(longClick)
                    vh.bubble.setOnClickListener(null)
                    vh.msgText.setOnClickListener(null)

                    when (m.kind) {
                        MsgKind.IMAGE -> {
                            vh.bubble.visibility = View.GONE
                            vh.bubbleTail.visibility = View.GONE
                            val p = m.mediaPath
                            if (!p.isNullOrBlank()) {
                                val isRemote = p.startsWith("http://") || p.startsWith("https://")
                                val radiusPx = (10 * resources.displayMetrics.density).toInt()
                                if (isRemote) {
                                    vh.mdExternalImage.visibility = View.VISIBLE
                                    Glide.with(vh.mdExternalImage)
                                        .load(p)
                                        .transform(RoundedCorners(radiusPx))
                                        .into(vh.mdExternalImage)
                                    vh.mdExternalImage.setOnClickListener {
                                        startActivity(
                                            Intent(this@ChatActivity, ImageViewerActivity::class.java)
                                                .putExtra("path", p)
                                                .putExtra("characterId", charId)
                                                .putExtra("msgId", m.id)
                                        )
                                    }
                                    vh.mdExternalImage.setOnLongClickListener(longClick)
                                } else {
                                    vh.bubble.visibility = View.VISIBLE
                                    vh.bubble.setBackgroundColor(Color.TRANSPARENT)
                                    vh.msgImage.visibility = View.VISIBLE
                                    val (wPx, hPx) = computeChatImageSizePx(p)
                                    val lp = vh.msgImage.layoutParams
                                    if (lp.width != wPx || lp.height != hPx) {
                                        lp.width = wPx
                                        lp.height = hPx
                                        vh.msgImage.layoutParams = lp
                                    }
                                    Glide.with(vh.msgImage)
                                        .load(File(p))
                                        .override(wPx, hPx)
                                        .transform(CenterCrop(), RoundedCorners(radiusPx))
                                        .into(vh.msgImage)
                                    vh.msgImage.setOnClickListener {
                                        startActivity(
                                            Intent(this@ChatActivity, ImageViewerActivity::class.java)
                                                .putExtra("path", p)
                                                .putExtra("characterId", charId)
                                                .putExtra("msgId", m.id)
                                        )
                                    }
                                }
                            }
                        }
                        MsgKind.VOICE -> {
                            vh.msgText.visibility = View.VISIBLE
                            val sec = m.durationSec.coerceIn(1, 60)
                            val density = resources.displayMetrics.density
                            val widthPx = ((72 + sec * 3.5f).coerceAtMost(220f) * density).toInt()
                            vh.msgText.minWidth = widthPx
                            val playing = playingMsgId == m.id
                            vh.msgText.text = if (playing) "${sec}'' 播放中" else "${sec}''"
                            if (m.fromBot) {
                                vh.msgText.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_voice_wave, 0, 0, 0)
                            } else {
                                vh.msgText.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ic_voice_wave, 0)
                            }
                            vh.msgText.compoundDrawablePadding = (8 * density).toInt()
                            vh.bubble.setOnClickListener { toggleVoicePlay(m) }
                            vh.msgText.setOnClickListener { toggleVoicePlay(m) }
                            if (expandedVoiceIds.contains(m.id) && m.text.isNotBlank()) {
                                vh.voiceTranscript.visibility = View.VISIBLE
                                vh.voiceTranscript.text = m.text
                            }
                        }
                        MsgKind.FILE -> {
                            vh.fileCard.visibility = View.VISIBLE
                            vh.fileName.text = m.text
                            vh.fileSize.text = TimeUtil.formatSize(m.fileSize)
                        }
                        MsgKind.MUSIC -> {
                            vh.bubble.setBackgroundResource(R.drawable.bg_bubble_other)
                            vh.musicCard.visibility = View.VISIBLE
                            val meta = try { JSONObject(m.text) } catch (_: Exception) { JSONObject() }
                            val title = meta.optString("title", "未命名歌曲")
                            val artist = meta.optString("artist", "未知歌手")
                            val cover = meta.optString("cover", "").trim()
                            vh.musicTitle.text = title
                            vh.musicArtist.text = artist
                            val isPlaying = playingMsgId == m.id
                            val isBuffering = musicBufferingMsgId == m.id
                            vh.musicStatus.text = when {
                                isBuffering -> "正在缓冲..."
                                isPlaying -> "正在播放 · 点击暂停"
                                else -> "点击播放"
                            }
                            vh.musicStatus.setTextColor(
                                if (isPlaying || isBuffering) ThemeManager.accent()
                                else ContextCompat.getColor(this@ChatActivity, R.color.wx_text_hint)
                            )
                            vh.musicPlayIcon.setImageResource(if (isPlaying) R.drawable.ic_music_pause else R.drawable.ic_music_play)
                            val radiusPx = (8 * resources.displayMetrics.density).toInt()
                            if (cover.isNotEmpty()) {
                                Glide.with(vh.musicCover)
                                    .load(cover)
                                    .placeholder(R.drawable.ic_music_note)
                                    .error(R.drawable.ic_music_note)
                                    .transform(CenterCrop(), RoundedCorners(radiusPx))
                                    .into(vh.musicCover)
                            } else {
                                vh.musicCover.setImageResource(R.drawable.ic_music_note)
                                vh.musicCover.setBackgroundResource(R.drawable.bg_quote_box)
                            }
                            val playClick = View.OnClickListener { toggleMusicPlay(m) }
                            vh.bubble.setOnClickListener(playClick)
                            vh.musicCard.setOnClickListener(playClick)
                        }
                        MsgKind.CALL -> {
                            vh.msgText.visibility = View.VISIBLE
                            vh.msgText.text = m.text.ifBlank { "语音通话" }
                            val density = resources.displayMetrics.density
                            vh.msgText.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_call, 0, 0, 0)
                            vh.msgText.compoundDrawablePadding = (8 * density).toInt()
                            vh.bubble.setOnClickListener {
                                startActivity(Intent(this@ChatActivity, VoiceCallActivity::class.java).putExtra("characterId", charId))
                            }
                            vh.msgText.setOnClickListener {
                                startActivity(Intent(this@ChatActivity, VoiceCallActivity::class.java).putExtra("characterId", charId))
                            }
                        }
                        else -> {
                            val mdImgMatches = ChatEngine.MD_IMAGE_REGEX.findAll(m.text).toList()
                            val firstMdImgUrl = mdImgMatches.firstOrNull()?.groupValues?.getOrNull(1)?.trim()
                            val cleanDisplayText = if (mdImgMatches.isNotEmpty()) {
                                ChatEngine.MD_IMAGE_REGEX.replace(m.text, "").replace(Regex("\\n{3,}"), "\n\n").trim()
                            } else m.text

                            if (!firstMdImgUrl.isNullOrBlank()) {
                                // Markdown 图片始终在气泡外部独立渲染（无气泡边框、原比例圆角、点击全屏查看）
                                val radiusPx = (10 * resources.displayMetrics.density).toInt()
                                vh.mdExternalImage.visibility = View.VISIBLE
                                Glide.with(vh.mdExternalImage)
                                    .load(firstMdImgUrl)
                                    .transform(RoundedCorners(radiusPx))
                                    .into(vh.mdExternalImage)
                                vh.mdExternalImage.setOnClickListener {
                                    startActivity(
                                        Intent(this@ChatActivity, ImageViewerActivity::class.java)
                                            .putExtra("path", firstMdImgUrl)
                                            .putExtra("characterId", charId)
                                            .putExtra("msgId", m.id)
                                    )
                                }
                                vh.mdExternalImage.setOnLongClickListener(longClick)
                            }

                            if (cleanDisplayText.isEmpty() && !firstMdImgUrl.isNullOrBlank()) {
                                vh.bubble.visibility = View.GONE
                                vh.bubbleTail.visibility = View.GONE
                            } else {
                                vh.msgText.visibility = View.VISIBLE
                                val foldThreshold = Prefs.splitNoSplitThreshold().takeIf { it > 0 } ?: 350
                                if (cleanDisplayText.length > foldThreshold) {
                                    val preview = cleanDisplayText.take(100).trim() + "…"
                                    vh.msgText.text = preview
                                    vh.ivExpandLongText.visibility = View.VISIBLE
                                    val openReader = View.OnClickListener {
                                        ThemedDialogs.showLongTextReaderDialog(this@ChatActivity, cleanDisplayText, character, markwon)
                                    }
                                    vh.bubble.setOnClickListener(openReader)
                                    vh.msgText.setOnClickListener(openReader)
                                    vh.ivExpandLongText.setOnClickListener(openReader)
                                } else {
                                    markwon.setMarkdown(vh.msgText, cleanDisplayText)
                                    if (ChatEngine.containsRichMarkdown(cleanDisplayText)) {
                                        val openReader = View.OnClickListener {
                                            ThemedDialogs.showLongTextReaderDialog(this@ChatActivity, cleanDisplayText, character, markwon)
                                        }
                                        vh.bubble.setOnClickListener(openReader)
                                        vh.msgText.setOnClickListener(openReader)
                                    }
                                }
                            }
                        }
                    }

                    if (!m.quoteText.isNullOrBlank()) {
                        vh.quoteChip.visibility = View.VISIBLE
                        vh.quoteChip.text = m.quoteText
                    } else {
                        vh.quoteChip.visibility = View.GONE
                    }
                }
            }
        }
    }

    private class SysVH(v: View) : RecyclerView.ViewHolder(v) {
        val tv: TextView = v.findViewById(R.id.tvCenter)
    }

    private class BubbleVH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: ImageView = v.findViewById(R.id.avatar)
        val bubble: View = v.findViewById(R.id.bubble)
        val bubbleTail: View = v.findViewById(R.id.bubbleTail)
        val msgText: TextView = v.findViewById(R.id.msgText)
        val ivExpandLongText: ImageView = v.findViewById(R.id.ivExpandLongText)
        val msgImage: ImageView = v.findViewById(R.id.msgImage)
        val mdExternalImage: ImageView = v.findViewById(R.id.mdExternalImage)
        val fileCard: View = v.findViewById(R.id.fileCard)
        val fileName: TextView = v.findViewById(R.id.fileName)
        val fileSize: TextView = v.findViewById(R.id.fileSize)
        val musicCard: View = v.findViewById(R.id.musicCard)
        val musicTitle: TextView = v.findViewById(R.id.musicTitle)
        val musicArtist: TextView = v.findViewById(R.id.musicArtist)
        val musicStatus: TextView = v.findViewById(R.id.musicStatus)
        val musicCover: ImageView = v.findViewById(R.id.musicCover)
        val musicPlayIcon: ImageView = v.findViewById(R.id.musicPlayIcon)
        val voiceTranscript: TextView = v.findViewById(R.id.voiceTranscript)
        val quoteChip: TextView = v.findViewById(R.id.quoteChip)
    }
}
