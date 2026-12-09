package com.aichat.local.ui

import android.app.DatePickerDialog
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.ai.EmbeddingClient
import com.aichat.local.ai.MemoryEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.MemoryItem
import com.aichat.local.model.ProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MemoryManageActivity : AppCompatActivity() {

    private lateinit var characterId: String
    private lateinit var tvStatTotal: TextView
    private lateinit var tvStatVec: TextView
    private lateinit var tvStatPin: TextView
    private lateinit var tvEmptyMem: TextView
    private lateinit var dateChipContainer: LinearLayout
    private val allItems = mutableListOf<MemoryItem>()
    private val shownItems = mutableListOf<MemoryItem>()
    private val adapter = MemAdapter()
    private var filterQuery = ""
    private var selectedDate: String? = null // null = 全部日期, 格式 "yyyy-MM-dd"
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_memory_manage)

        characterId = intent.getStringExtra("characterId") ?: run { finish(); return }
        val ch = AppDatabase.get(this).getCharacter(characterId) ?: run { finish(); return }
        findViewById<TextView>(R.id.title).text = "${ch.name} · 长期记忆"
        val swCharMem = findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.swCharMemoryEnabled)
        swCharMem.isChecked = ch.memoryEnabled
        ThemeManager.applySwitch(swCharMem)
        swCharMem.setOnCheckedChangeListener { _, checked ->
            val cur = AppDatabase.get(this).getCharacter(characterId) ?: return@setOnCheckedChangeListener
            AppDatabase.get(this).upsertCharacter(cur.copy(memoryEnabled = checked))
            Toast.makeText(this, if (checked) "已开启该角色长期记忆" else "已关闭该角色长期记忆", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.rowCharMemoryToggle).setOnClickListener { swCharMem.toggle() }
        tvStatTotal = findViewById(R.id.tvStatTotal)
        tvStatVec = findViewById(R.id.tvStatVec)
        tvStatPin = findViewById(R.id.tvStatPin)
        tvEmptyMem = findViewById(R.id.tvEmptyMem)
        dateChipContainer = findViewById(R.id.dateChipContainer)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnAddMem).setOnClickListener { showEditMemoryDialog(null) }
        findViewById<View>(R.id.btnSummarizeNow).setOnClickListener {
            val emb = AppDatabase.get(this).getDefaultProvider(com.aichat.local.model.ProviderKind.EMBEDDING)
            val embReady = emb != null && (!(emb.presetKey == "local_emb" || emb.baseUrl.startsWith("local://")) || com.aichat.local.ai.LocalEmbeddingManager.isInstalled(this))
            if (!embReady) {
                AlertDialog.Builder(this)
                    .setTitle("尚未配置向量模型")
                    .setMessage("当前未配置或未下载向量模型，长期记忆语义检索功能暂不可用，是否前往配置？")
                    .setPositiveButton("前去配置") { _, _ ->
                        startActivity(android.content.Intent(this, ProviderListActivity::class.java).putExtra("kind", com.aichat.local.model.ProviderKind.EMBEDDING))
                    }
                    .setNegativeButton("取消", null)
                    .show()
                return@setOnClickListener
            }
            summarizeNow()
        }
        findViewById<View>(R.id.btnPruneNow).setOnClickListener {
            val dropped = MemoryEngine.pruneForgotten(this, characterId)
            reload()
            Toast.makeText(this, "遗忘清理完成，淘汰 $dropped 条低留存记忆", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btnClearAll).setOnClickListener {
            AlertDialog.Builder(this)
                .setMessage("确定清空「${ch.name}」的全部长期记忆？")
                .setPositiveButton("清空") { _, _ ->
                    AppDatabase.get(this).clearMemories(characterId)
                    selectedDate = null
                    reload()
                }
                .setNegativeButton("取消", null)
                .show()
        }
        findViewById<View>(R.id.btnPickDate).setOnClickListener { openDatePicker() }

        findViewById<EditText>(R.id.etFilter).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterQuery = s?.toString()?.trim().orEmpty()
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val rv = findViewById<RecyclerView>(R.id.recycler)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter
        reload()
    }

    private fun dateTagOf(m: MemoryItem): String = dateFmt.format(Date(m.updatedAt.coerceAtLeast(m.createdAt)))

    private fun openDatePicker() {
        val marked = allItems.map { dateTagOf(it) }.toSet()
        ThemedDatePicker.show(this, selectedDate, marked) { picked ->
            selectedDate = picked
            rebuildDateChips()
            applyFilter()
        }
    }

    private fun reload() {
        allItems.clear()
        allItems.addAll(AppDatabase.get(this).getMemories(characterId))
        val vecCnt = allItems.count { it.embedding != null }
        val pinCnt = allItems.count { it.pinned }
        tvStatTotal.text = allItems.size.toString()
        tvStatVec.text = vecCnt.toString()
        tvStatPin.text = pinCnt.toString()
        rebuildDateChips()
        applyFilter()
    }

    private fun rebuildDateChips() {
        dateChipContainer.removeAllViews()
        val countsByDate = linkedMapOf<String, Int>()
        val sortedDates = allItems.map { dateTagOf(it) }.sortedDescending()
        for (d in sortedDates) {
            countsByDate[d] = (countsByDate[d] ?: 0) + 1
        }
        val sel = selectedDate
        if (sel != null && !countsByDate.containsKey(sel)) {
            countsByDate[sel] = 0
        }

        addDateChip("全部 (${allItems.size})", null, selectedDate == null)
        for ((d, cnt) in countsByDate) {
            addDateChip("$d ($cnt)", d, selectedDate == d)
        }
    }

    private fun addDateChip(label: String, dateKey: String?, active: Boolean) {
        val density = resources.displayMetrics.density
        val tv = TextView(this).apply {
            text = label
            textSize = 12f
            setPadding((10 * density).toInt(), (5 * density).toInt(), (10 * density).toInt(), (5 * density).toInt())
            if (active) {
                background = ThemeManager.pillDrawable(ThemeManager.accent(), 14f, density)
                setTextColor(Color.WHITE)
            } else {
                setBackgroundResource(R.drawable.bg_input_box)
                setTextColor(ContextCompat.getColor(this@MemoryManageActivity, R.color.wx_text_secondary))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (6 * density).toInt()
            }
            setOnClickListener {
                selectedDate = dateKey
                rebuildDateChips()
                applyFilter()
            }
        }
        dateChipContainer.addView(tv)
    }

    private fun applyFilter() {
        shownItems.clear()
        val q = filterQuery.lowercase()
        shownItems.addAll(allItems.filter { m ->
            val d = dateTagOf(m)
            val dateMatch = selectedDate == null || d == selectedDate
            val kwMatch = q.isEmpty() ||
                m.content.lowercase().contains(q) ||
                m.keywords.lowercase().contains(q) ||
                m.category.contains(q) ||
                d.contains(q)
            dateMatch && kwMatch
        })
        adapter.notifyDataSetChanged()
        tvEmptyMem.visibility = if (shownItems.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun summarizeNow() {
        val ch = AppDatabase.get(this).getCharacter(characterId) ?: return
        Toast.makeText(this, "正在调用 LLM 整理近期对话记忆...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                MemoryEngine.summarizeIfNeeded(this@MemoryManageActivity, ch, force = true)
            }
            reload()
            res.onSuccess { r ->
                Toast.makeText(this@MemoryManageActivity, r.message, Toast.LENGTH_LONG).show()
            }.onFailure { err ->
                Toast.makeText(this@MemoryManageActivity, "整理失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showEditMemoryDialog(existing: MemoryItem?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etContent = EditText(this).apply {
            hint = "记忆内容"
            setText(existing?.content ?: "")
        }
        val etKw = EditText(this).apply {
            hint = "关键词（逗号分隔）"
            setText(existing?.keywords ?: "")
        }
        val etImp = EditText(this).apply {
            hint = "重要度 1~10（默认 7）"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText((existing?.importance ?: 7).toString())
        }
        box.addView(etContent)
        box.addView(etKw)
        box.addView(etImp)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "手动新增记忆" else "编辑记忆")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val content = etContent.text.toString().trim()
                if (content.isEmpty()) return@setPositiveButton
                val kw = etKw.text.toString().trim()
                val imp = (etImp.text.toString().toIntOrNull() ?: 7).coerceIn(1, 10)
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        val db = AppDatabase.get(this@MemoryManageActivity)
                        val now = System.currentTimeMillis()
                        val embProvider = db.getDefaultProvider(ProviderKind.EMBEDDING)
                        val vec = if (embProvider != null && embProvider.baseUrl.isNotBlank()) {
                            EmbeddingClient.embed(
                                embProvider,
                                MemoryEngine.buildEmbeddingText(content, kw, existing?.createdAt ?: now)
                            ).getOrNull()
                        } else existing?.embedding
                        if (existing == null) {
                            db.insertMemory(
                                MemoryItem(
                                    characterId = characterId,
                                    content = content,
                                    keywords = kw,
                                    importance = imp,
                                    embedding = vec,
                                    createdAt = now,
                                    updatedAt = now,
                                    lastRecalledAt = now
                                )
                            )
                        } else {
                            db.updateMemory(
                                existing.copy(
                                    content = content,
                                    keywords = kw,
                                    importance = imp,
                                    embedding = vec,
                                    updatedAt = now
                                )
                            )
                        }
                    }
                    reload()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private inner class MemAdapter : RecyclerView.Adapter<VH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_memory, parent, false)
            return VH(v)
        }

        override fun getItemCount() = shownItems.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val m = shownItems[pos]
            val pinTag = if (m.pinned) "📌 核心 · " else ""
            val vecTag = if (m.embedding != null) "向量" else "词"
            h.meta.text = "$pinTag[${m.category}] 重要度${m.importance} · $vecTag · 召回${m.recallCount}次"
            h.date.visibility = View.VISIBLE
            h.date.text = dateTagOf(m)
            val retPct = (MemoryEngine.computeRetention(m) * 100).toInt()
            h.ret.text = if (m.pinned) "永久" else "留存$retPct%"
            h.content.text = m.content
            h.kw.text = if (m.keywords.isNotBlank()) "短语标签：${m.keywords}" else "无短语标签"

            h.itemView.setOnClickListener {
                AlertDialog.Builder(this@MemoryManageActivity)
                    .setItems(arrayOf("编辑记忆", if (m.pinned) "取消置顶" else "置顶为核心记忆（永不遗忘）", "删除")) { _, w ->
                        when (w) {
                            0 -> showEditMemoryDialog(m)
                            1 -> {
                                AppDatabase.get(this@MemoryManageActivity).updateMemory(m.copy(pinned = !m.pinned))
                                reload()
                            }
                            2 -> {
                                AppDatabase.get(this@MemoryManageActivity).deleteMemory(m.id)
                                reload()
                            }
                        }
                    }
                    .show()
            }
        }
    }

    private class VH(v: View) : RecyclerView.ViewHolder(v) {
        val meta: TextView = v.findViewById(R.id.tvMeta)
        val date: TextView = v.findViewById(R.id.tvDate)
        val ret: TextView = v.findViewById(R.id.tvRetention)
        val content: TextView = v.findViewById(R.id.tvContent)
        val kw: TextView = v.findViewById(R.id.tvKeywords)
    }
}
