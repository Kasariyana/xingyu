package com.aichat.local.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.EmbeddingClient
import com.aichat.local.ai.ImageGenClient
import com.aichat.local.ai.LlmClient
import com.aichat.local.ai.LocalEmbeddingManager
import com.aichat.local.ai.LocalRerankManager
import com.aichat.local.ai.ModelFetcher
import com.aichat.local.ai.RerankClient
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.ModelEntry
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.model.TtsProtocol
import com.aichat.local.voice.AsrClient
import com.aichat.local.voice.TtsRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProviderEditActivity : AppCompatActivity() {

    private lateinit var kind: String
    private var editing: ProviderConfig? = null
    private var selectedProtocol = TtsProtocol.OPENAI_SPEECH
    private var selectedPresetKey = "custom"
    private var testPlayer: MediaPlayer? = null

    private lateinit var etName: EditText
    private lateinit var tvProtocol: TextView
    private lateinit var etUrl: EditText
    private lateinit var etKey: EditText
    private lateinit var etModel: EditText
    private lateinit var etVoice: EditText
    private lateinit var modelsContainer: LinearLayout
    private lateinit var tvModelsEmpty: View

    private val modelList = mutableListOf<ModelEntry>()
    private var primaryModelId: String = ""
    private fun isMultiModelKind(): Boolean = kind == ProviderKind.LLM || kind == ProviderKind.IMAGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_provider_edit)

        kind = intent.getStringExtra("kind") ?: ProviderKind.LLM
        val pid = intent.getStringExtra("providerId")
        val presetKey = intent.getStringExtra("presetKey")

        etName = findViewById(R.id.etName)
        tvProtocol = findViewById(R.id.tvProtocol)
        etUrl = findViewById(R.id.etUrl)
        etKey = findViewById(R.id.etKey)
        etModel = findViewById(R.id.etModel)
        etVoice = findViewById(R.id.etVoice)
        modelsContainer = findViewById(R.id.modelsContainer)
        tvModelsEmpty = findViewById(R.id.tvModelsEmpty)

        if (kind == ProviderKind.TTS) {
            findViewById<View>(R.id.rowProtocol).visibility = View.VISIBLE
            findViewById<View>(R.id.rowVoice).visibility = View.VISIBLE
            findViewById<TextView>(R.id.btnTest).text = "试听当前配置"
        } else if (isMultiModelKind()) {
            findViewById<View>(R.id.rowSingleModel).visibility = View.GONE
            findViewById<View>(R.id.cardModelManager).visibility = View.VISIBLE
        }

        val initial = if (!pid.isNullOrBlank()) {
            editing = AppDatabase.get(this).getProvider(pid)
            findViewById<View>(R.id.btnDelete).visibility = View.VISIBLE
            editing
        } else {
            val allPresets = when (kind) {
                ProviderKind.TTS -> ProviderConfig.ttsPresets()
                ProviderKind.ASR -> ProviderConfig.asrPresets()
                ProviderKind.IMAGE -> ProviderConfig.imagePresets()
                ProviderKind.EMBEDDING -> ProviderConfig.embeddingPresets()
                ProviderKind.RERANK -> ProviderConfig.rerankPresets()
                else -> ProviderConfig.llmPresets()
            }
            allPresets.firstOrNull { it.presetKey == presetKey } ?: allPresets.last()
        }

        if (initial != null) {
            selectedPresetKey = initial.presetKey
            etName.setText(initial.name)
            selectedProtocol = initial.protocol.ifBlank { TtsProtocol.OPENAI_SPEECH }
            updateProtocolLabel()
            etUrl.setText(initial.baseUrl)
            etKey.setText(initial.apiKey)
            etModel.setText(initial.model)
            etVoice.setText(initial.defaultVoice)
            if (isMultiModelKind()) {
                modelList.clear()
                modelList.addAll(initial.parsedModels())
                primaryModelId = initial.model.ifBlank { modelList.firstOrNull()?.id.orEmpty() }
                renderModelList()
            }
            if (kind == ProviderKind.EMBEDDING && (initial.presetKey == "local_emb" || initial.baseUrl.startsWith("local://"))) {
                setupLocalModelCard(isRerank = false)
            } else if (kind == ProviderKind.RERANK && (initial.presetKey == "local_rerank" || initial.baseUrl.startsWith("local://"))) {
                setupLocalModelCard(isRerank = true)
            }
        }

        tvProtocol.setOnClickListener {
            val opts = arrayOf("系统 TTS（本机免费离线）", "小米 MiMo (/chat/completions + audio)", "OpenAI 标准 (/audio/speech)")
            val curIdx = when (selectedProtocol) {
                TtsProtocol.SYSTEM_TTS -> 0
                TtsProtocol.MIMO_CHAT -> 1
                else -> 2
            }
            ModernSheet.showSingleChoice(this, "选择 TTS 协议", opts, curIdx) { w ->
                selectedProtocol = when (w) {
                    0 -> TtsProtocol.SYSTEM_TTS
                    1 -> TtsProtocol.MIMO_CHAT
                    else -> TtsProtocol.OPENAI_SPEECH
                }
                if (selectedProtocol == TtsProtocol.SYSTEM_TTS) {
                    etUrl.setText("system://tts")
                    etModel.setText("android-tts")
                    selectedPresetKey = "system_tts"
                }
                updateProtocolLabel()
            }
        }

        findViewById<View>(R.id.btnPickVoice).setOnClickListener {
            val voices = if (selectedProtocol == TtsProtocol.MIMO_CHAT) ProviderConfig.MIMO_VOICES else ProviderConfig.OPENAI_VOICES
            val cur = voices.indexOf(etVoice.text.toString().trim()).coerceAtLeast(0)
            ModernSheet.showSingleChoice(this, "选择预设音色", voices, cur) { w ->
                etVoice.setText(voices[w])
            }
        }

        findViewById<View>(R.id.btnFetchModels).setOnClickListener { fetchModelList(multiAdd = false) }
        val btnFetchLlm = findViewById<TextView>(R.id.btnFetchLlmModels)
        btnFetchLlm.setTextColor(ThemeManager.accent())
        btnFetchLlm.setOnClickListener { fetchModelList(multiAdd = true) }
        findViewById<View>(R.id.btnManualAddModel).setOnClickListener { showManualAddModelDialog() }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnSave).setOnClickListener { save() }
        findViewById<View>(R.id.btnTest).setOnClickListener { testProvider() }
        findViewById<View>(R.id.btnDelete).setOnClickListener {
            editing?.let {
                AppDatabase.get(this).deleteProvider(it.id)
                finish()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { testPlayer?.release() } catch (_: Exception) {}
    }

    private fun updateProtocolLabel() {
        tvProtocol.text = when (selectedProtocol) {
            TtsProtocol.SYSTEM_TTS -> "系统 TTS（本机免费离线，无需 Key）"
            TtsProtocol.MIMO_CHAT -> "小米 MiMo (/chat/completions + audio)"
            else -> "OpenAI 标准 (/audio/speech)"
        }
    }

    private fun setupLocalModelCard(isRerank: Boolean) {
        findViewById<View>(R.id.cardLocalEmb).visibility = View.VISIBLE
        val tvStatus = findViewById<TextView>(R.id.tvLocalEmbStatus)
        val pb = findViewById<android.widget.ProgressBar>(R.id.pbLocalEmb)
        val btnDl = findViewById<TextView>(R.id.btnDownloadLocalEmb)
        val btnDel = findViewById<TextView>(R.id.btnDeleteLocalEmb)
        ThemeManager.applyPrimaryButton(btnDl, 8f)

        fun refreshLocal() {
            val ok = if (isRerank) LocalRerankManager.isInstalled(this) else LocalEmbeddingManager.isInstalled(this)
            val sizeStr = if (isRerank) LocalRerankManager.installedSizeMb(this) else LocalEmbeddingManager.installedSizeMb(this)
            val label = if (isRerank) "离线重排序模型 (ONNX ~23MB)" else "BGE 中文离线向量模型 (ONNX ~24MB)"
            tvStatus.text = if (ok) {
                "状态：已安装（$sizeStr），离线推理可用，无需 API Key"
            } else {
                "状态：未安装 $label，点击下方通过国内镜像下载"
            }
            btnDl.text = if (ok) "重新下载模型" else "下载本机离线模型"
            btnDel.visibility = if (ok) View.VISIBLE else View.GONE
        }
        refreshLocal()

        btnDl.setOnClickListener {
            btnDl.isEnabled = false
            pb.visibility = View.VISIBLE
            pb.progress = 5
            lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) {
                    if (isRerank) {
                        LocalRerankManager.downloadAndInstall(this@ProviderEditActivity) { pct, msg ->
                            runOnUiThread { pb.progress = pct; tvStatus.text = msg }
                        }
                    } else {
                        LocalEmbeddingManager.downloadAndInstall(this@ProviderEditActivity) { pct, msg ->
                            runOnUiThread { pb.progress = pct; tvStatus.text = msg }
                        }
                    }
                }
                btnDl.isEnabled = true
                pb.visibility = View.GONE
                if (res.isSuccess) {
                    refreshLocal()
                    Toast.makeText(this@ProviderEditActivity, "本机离线模型已就绪", Toast.LENGTH_SHORT).show()
                } else {
                    tvStatus.text = "下载失败：${res.exceptionOrNull()?.message}"
                }
            }
        }
        btnDel.setOnClickListener {
            if (isRerank) LocalRerankManager.deleteModel(this) else LocalEmbeddingManager.deleteModel(this)
            refreshLocal()
            Toast.makeText(this, "已删除本机离线模型", Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderModelList() {
        modelsContainer.removeAllViews()
        tvModelsEmpty.visibility = if (modelList.isEmpty()) View.VISIBLE else View.GONE
        if (modelList.isNotEmpty() && modelList.none { it.id == primaryModelId }) {
            primaryModelId = modelList.first().id
        }
        val d = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val red = resources.getColor(R.color.wx_red, theme)

        modelList.forEachIndexed { idx, entry ->
            if (idx > 0) {
                val div = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                        topMargin = (8 * d).toInt()
                        bottomMargin = (8 * d).toInt()
                    }
                    setBackgroundColor(resources.getColor(R.color.wx_divider, theme))
                }
                modelsContainer.addView(div)
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    primaryModelId = entry.id
                    renderModelList()
                }
            }

            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val tvId = TextView(this).apply {
                text = entry.id
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(resources.getColor(R.color.wx_text_primary, theme))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            titleRow.addView(tvId)

            if (entry.id == primaryModelId) {
                val badge = TextView(this).apply {
                    text = "默认"
                    textSize = 10.5f
                    setTextColor(accent)
                    setPadding((6 * d).toInt(), (2 * d).toInt(), (6 * d).toInt(), (2 * d).toInt())
                    background = GradientDrawable().apply {
                        cornerRadius = 8 * d
                        setColor(Color.argb(26, Color.red(accent), Color.green(accent), Color.blue(accent)))
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = (6 * d).toInt()
                    }
                }
                titleRow.addView(badge)
            }

            val paramParts = mutableListOf<String>()
            if (kind == ProviderKind.LLM) {
                paramParts.add("T=${entry.temperature}")
                paramParts.add("Max=${entry.maxTokens}")
                if (entry.topP < 0.999f) paramParts.add("TopP=${entry.topP}")
                if (entry.presencePenalty != 0f) paramParts.add("PP=${entry.presencePenalty}")
                if (entry.frequencyPenalty != 0f) paramParts.add("FP=${entry.frequencyPenalty}")
            } else {
                paramParts.add("点击设为该渠道默认生图模型")
            }

            val subRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (3 * d).toInt()
                }
            }
            if (kind == ProviderKind.LLM) {
                addCapIcons(subRow, entry.supportVision, entry.supportThinking, entry.supportTools, entry.supportWebSearch, d)
            }
            val tvParams = TextView(this).apply {
                text = paramParts.joinToString(" · ")
                textSize = 11.5f
                setTextColor(resources.getColor(R.color.wx_text_secondary, theme))
            }
            subRow.addView(tvParams)
            infoCol.addView(titleRow)
            infoCol.addView(subRow)

            val btnParams = if (kind == ProviderKind.LLM) TextView(this).apply {
                text = "参数"
                textSize = 12f
                setTextColor(accent)
                setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 12 * d
                    setColor(Color.argb(22, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (8 * d).toInt()
                }
                setOnClickListener { showModelParamsDialog(entry) }
            } else null

            val btnDel = TextView(this).apply {
                text = "删除"
                textSize = 12f
                setTextColor(red)
                setPadding((8 * d).toInt(), (5 * d).toInt(), (4 * d).toInt(), (5 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (4 * d).toInt()
                }
                setOnClickListener {
                    modelList.remove(entry)
                    renderModelList()
                }
            }

            row.addView(infoCol)
            if (btnParams != null) row.addView(btnParams)
            row.addView(btnDel)
            modelsContainer.addView(row)
        }
    }

    private fun addCapIcons(
        parent: LinearLayout,
        vision: Boolean,
        thinking: Boolean,
        tools: Boolean,
        web: Boolean,
        d: Float
    ) {
        val sz = (15 * d).toInt()
        val gap = (5 * d).toInt()
        fun addIcon(resId: Int, desc: String) {
            val iv = ImageView(this).apply {
                setImageResource(resId)
                contentDescription = desc
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { marginEnd = gap }
            }
            parent.addView(iv)
        }
        if (vision) addIcon(R.drawable.ic_cap_vision, "视觉识别")
        if (thinking) addIcon(R.drawable.ic_cap_thinking, "深度思考")
        if (tools) addIcon(R.drawable.ic_cap_tools, "工具调用")
        if (web) addIcon(R.drawable.ic_cap_web, "联网能力")
        if (vision || thinking || tools || web) {
            parent.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams((3 * d).toInt(), 1)
            })
        }
    }

    private fun showManualAddModelDialog() {
        val d = resources.displayMetrics.density
        val et = EditText(this).apply {
            hint = "输入模型 ID（如 deepseek-chat / gpt-4o）"
            isSingleLine = true
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
        }
        val wrap = android.widget.FrameLayout(this).apply {
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
            addView(et)
        }
        ModernSheet.showCustomView(this, "手动添加模型", wrap, positiveText = "添加") {
            val mid = et.text.toString().trim()
            if (mid.isNotEmpty()) {
                if (modelList.any { it.id == mid }) {
                    Toast.makeText(this, "该模型已在列表中", Toast.LENGTH_SHORT).show()
                } else {
                    val autoVision = if (kind == ProviderKind.LLM) ModelFetcher.inferVisionByModelId(mid) else false
                    val autoThink = if (kind == ProviderKind.LLM) ModelFetcher.inferThinkingByModelId(mid) else false
                    val autoTools = if (kind == ProviderKind.LLM) ModelFetcher.inferToolsByModelId(mid) else false
                    val autoWeb = if (kind == ProviderKind.LLM) ModelFetcher.inferWebSearchByModelId(mid) else false
                    modelList.add(
                        ModelEntry(
                            id = mid,
                            supportVision = autoVision,
                            supportThinking = autoThink,
                            supportTools = autoTools,
                            supportWebSearch = autoWeb
                        )
                    )
                    if (primaryModelId.isBlank()) primaryModelId = mid
                    renderModelList()
                }
            }
        }
    }

    private fun showModelParamsDialog(entry: ModelEntry) {
        val d = resources.displayMetrics.density
        val sv = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (14 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }

        fun makeField(label: String, value: String, decimal: Boolean): EditText {
            box.addView(TextView(this).apply {
                text = label
                textSize = 12.5f
                setTextColor(resources.getColor(R.color.wx_text_secondary, theme))
                setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
            })
            val et = EditText(this).apply {
                setText(value)
                isSingleLine = true
                inputType = if (decimal) {
                    InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                } else {
                    InputType.TYPE_CLASS_NUMBER
                }
                setBackgroundResource(R.drawable.bg_input_box)
                setPadding((12 * d).toInt(), (9 * d).toInt(), (12 * d).toInt(), (9 * d).toInt())
            }
            box.addView(et)
            return et
        }

        val etTemp = makeField("Temperature（温度 0.0 ~ 2.0，默认 0.7）", entry.temperature.toString(), true)
        val etMax = makeField("Max Tokens（单次最大输出，默认 2048）", entry.maxTokens.toString(), false)
        val etTopP = makeField("Top P（核采样 0.05 ~ 1.0，默认 1.0）", entry.topP.toString(), true)
        val etPresence = makeField("Presence Penalty（话题新颖度 -2.0 ~ 2.0，默认 0.0）", entry.presencePenalty.toString(), true)
        val etFreq = makeField("Frequency Penalty（重复惩罚 -2.0 ~ 2.0，默认 0.0）", entry.frequencyPenalty.toString(), true)

        box.addView(TextView(this).apply {
            text = "模型能力声明（可手动配置）"
            textSize = 12.5f
            setTextColor(resources.getColor(R.color.wx_text_secondary, theme))
            setPadding(0, (14 * d).toInt(), 0, (4 * d).toInt())
        })

        fun makeCapSwitch(iconRes: Int, label: String, checked: Boolean): SwitchCompat {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt())
            }
            val iv = ImageView(this).apply {
                setImageResource(iconRes)
                layoutParams = LinearLayout.LayoutParams((18 * d).toInt(), (18 * d).toInt()).apply {
                    marginEnd = (8 * d).toInt()
                }
            }
            val tv = TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@ProviderEditActivity, R.color.wx_text_primary))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val sw = SwitchCompat(this).apply { isChecked = checked }
            row.addView(iv)
            row.addView(tv)
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
            box.addView(row)
            return sw
        }

        val swVision = makeCapSwitch(R.drawable.ic_cap_vision, "视觉识别 (Vision)", entry.supportVision)
        val swThinking = makeCapSwitch(R.drawable.ic_cap_thinking, "深度思考 (Thinking)", entry.supportThinking)
        val swTools = makeCapSwitch(R.drawable.ic_cap_tools, "工具调用 (Tools)", entry.supportTools)
        val swWeb = makeCapSwitch(R.drawable.ic_cap_web, "联网搜索 (Web)", entry.supportWebSearch)
        sv.addView(box)

        ModernSheet.showCustomView(this, "模型参数 · ${entry.id}", sv, positiveText = "确定") {
            entry.temperature = etTemp.text.toString().toFloatOrNull()?.coerceIn(0f, 2f) ?: 0.7f
            entry.maxTokens = etMax.text.toString().toIntOrNull()?.coerceIn(64, 65536) ?: 2048
            entry.topP = etTopP.text.toString().toFloatOrNull()?.coerceIn(0.05f, 1.0f) ?: 1.0f
            entry.presencePenalty = etPresence.text.toString().toFloatOrNull()?.coerceIn(-2f, 2f) ?: 0f
            entry.frequencyPenalty = etFreq.text.toString().toFloatOrNull()?.coerceIn(-2f, 2f) ?: 0f
            entry.supportVision = swVision.isChecked
            entry.supportThinking = swThinking.isChecked
            entry.supportTools = swTools.isChecked
            entry.supportWebSearch = swWeb.isChecked
            renderModelList()
        }
    }

    private fun buildConfig(): ProviderConfig {
        val base = editing ?: ProviderConfig(kind = kind, name = "")
        if (isMultiModelKind()) {
            val primary = modelList.firstOrNull { it.id == primaryModelId } ?: modelList.firstOrNull()
            return base.copy(
                kind = kind,
                presetKey = selectedPresetKey,
                name = etName.text.toString().trim().ifEmpty { "未命名渠道" },
                protocol = "",
                baseUrl = etUrl.text.toString().trim(),
                apiKey = etKey.text.toString().trim(),
                model = primary?.id.orEmpty(),
                temperature = primary?.temperature ?: 0.7f,
                maxTokens = primary?.maxTokens ?: 2048,
                topP = primary?.topP ?: 1.0f,
                presencePenalty = primary?.presencePenalty ?: 0f,
                frequencyPenalty = primary?.frequencyPenalty ?: 0f,
                supportVision = primary?.supportVision ?: false,
                modelsJson = ProviderConfig.encodeModels(modelList)
            )
        }
        return base.copy(
            kind = kind,
            presetKey = selectedPresetKey,
            name = etName.text.toString().trim().ifEmpty { "未命名配置" },
            protocol = if (kind == ProviderKind.TTS) selectedProtocol else "",
            baseUrl = if (kind == ProviderKind.TTS && selectedProtocol == TtsProtocol.SYSTEM_TTS) "system://tts" else etUrl.text.toString().trim(),
            apiKey = etKey.text.toString().trim(),
            model = if (kind == ProviderKind.TTS && selectedProtocol == TtsProtocol.SYSTEM_TTS) "android-tts" else etModel.text.toString().trim(),
            defaultVoice = etVoice.text.toString().trim()
        )
    }

    private fun save() {
        val cfg = buildConfig()
        val isSysTts = (kind == ProviderKind.TTS && selectedProtocol == TtsProtocol.SYSTEM_TTS)
        val isLocalModel = (kind == ProviderKind.EMBEDDING && (cfg.presetKey == "local_emb" || cfg.baseUrl.startsWith("local://"))) ||
            (kind == ProviderKind.RERANK && (cfg.presetKey == "local_rerank" || cfg.baseUrl.startsWith("local://")))
        if (!isSysTts && !isLocalModel && cfg.baseUrl.isBlank()) {
            etUrl.error = "请填写 API 地址"
            return
        }
        if (isMultiModelKind()) {
            if (modelList.isEmpty()) {
                Toast.makeText(this, "请至少添加一个模型", Toast.LENGTH_SHORT).show()
                return
            }
        } else if (!isSysTts && !isLocalModel && cfg.model.isBlank()) {
            etModel.error = "请填写模型名称"
            return
        }
        if (cfg.apiKey.isNotBlank() && com.aichat.local.util.KeyVault.isPublicCleartextHttp(cfg.baseUrl)) {
            ModernSheet.showConfirm(
                this,
                title = "明文 HTTP 安全提醒",
                message = "当前接口地址为公网明文 http:// 且已填写 API Key，密钥与对话内容在传输中未加密。建议改用 https://，确定仍要保存吗？",
                positiveText = "仍要保存",
                negativeText = "返回修改"
            ) { commitSave(cfg) }
            return
        }
        commitSave(cfg)
    }

    private fun commitSave(cfg: ProviderConfig) {
        val prevEmb = if (kind == ProviderKind.EMBEDDING) AppDatabase.get(this).getDefaultProvider(ProviderKind.EMBEDDING) else null
        AppDatabase.get(this).upsertProvider(cfg)
        if (kind == ProviderKind.EMBEDDING && prevEmb != null && (prevEmb.id != cfg.id || prevEmb.model != cfg.model)) {
            ModernSheet.showConfirm(
                this,
                title = "提示：需重建向量",
                message = "您修改或新增了向量模型配置。切换向量模型后，请前往各角色的「长期记忆管理」中点击「重建向量索引」，确保旧记忆正常检索。",
                positiveText = "我知道了",
                negativeText = null
            ) { finish() }
            return
        }
        Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun testProvider() {
        val cfg = buildConfig()
        if (cfg.model.isBlank()) {
            Toast.makeText(this, "请先添加或填写至少一个模型", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "正在测试 ${cfg.model}...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val msg = withContext(Dispatchers.IO) {
                when (kind) {
                    ProviderKind.LLM -> LlmClient.test(cfg).fold({ "连接成功：$it" }, { "失败：${it.message}" })
                    ProviderKind.ASR -> AsrClient.test(cacheDir, cfg).fold({ it }, { "失败：${it.message}" })
                    ProviderKind.IMAGE -> ImageGenClient.generate(this@ProviderEditActivity, cfg, "a cute cat sitting on a wooden desk, warm sunlight").fold({ f ->
                        f.delete()
                        "生图测试成功，接口正常"
                    }, { "失败：${it.message}" })
                    ProviderKind.EMBEDDING -> EmbeddingClient.embed(cfg, "测试向量连接").fold({ "连接成功，向量维度：${it.size}" }, { "失败：${it.message}" })
                    ProviderKind.RERANK -> RerankClient.rerank(cfg, "天气", listOf("今天天气很好", "晚饭吃拉面"), 2).fold({ "连接成功，返回 ${it.size} 条重排结果" }, { "失败：${it.message}" })
                    ProviderKind.TTS -> TtsRouter.synthesize(this@ProviderEditActivity, cfg, "你好，这是语音合成试听测试。", cfg.defaultVoice, "自然亲切地说话").fold({ f ->
                        runOnUiThread {
                            try {
                                testPlayer?.release()
                                testPlayer = MediaPlayer().apply {
                                    setDataSource(f.absolutePath)
                                    setOnCompletionListener { f.delete() }
                                    prepare()
                                    start()
                                }
                            } catch (_: Exception) {}
                        }
                        "合成成功，正在播放试听"
                    }, { "失败：${it.message}" })
                    else -> "完成"
                }
            }
            Toast.makeText(this@ProviderEditActivity, msg, Toast.LENGTH_LONG).show()
        }
    }

    private fun fetchModelList(multiAdd: Boolean) {
        val baseUrl = etUrl.text.toString().trim()
        val apiKey = etKey.text.toString().trim()
        if (baseUrl.isBlank()) {
            etUrl.error = "请先填写 API 地址"
            return
        }
        val btn = if (multiAdd) findViewById<TextView>(R.id.btnFetchLlmModels) else findViewById<TextView>(R.id.btnFetchModels)
        val oldText = btn.text
        btn.isEnabled = false
        btn.text = "获取中..."
        lifecycleScope.launch {
            if (multiAdd) {
                val res = withContext(Dispatchers.IO) { ModelFetcher.fetchModelInfos(baseUrl, apiKey) }
                btn.isEnabled = true
                btn.text = oldText
                res.onSuccess { infos ->
                    showMultiModelAddDialog(infos)
                }.onFailure { err ->
                    Toast.makeText(this@ProviderEditActivity, err.message ?: "获取失败", Toast.LENGTH_LONG).show()
                }
            } else {
                val res = withContext(Dispatchers.IO) { ModelFetcher.fetchModels(baseUrl, apiKey) }
                btn.isEnabled = true
                btn.text = oldText
                res.onSuccess { models ->
                    showSingleModelPickerDialog(models)
                }.onFailure { err ->
                    Toast.makeText(this@ProviderEditActivity, err.message ?: "获取失败", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showMultiModelAddDialog(allModels: List<com.aichat.local.ai.FetchedModelInfo>) {
        val d = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val dividerColor = ContextCompat.getColor(this, R.color.wx_divider)
        val softAccent = Color.argb(26, Color.red(accent), Color.green(accent), Color.blue(accent))

        val filtered = allModels.toMutableList()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val etSearch = EditText(this).apply {
            hint = "搜索模型并点击添加/移除（共 ${allModels.size} 个）"
            isSingleLine = true
            setBackgroundResource(R.drawable.bg_input_box)
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            textSize = 14f
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        val listAdapter = object : android.widget.BaseAdapter() {
            override fun getCount(): Int = filtered.size
            override fun getItem(position: Int): Any = filtered[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val info = filtered[position]
                val added = modelList.any { it.id == info.id }
                val row = LinearLayout(this@ProviderEditActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((12 * d).toInt(), (11 * d).toInt(), (12 * d).toInt(), (11 * d).toInt())
                    background = GradientDrawable().apply {
                        cornerRadius = 11 * d
                        setColor(if (added) softAccent else Color.TRANSPARENT)
                    }
                }
                val col = LinearLayout(this@ProviderEditActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(this@ProviderEditActivity).apply {
                    text = info.id
                    textSize = 13.5f
                    setTextColor(if (added) accent else textPrimary)
                    if (added) setTypeface(null, android.graphics.Typeface.BOLD)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                if (kind == ProviderKind.LLM && (info.supportVision || info.supportThinking || info.supportTools || info.supportWebSearch)) {
                    val capRow = LinearLayout(this@ProviderEditActivity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = (3 * d).toInt() }
                    }
                    addCapIcons(capRow, info.supportVision, info.supportThinking, info.supportTools, info.supportWebSearch, d)
                    col.addView(capRow)
                }
                val badge = TextView(this@ProviderEditActivity).apply {
                    text = if (added) "✓ 已添加" else "+ 添加"
                    textSize = 12f
                    setTextColor(if (added) accent else textSecondary)
                    setPadding((8 * d).toInt(), (3 * d).toInt(), (8 * d).toInt(), (3 * d).toInt())
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginStart = (8 * d).toInt() }
                }
                row.addView(col)
                row.addView(badge)
                return row
            }
        }
        val listView = ListView(this).apply {
            adapter = listAdapter
            divider = android.graphics.drawable.ColorDrawable(dividerColor)
            dividerHeight = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.48f).toInt()
            )
        }
        container.addView(etSearch)
        container.addView(listView)

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val kw = s?.toString()?.trim()?.lowercase().orEmpty()
                filtered.clear()
                if (kw.isEmpty()) filtered.addAll(allModels)
                else filtered.addAll(allModels.filter { it.id.lowercase().contains(kw) })
                listAdapter.notifyDataSetChanged()
            }
        })
        listView.setOnItemClickListener { _, _, pos, _ ->
            if (pos in filtered.indices) {
                val info = filtered[pos]
                val mid = info.id
                val existing = modelList.firstOrNull { it.id == mid }
                if (existing != null) {
                    modelList.remove(existing)
                } else {
                    modelList.add(
                        ModelEntry(
                            id = mid,
                            supportVision = if (kind == ProviderKind.LLM) info.supportVision else false,
                            supportThinking = if (kind == ProviderKind.LLM) info.supportThinking else false,
                            supportTools = if (kind == ProviderKind.LLM) info.supportTools else false,
                            supportWebSearch = if (kind == ProviderKind.LLM) info.supportWebSearch else false
                        )
                    )
                    if (primaryModelId.isBlank()) primaryModelId = mid
                }
                listAdapter.notifyDataSetChanged()
                renderModelList()
            }
        }
        ModernSheet.showCustomView(this, "选择渠道模型", container, positiveText = "完成", negativeText = null) {}
    }

    private fun showSingleModelPickerDialog(allModels: List<String>) {
        val d = resources.displayMetrics.density
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val dividerColor = ContextCompat.getColor(this, R.color.wx_divider)

        val filtered = allModels.toMutableList()
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val etSearch = EditText(this).apply {
            hint = "搜索过滤（共 ${allModels.size} 个模型）"
            isSingleLine = true
            setBackgroundResource(R.drawable.bg_input_box)
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            textSize = 14f
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
        }
        val listAdapter = object : android.widget.BaseAdapter() {
            override fun getCount(): Int = filtered.size
            override fun getItem(position: Int): Any = filtered[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                return TextView(this@ProviderEditActivity).apply {
                    text = filtered[position]
                    textSize = 14f
                    setTextColor(textPrimary)
                    setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
                }
            }
        }
        val listView = ListView(this).apply {
            adapter = listAdapter
            divider = android.graphics.drawable.ColorDrawable(dividerColor)
            dividerHeight = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.45f).toInt()
            )
        }
        container.addView(etSearch)
        container.addView(listView)

        val dlg = ModernSheet.showCustomView(this, "选择模型", container, positiveText = "关闭", negativeText = null) {}
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val kw = s?.toString()?.trim()?.lowercase().orEmpty()
                filtered.clear()
                if (kw.isEmpty()) filtered.addAll(allModels)
                else filtered.addAll(allModels.filter { it.lowercase().contains(kw) })
                listAdapter.notifyDataSetChanged()
            }
        })
        listView.setOnItemClickListener { _, _, pos, _ ->
            if (pos in filtered.indices) {
                etModel.setText(filtered[pos])
                dlg.dismiss()
            }
        }
    }
}
