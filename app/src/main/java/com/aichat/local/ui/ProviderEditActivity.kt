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
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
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
        } else if (kind == ProviderKind.LLM) {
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
            if (kind == ProviderKind.LLM) {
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
            AlertDialog.Builder(this)
                .setTitle("选择 TTS 协议")
                .setItems(opts) { _, w ->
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
                .show()
        }

        findViewById<View>(R.id.btnPickVoice).setOnClickListener {
            val voices = if (selectedProtocol == TtsProtocol.MIMO_CHAT) ProviderConfig.MIMO_VOICES else ProviderConfig.OPENAI_VOICES
            AlertDialog.Builder(this)
                .setTitle("选择预设音色")
                .setItems(voices) { _, w -> etVoice.setText(voices[w]) }
                .show()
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

            val paramParts = mutableListOf(
                "T=${entry.temperature}",
                "Max=${entry.maxTokens}"
            )
            if (entry.topP < 0.999f) paramParts.add("TopP=${entry.topP}")
            if (entry.presencePenalty != 0f) paramParts.add("PP=${entry.presencePenalty}")
            if (entry.frequencyPenalty != 0f) paramParts.add("FP=${entry.frequencyPenalty}")
            if (entry.supportVision) paramParts.add("视觉")

            val tvParams = TextView(this).apply {
                text = paramParts.joinToString(" · ")
                textSize = 11.5f
                setTextColor(resources.getColor(R.color.wx_text_secondary, theme))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (2 * d).toInt()
                }
            }
            infoCol.addView(titleRow)
            infoCol.addView(tvParams)

            val btnParams = TextView(this).apply {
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
            }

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
            row.addView(btnParams)
            row.addView(btnDel)
            modelsContainer.addView(row)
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
                    val autoVision = ModelFetcher.inferVisionByModelId(mid)
                    modelList.add(ModelEntry(id = mid, supportVision = autoVision))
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

        val swVision = SwitchCompat(this).apply {
            text = "支持图片视觉理解 (Vision)"
            isChecked = entry.supportVision
            setPadding(0, (14 * d).toInt(), 0, (4 * d).toInt())
        }
        box.addView(swVision)
        sv.addView(box)

        ModernSheet.showCustomView(this, "模型参数 · ${entry.id}", sv, positiveText = "确定") {
            entry.temperature = etTemp.text.toString().toFloatOrNull()?.coerceIn(0f, 2f) ?: 0.7f
            entry.maxTokens = etMax.text.toString().toIntOrNull()?.coerceIn(64, 65536) ?: 2048
            entry.topP = etTopP.text.toString().toFloatOrNull()?.coerceIn(0.05f, 1.0f) ?: 1.0f
            entry.presencePenalty = etPresence.text.toString().toFloatOrNull()?.coerceIn(-2f, 2f) ?: 0f
            entry.frequencyPenalty = etFreq.text.toString().toFloatOrNull()?.coerceIn(-2f, 2f) ?: 0f
            entry.supportVision = swVision.isChecked
            renderModelList()
        }
    }

    private fun buildConfig(): ProviderConfig {
        val base = editing ?: ProviderConfig(kind = kind, name = "")
        if (kind == ProviderKind.LLM) {
            val primary = modelList.firstOrNull { it.id == primaryModelId } ?: modelList.firstOrNull()
            return base.copy(
                kind = kind,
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
        if (kind == ProviderKind.LLM) {
            if (modelList.isEmpty()) {
                Toast.makeText(this, "请至少添加一个模型", Toast.LENGTH_SHORT).show()
                return
            }
        } else if (!isSysTts && !isLocalModel && cfg.model.isBlank()) {
            etModel.error = "请填写模型名称"
            return
        }
        val prevEmb = if (kind == ProviderKind.EMBEDDING) AppDatabase.get(this).getDefaultProvider(ProviderKind.EMBEDDING) else null
        AppDatabase.get(this).upsertProvider(cfg)
        if (kind == ProviderKind.EMBEDDING && prevEmb != null && (prevEmb.id != cfg.id || prevEmb.model != cfg.model)) {
            AlertDialog.Builder(this)
                .setTitle("提示：需重建向量")
                .setMessage("您修改或新增了向量模型配置。切换向量模型后，请前往各角色的「长期记忆管理」中点击「重建向量索引」，确保旧记忆正常检索。")
                .setPositiveButton("我知道了") { _, _ -> finish() }
                .setCancelable(false)
                .show()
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
        val filtered = allModels.toMutableList()
        val displayItems = mutableListOf<String>()
        fun rebuildLabels() {
            displayItems.clear()
            val existingIds = modelList.map { it.id }.toSet()
            for (info in filtered) {
                val mark = if (existingIds.contains(info.id)) "✓" else "+"
                val vTag = if (info.supportVision) "  [视觉]" else ""
                displayItems.add("$mark  ${info.id}$vTag")
            }
        }
        rebuildLabels()

        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, displayItems)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 8)
        }
        val etSearch = EditText(this).apply {
            hint = "搜索模型并点击添加/移除（共 ${allModels.size} 个）"
            isSingleLine = true
        }
        val listView = ListView(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.48f).toInt()
            )
        }
        container.addView(etSearch)
        container.addView(listView)

        val dlg = AlertDialog.Builder(this)
            .setTitle("添加渠道模型")
            .setView(container)
            .setPositiveButton("完成", null)
            .create()

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val kw = s?.toString()?.trim()?.lowercase().orEmpty()
                filtered.clear()
                if (kw.isEmpty()) filtered.addAll(allModels)
                else filtered.addAll(allModels.filter { it.id.lowercase().contains(kw) })
                rebuildLabels()
                adapter.notifyDataSetChanged()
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
                    modelList.add(ModelEntry(id = mid, supportVision = info.supportVision))
                    if (primaryModelId.isBlank()) primaryModelId = mid
                }
                rebuildLabels()
                adapter.notifyDataSetChanged()
                renderModelList()
            }
        }
        dlg.show()
    }

    private fun showSingleModelPickerDialog(allModels: List<String>) {
        val filtered = allModels.toMutableList()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, filtered)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 8)
        }
        val etSearch = EditText(this).apply {
            hint = "搜索过滤（共 ${allModels.size} 个模型）"
            isSingleLine = true
        }
        val listView = ListView(this).apply {
            this.adapter = adapter
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.45f).toInt()
            )
        }
        container.addView(etSearch)
        container.addView(listView)

        val dlg = AlertDialog.Builder(this)
            .setTitle("选择模型")
            .setView(container)
            .setNegativeButton("取消", null)
            .create()

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val kw = s?.toString()?.trim()?.lowercase().orEmpty()
                filtered.clear()
                if (kw.isEmpty()) filtered.addAll(allModels)
                else filtered.addAll(allModels.filter { it.lowercase().contains(kw) })
                adapter.notifyDataSetChanged()
            }
        })
        listView.setOnItemClickListener { _, _, pos, _ ->
            if (pos in filtered.indices) {
                etModel.setText(filtered[pos])
                dlg.dismiss()
            }
        }
        dlg.show()
    }
}
