package com.aichat.local.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.util.AvatarHelper
import com.aichat.local.util.TimeUtil
import com.bumptech.glide.Glide
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class SearchActivity : AppCompatActivity() {

    private enum class Mode { NONE, KEYWORD, DATE, IMAGE, FILE, LINK }

    private lateinit var db: AppDatabase
    private var scopeCharId: String? = null
    private var mode = Mode.NONE
    private var selectedDate: String? = null

    private lateinit var etSearch: EditText
    private lateinit var filterBar: View
    private lateinit var tvFilterLabel: TextView
    private lateinit var btnChangeDate: TextView
    private lateinit var quickCategoryPanel: View
    private lateinit var recycler: RecyclerView
    private lateinit var tvEmpty: TextView

    private val listAdapter = MsgListAdapter()
    private val imgAdapter = ImageGridAdapter()
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val urlRegex = Regex("https?://[^\\s\\u4e00-\\u9fa5]+")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        db = AppDatabase.get(this)
        scopeCharId = intent.getStringExtra("characterId")

        etSearch = findViewById(R.id.etSearch)
        filterBar = findViewById(R.id.filterBar)
        tvFilterLabel = findViewById(R.id.tvFilterLabel)
        btnChangeDate = findViewById(R.id.btnChangeDate)
        quickCategoryPanel = findViewById(R.id.quickCategoryPanel)
        recycler = findViewById(R.id.recycler)
        tvEmpty = findViewById(R.id.tvEmptySearch)

        findViewById<View>(R.id.btnBack).setOnClickListener { handleStepBack() }
        findViewById<View>(R.id.btnClearFilter).setOnClickListener { resetToQuickPanel() }
        btnChangeDate.setOnClickListener { openDatePicker() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleStepBack()
            }
        })

        val accent = ThemeManager.accent()
        listOf(R.id.catDate, R.id.catImage, R.id.catFile, R.id.catLink).forEach { id ->
            findViewById<TextView>(id).setTextColor(accent)
        }
        btnChangeDate.setTextColor(accent)

        findViewById<View>(R.id.catDate).setOnClickListener { openDatePicker() }
        findViewById<View>(R.id.catImage).setOnClickListener { enterMode(Mode.IMAGE) }
        findViewById<View>(R.id.catFile).setOnClickListener { enterMode(Mode.FILE) }
        findViewById<View>(R.id.catLink).setOnClickListener { enterMode(Mode.LINK) }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val kw = s?.toString()?.trim().orEmpty()
                if (kw.isEmpty()) {
                    if (mode == Mode.KEYWORD) resetToQuickPanel()
                } else {
                    mode = Mode.KEYWORD
                    renderCurrent()
                }
            }
        })
    }

    private fun handleStepBack() {
        if (mode != Mode.NONE) {
            etSearch.setText("")
            resetToQuickPanel()
        } else {
            finish()
        }
    }

    private fun openDatePicker() {
        val marked = db.getAllMessageTimestamps(scopeCharId).map { dayFmt.format(Date(it)) }.toSet()
        ThemedDatePicker.show(this, selectedDate, marked) { picked ->
            selectedDate = picked
            mode = Mode.DATE
            renderCurrent()
        }
    }

    private fun enterMode(m: Mode) {
        mode = m
        etSearch.setText("")
        renderCurrent()
    }

    private fun resetToQuickPanel() {
        mode = Mode.NONE
        selectedDate = null
        filterBar.visibility = View.GONE
        quickCategoryPanel.visibility = View.VISIBLE
        recycler.visibility = View.GONE
        tvEmpty.visibility = View.GONE
    }

    private fun renderCurrent() {
        val charMap = db.getAllCharacters().associateBy { it.id }
        quickCategoryPanel.visibility = View.GONE
        recycler.visibility = View.VISIBLE

        if (mode == Mode.IMAGE) {
            val imgs = db.getMessagesByKind(MsgKind.IMAGE, scopeCharId)
                .filter { !it.mediaPath.isNullOrBlank() && File(it.mediaPath).exists() }
            filterBar.visibility = View.VISIBLE
            btnChangeDate.visibility = View.GONE
            tvFilterLabel.text = "图片 (${imgs.size})"
            recycler.layoutManager = GridLayoutManager(this, 3)
            recycler.adapter = imgAdapter
            imgAdapter.submit(imgs)
            tvEmpty.visibility = if (imgs.isEmpty()) View.VISIBLE else View.GONE
            return
        }

        val msgs: List<ChatMsg> = when (mode) {
            Mode.KEYWORD -> {
                filterBar.visibility = View.GONE
                db.searchMessages(etSearch.text.toString().trim(), scopeCharId)
            }
            Mode.DATE -> {
                val ds = selectedDate ?: return
                filterBar.visibility = View.VISIBLE
                btnChangeDate.visibility = View.VISIBLE
                val d = dayFmt.parse(ds) ?: return
                val cal = Calendar.getInstance().apply {
                    time = d
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                val startMs = cal.timeInMillis
                val endMs = startMs + 24L * 3600L * 1000L
                val list = db.getMessagesInRange(startMs, endMs, scopeCharId)
                tvFilterLabel.text = "日期：$ds (${list.size} 条)"
                list
            }
            Mode.FILE -> {
                val list = db.getMessagesByKind(MsgKind.FILE, scopeCharId)
                filterBar.visibility = View.VISIBLE
                btnChangeDate.visibility = View.GONE
                tvFilterLabel.text = "文件 (${list.size})"
                list
            }
            Mode.LINK -> {
                val list = db.getMessagesWithLinks(scopeCharId)
                filterBar.visibility = View.VISIBLE
                btnChangeDate.visibility = View.GONE
                tvFilterLabel.text = "链接 (${list.size})"
                list
            }
            else -> emptyList()
        }

        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = listAdapter
        listAdapter.submit(msgs, charMap)
        tvEmpty.visibility = if (msgs.isEmpty()) View.VISIBLE else View.GONE
    }

    private inner class MsgListAdapter : RecyclerView.Adapter<ListVH>() {
        private var items: List<ChatMsg> = emptyList()
        private var chars: Map<String, Character> = emptyMap()

        fun submit(list: List<ChatMsg>, map: Map<String, Character>) {
            items = list
            chars = map
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ListVH =
            ListVH(LayoutInflater.from(parent.context).inflate(R.layout.item_contact, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: ListVH, pos: Int) {
            val m = items[pos]
            val ch = chars[m.characterId]
            AvatarHelper.load(h.avatar, m.characterId, ch?.name ?: "角色", ch?.avatarPath)
            h.name.text = ch?.name ?: "角色"
            h.sub.text = when {
                m.kind == MsgKind.FILE -> "[文件] ${m.text} (${TimeUtil.formatSize(m.fileSize)})"
                m.kind == MsgKind.IMAGE -> "[图片]"
                mode == Mode.LINK -> urlRegex.find(m.text)?.value ?: m.text.replace('\n', ' ')
                else -> m.text.replace('\n', ' ')
            }
            h.statusText.text = TimeUtil.formatListTime(m.timestamp)
            h.itemView.setOnClickListener {
                if (mode == Mode.LINK) {
                    val link = urlRegex.find(m.text)?.value
                    if (!link.isNullOrBlank()) {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                            return@setOnClickListener
                        } catch (_: Exception) {}
                    }
                }
                if (m.kind == MsgKind.IMAGE && !m.mediaPath.isNullOrBlank()) {
                    startActivity(
                        Intent(this@SearchActivity, ImageViewerActivity::class.java)
                            .putExtra("path", m.mediaPath)
                            .putExtra("characterId", m.characterId)
                            .putExtra("msgId", m.id)
                    )
                } else {
                    startActivity(
                        Intent(this@SearchActivity, ChatActivity::class.java)
                            .putExtra("characterId", m.characterId)
                            .putExtra("jumpMsgId", m.id)
                    )
                }
            }
        }
    }

    private inner class ImageGridAdapter : RecyclerView.Adapter<ImgVH>() {
        private var items: List<ChatMsg> = emptyList()
        fun submit(list: List<ChatMsg>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ImgVH {
            val size = parent.resources.displayMetrics.widthPixels / 3
            val iv = ImageView(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(size, size)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setPadding(3, 3, 3, 3)
            }
            return ImgVH(iv)
        }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: ImgVH, pos: Int) {
            val m = items[pos]
            val path = m.mediaPath ?: return
            Glide.with(h.iv).load(File(path)).into(h.iv)
            h.iv.setOnClickListener {
                startActivity(
                    Intent(this@SearchActivity, ImageViewerActivity::class.java)
                        .putExtra("path", path)
                        .putExtra("characterId", m.characterId)
                        .putExtra("msgId", m.id)
                )
            }
        }
    }

    private class ListVH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: ImageView = v.findViewById(R.id.avatar)
        val name: TextView = v.findViewById(R.id.name)
        val sub: TextView = v.findViewById(R.id.sub)
        val statusText: TextView = v.findViewById(R.id.statusText)
    }

    private class ImgVH(val iv: ImageView) : RecyclerView.ViewHolder(iv)
}
