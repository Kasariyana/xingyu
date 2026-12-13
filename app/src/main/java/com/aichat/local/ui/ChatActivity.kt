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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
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
import com.aichat.local.ui.chat.ChatAudioPlayer
import com.aichat.local.ui.chat.ChatItem
import com.aichat.local.ui.chat.ChatMsgAdapter
import com.aichat.local.ui.chat.ChatVoiceRecorder
import com.aichat.local.util.TimeUtil
import com.aichat.local.voice.VoskModelManager
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import io.noties.markwon.Markwon
import io.noties.markwon.linkify.LinkifyPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    private lateinit var adapter: ChatMsgAdapter
    private lateinit var audioPlayer: ChatAudioPlayer
    private lateinit var voiceRecorder: ChatVoiceRecorder
    private var reloadJob: Job? = null
    private var quoteMsg: ChatMsg? = null
    private var isVoiceMode = false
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
        audioPlayer = ChatAudioPlayer(this) { msgId -> adapter.notifyMsgChanged(msgId) }
        adapter = ChatMsgAdapter(
            activity = this,
            charId = charId,
            markwon = markwon,
            getCharacter = { character },
            getPlayingMsgId = { audioPlayer.playingMsgId },
            getMusicBufferingMsgId = { audioPlayer.musicBufferingMsgId },
            isVoiceExpanded = { expandedVoiceIds.contains(it) },
            onBotPoke = { triggerPoke() },
            onBubbleLongClick = { anchor, msg -> showBubblePopup(anchor, msg) },
            onVoiceClick = { msg -> audioPlayer.toggleVoicePlay(msg) },
            onMusicClick = { msg -> audioPlayer.toggleMusicPlay(msg) }
        )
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

        voiceRecorder = ChatVoiceRecorder(
            activity = this,
            db = db,
            btnHoldToTalk = btnHoldToTalk,
            recordOverlay = recordOverlay,
            tvRecordState = tvRecordState,
            tvRecordHint = tvRecordHint,
            isAsrReady = { isAsrReady() },
            onAsrNotConfigured = {
                showUnconfiguredPrompt(
                    "尚未配置语音识别模型",
                    "当前未配置语音输入模型，按住说话转文字功能暂不可用，是否前往配置？"
                ) {
                    startActivity(Intent(this, VoiceConfigActivity::class.java))
                }
            },
            onTranscribedText = { cleaned ->
                val pendingQuote = quoteMsg
                clearQuote()
                ChatEngine.sendUserMessage(this, charId, cleaned, pendingQuote) { err ->
                    runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
                }
            }
        ).also { it.attach() }
        setupEmojiPanel()
        setupPlusPanel()

        pendingJumpMsgId = intent.getLongExtra("jumpMsgId", -1L)

        lifecycleScope.launch(Dispatchers.IO) {
            db.setUnread(charId, 0)
            // 若是首次进入该角色对话且配置了开场白，在进入聊天时自然弹出开场白（新建角色时不再提前外显到聊天列表）
            val ch = character
            if (ch != null && ch.greeting.isNotBlank() && db.getMessages(charId, 1).isEmpty()) {
                db.insertMessage(
                    ChatMsg(characterId = charId, fromBot = true, kind = MsgKind.TEXT, text = ch.greeting),
                    incrementUnread = false
                )
            }
        }

        lifecycleScope.launch {
            db.version.collectLatest {
                val ch = withContext(Dispatchers.IO) { db.getCharacter(charId) } ?: return@collectLatest
                character = ch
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
        lifecycleScope.launch {
            val ch = withContext(Dispatchers.IO) {
                db.setUnread(charId, 0)
                val c = db.getCharacter(charId)
                if (c != null && c.greeting.isNotBlank() && db.getMessages(charId, 1).isEmpty()) {
                    db.insertMessage(
                        ChatMsg(characterId = charId, fromBot = true, kind = MsgKind.TEXT, text = c.greeting),
                        incrementUnread = false
                    )
                }
                c
            }
            if (isFinishing || isDestroyed) return@launch
            character = ch
            updateTitle()
            reloadMessages()
        }
    }

    override fun onPause() {
        super.onPause()
        if (App.activeChatCharacterId == charId) App.activeChatCharacterId = null
        val draftText = etInput.text.toString()
        App.ioScope.launch { db.setDraft(charId, draftText) }
        audioPlayer.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        audioPlayer.stop()
        voiceRecorder.release()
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
        ModernSheet.showConfirm(
            this,
            title = title,
            message = msg,
            positiveText = "前去配置",
            onConfirm = onGo
        )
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

    private fun showBubblePopup(anchor: View, msg: ChatMsg) {
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (msg.kind == MsgKind.VOICE && msg.text.isNotBlank()) {
            val shown = expandedVoiceIds.contains(msg.id)
            actions.add((if (shown) "收起文字" else "转文字") to {
                if (shown) expandedVoiceIds.remove(msg.id) else expandedVoiceIds.add(msg.id)
                adapter.notifyMsgChanged(msg.id)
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
        ModernSheet.showActionMenu(
            this,
            title = "转发给",
            items = targets.map { it.name }.toTypedArray()
        ) { which ->
            val target = targets[which]
            ChatEngine.sendUserMessage(this, target.id, msg.text, null, if (msg.kind == MsgKind.IMAGE) msg.mediaPath else null)
            Toast.makeText(this, "已转发给 ${target.name}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun editMyNameDialog() {
        val et = EditText(this).apply {
            setText(Prefs.myName())
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding(32, 24, 32, 24)
        }
        ModernSheet.showCustomView(this, title = "修改我的昵称", contentView = et, positiveText = "保存") {
            val n = et.text.toString().trim()
            if (n.isNotEmpty()) {
                Prefs.setMyName(n)
                adapter.notifyDataSetChanged()
            }
        }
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
        reloadJob?.cancel()
        reloadJob = lifecycleScope.launch {
            val (msgs, out) = withContext(Dispatchers.IO) {
                val list = db.getMessages(charId, 400)
                val items = ArrayList<ChatItem>(list.size + 16)
                var lastTs = 0L
                for (m in list) {
                    if (m.timestamp - lastTs > 5 * 60 * 1000L) {
                        items.add(ChatItem.TimeHeader(TimeUtil.formatChatTime(m.timestamp), m.timestamp))
                        lastTs = m.timestamp
                    }
                    items.add(ChatItem.Msg(m))
                }
                list to items
            }
            if (isFinishing || isDestroyed) return@launch

            val prevCount = adapter.itemCount
            val wasAtBottom = prevCount == 0 ||
                !recycler.canScrollVertically(1) ||
                lm.findLastVisibleItemPosition() >= (prevCount - 6).coerceAtLeast(0)
            val prevMaxId = lastMaxMsgId
            val newMaxId = msgs.lastOrNull()?.id ?: 0L
            val latestMsg = msgs.lastOrNull()
            lastMaxMsgId = newMaxId

            adapter.submitList(out) {
                if (isFinishing || isDestroyed || out.isEmpty()) return@submitList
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
                        return@submitList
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
    }
}
