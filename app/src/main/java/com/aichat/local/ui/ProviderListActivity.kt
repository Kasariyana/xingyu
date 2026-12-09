package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.voice.VoskModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProviderListActivity : AppCompatActivity() {

    private lateinit var kind: String
    private val items = mutableListOf<ProviderConfig>()
    private val adapter = Adapter()

    // 语音识别页内置本机离线模型卡片控件
    private var cardLocalAsr: View? = null
    private var tvLocalAsrDefaultBadge: TextView? = null
    private var tvLocalAsrStatus: TextView? = null
    private var pbLocalAsr: ProgressBar? = null
    private var btnLocalAsrUse: TextView? = null
    private var btnLocalAsrAction: TextView? = null
    private var downloadingLocalAsr = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_provider_list)

        kind = intent.getStringExtra("kind") ?: ProviderKind.LLM
        findViewById<TextView>(R.id.title).text = when (kind) {
            ProviderKind.TTS -> "语音合成"
            ProviderKind.ASR -> "语音识别"
            ProviderKind.IMAGE -> "图片生成"
            ProviderKind.EMBEDDING -> "向量模型"
            ProviderKind.RERANK -> "重排序模型"
            else -> "聊天模型"
        }
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnAdd).setOnClickListener { showPresetPicker() }

        // 重排序模型页：显示「检索时启用 Rerank 精排」开关
        if (kind == ProviderKind.RERANK) {
            findViewById<View>(R.id.cardRerankToggle).visibility = View.VISIBLE
            val sw = findViewById<SwitchCompat>(R.id.swRerankEnable)
            sw.isChecked = Prefs.rerankEnabled()
            sw.setOnCheckedChangeListener { _, checked -> Prefs.setRerankEnabled(checked) }
        }

        // 语音识别页：显示内置「本机离线语音识别（Vosk 中文）」卡片
        if (kind == ProviderKind.ASR) {
            cardLocalAsr = findViewById<View>(R.id.cardLocalAsr).also { it.visibility = View.VISIBLE }
            tvLocalAsrDefaultBadge = findViewById(R.id.tvLocalAsrDefaultBadge)
            tvLocalAsrStatus = findViewById(R.id.tvLocalAsrStatus)
            pbLocalAsr = findViewById(R.id.pbLocalAsr)
            btnLocalAsrUse = findViewById(R.id.btnLocalAsrUse)
            btnLocalAsrAction = findViewById(R.id.btnLocalAsrAction)

            btnLocalAsrUse?.setOnClickListener {
                Prefs.setAsrMode(0)
                Toast.makeText(this, "已切换为本机离线语音识别", Toast.LENGTH_SHORT).show()
                refreshLocalAsrCard()
                adapter.notifyDataSetChanged()
            }
            btnLocalAsrAction?.setOnClickListener { handleLocalAsrAction() }
        }

        val rv = findViewById<RecyclerView>(R.id.recycler)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        items.clear()
        items.addAll(AppDatabase.get(this).getProviders(kind))
        if (kind == ProviderKind.ASR) refreshLocalAsrCard()
        adapter.notifyDataSetChanged()
    }

    private fun refreshLocalAsrCard() {
        val isLocalDefault = Prefs.asrMode() == 0
        val installed = VoskModelManager.isInstalled(this)
        val badge = tvLocalAsrDefaultBadge ?: return
        val status = tvLocalAsrStatus ?: return
        val btnUse = btnLocalAsrUse ?: return
        val btnAct = btnLocalAsrAction ?: return

        if (isLocalDefault) {
            badge.visibility = View.VISIBLE
            badge.background = ThemeManager.pillDrawable(ThemeManager.accent(), 8f, resources.displayMetrics.density)
            btnUse.visibility = View.GONE
        } else {
            badge.visibility = View.GONE
            btnUse.visibility = View.VISIBLE
        }

        if (!downloadingLocalAsr) {
            pbLocalAsr?.visibility = View.GONE
            if (installed) {
                status.text = "已就绪（${VoskModelManager.installedSizeMb(this)}）· 离线识别无需联网"
                btnAct.text = "删除模型"
                btnAct.background = ThemeManager.pillDrawable(0xFFE53935.toInt(), 8f, resources.displayMetrics.density)
            } else {
                status.text = "未下载（约 42 MB）· 下载后永久离线可用"
                btnAct.text = "下载离线模型"
                ThemeManager.applyPrimaryButton(btnAct, 8f)
            }
        }
    }

    private fun handleLocalAsrAction() {
        if (downloadingLocalAsr) return
        if (VoskModelManager.isInstalled(this)) {
            ModernSheet.showConfirm(
                this,
                "删除本机离线语音模型",
                "删除后可随时重新下载，确定删除吗？",
                positiveText = "删除",
                destructive = true
            ) {
                VoskModelManager.deleteModel(this)
                Toast.makeText(this, "已删除本机语音模型", Toast.LENGTH_SHORT).show()
                refreshLocalAsrCard()
            }
            return
        }
        downloadingLocalAsr = true
        pbLocalAsr?.visibility = View.VISIBLE
        pbLocalAsr?.progress = 0
        btnLocalAsrAction?.isEnabled = false
        btnLocalAsrAction?.text = "下载中..."
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                VoskModelManager.downloadAndInstall(this@ProviderListActivity) { pct, msg ->
                    runOnUiThread {
                        pbLocalAsr?.progress = pct
                        tvLocalAsrStatus?.text = msg
                    }
                }
            }
            downloadingLocalAsr = false
            btnLocalAsrAction?.isEnabled = true
            res.onSuccess {
                Prefs.setAsrMode(0)
                Toast.makeText(this@ProviderListActivity, "本机离线语音模型安装完成", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(this@ProviderListActivity, "下载失败：${err.message}", Toast.LENGTH_LONG).show()
            }
            refreshLocalAsrCard()
            adapter.notifyDataSetChanged()
        }
    }

    private fun showPresetPicker() {
        val presets = when (kind) {
            ProviderKind.TTS -> ProviderConfig.ttsPresets()
            ProviderKind.ASR -> ProviderConfig.asrPresets()
            ProviderKind.IMAGE -> ProviderConfig.imagePresets()
            ProviderKind.EMBEDDING -> ProviderConfig.embeddingPresets()
            ProviderKind.RERANK -> ProviderConfig.rerankPresets()
            else -> ProviderConfig.llmPresets()
        }
        val names = presets.map { it.name }.toTypedArray()
        ModernSheet.showActionMenu(this, "选择预设模板", names) { w ->
            val p = presets[w]
            startActivity(
                Intent(this, ProviderEditActivity::class.java)
                    .putExtra("kind", kind)
                    .putExtra("presetKey", p.presetKey)
            )
        }
    }

    private inner class Adapter : RecyclerView.Adapter<VH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_provider, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val p = items[pos]
            h.name.text = p.name
            val models = p.parsedModels()
            h.model.text = if (kind == ProviderKind.LLM && models.size > 1) {
                "${p.model.ifBlank { models.first().id }} 等 ${models.size} 个模型"
            } else {
                p.model.ifBlank { p.baseUrl }
            }
            val showDefault = if (kind == ProviderKind.ASR) p.isDefault && Prefs.asrMode() == 1 else p.isDefault
            if (showDefault) {
                h.badge.visibility = View.VISIBLE
                h.badge.background = ThemeManager.pillDrawable(ThemeManager.accent(), 8f, resources.displayMetrics.density)
            } else {
                h.badge.visibility = View.GONE
            }
            h.itemView.setOnClickListener {
                startActivity(
                    Intent(this@ProviderListActivity, ProviderEditActivity::class.java)
                        .putExtra("kind", kind)
                        .putExtra("providerId", p.id)
                )
            }
            h.itemView.setOnLongClickListener {
                ModernSheet.showActionMenu(
                    this@ProviderListActivity,
                    p.name,
                    arrayOf("设为全局默认", "删除"),
                    destructiveIndices = setOf(1)
                ) { w ->
                    if (w == 0) {
                        val prev = AppDatabase.get(this@ProviderListActivity).getDefaultProvider(kind)
                        AppDatabase.get(this@ProviderListActivity).setDefaultProvider(kind, p.id)
                        if (kind == ProviderKind.ASR) {
                            Prefs.setAsrMode(1)
                        }
                        if (kind == ProviderKind.EMBEDDING && prev != null && prev.id != p.id) {
                            ModernSheet.showConfirm(
                                this@ProviderListActivity,
                                "已切换向量模型",
                                "不同向量模型的维度与语义空间不一致。\n\n请前往各角色的「长期记忆管理」点击「重建向量索引」，否则历史记忆将无法参与向量检索。",
                                positiveText = "我知道了",
                                negativeText = null
                            ) {}
                        }
                    } else {
                        AppDatabase.get(this@ProviderListActivity).deleteProvider(p.id)
                    }
                    reload()
                }
                true
            }
        }
    }

    private class VH(v: View) : RecyclerView.ViewHolder(v) {
        val name: TextView = v.findViewById(R.id.tvProviderName)
        val badge: TextView = v.findViewById(R.id.tvDefaultBadge)
        val model: TextView = v.findViewById(R.id.tvProviderModel)
    }
}
