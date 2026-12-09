package com.aichat.local.ui

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.LocalEmbeddingManager
import com.aichat.local.ai.LocalRerankManager
import com.aichat.local.ai.ModelFetcher
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ModelEntry
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.model.TtsProtocol
import com.aichat.local.voice.VoskModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 4 步初次启动引导向导：
 * 1. LLM 对话模型（默认 DeepSeek / deepseek-flash）
 * 2. 语音识别 (ASR) 模型（默认下载离线中文语音模型，也可切换在线 ASR）
 * 3. TTS 语音合成渠道（默认系统 TTS）
 * 4. 向量模型（默认本机离线 BGE ONNX）+ Rerank 开关（支持本机离线 ONNX 或在线）
 * 未配置点击「下一步 / 跳过」时弹出明确的风险提示（「返回配置」 / 「我已明白，下一步」）。
 */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private var step = 1 // 1=LLM, 2=ASR, 3=TTS, 4=Embedding+Rerank

    private lateinit var tvStepBadge: TextView
    private lateinit var tvStepTitle: TextView
    private lateinit var tvStepSub: TextView
    private lateinit var stepLlm: View
    private lateinit var stepAsr: View
    private lateinit var stepTts: View
    private lateinit var stepEmb: View
    private lateinit var btnNext: TextView

    // Step 1: LLM
    private var llmPreset: ProviderConfig = ProviderConfig.llmPresets().first()
    private lateinit var tvLlmPreset: TextView
    private lateinit var etLlmUrl: EditText
    private lateinit var etLlmKey: EditText
    private lateinit var etLlmModel: EditText

    // Step 2: ASR
    private var asrIsLocal = true
    private var asrPreset: ProviderConfig = ProviderConfig.asrPresets().first()
    private lateinit var tvAsrPreset: TextView
    private lateinit var boxObLocalAsr: View
    private lateinit var boxObRemoteAsr: View
    private lateinit var tvObAsrStatus: TextView
    private lateinit var pbObAsr: ProgressBar
    private lateinit var btnObDownloadAsr: TextView
    private lateinit var etAsrUrl: EditText
    private lateinit var etAsrKey: EditText
    private lateinit var etAsrModel: EditText

    // Step 3: TTS
    private var ttsPreset: ProviderConfig = ProviderConfig.ttsPresets().first()
    private lateinit var tvTtsPreset: TextView
    private lateinit var tvSysTtsHint: View
    private lateinit var boxTtsRemote: View
    private lateinit var etTtsUrl: EditText
    private lateinit var etTtsKey: EditText
    private lateinit var etTtsModel: EditText
    private lateinit var etTtsVoice: EditText

    // Step 4: Embedding + Rerank
    private var embPreset: ProviderConfig = ProviderConfig.embeddingPresets().first()
    private lateinit var tvEmbPreset: TextView
    private lateinit var boxObLocalEmb: View
    private lateinit var boxObRemoteEmb: View
    private lateinit var tvObLocalEmbStatus: TextView
    private lateinit var pbObLocalEmb: ProgressBar
    private lateinit var btnObDownloadEmb: TextView
    private lateinit var etEmbUrl: EditText
    private lateinit var etEmbKey: EditText
    private lateinit var etEmbModel: EditText

    private var rerankPreset: ProviderConfig = ProviderConfig.rerankPresets().first()
    private lateinit var swObRerank: SwitchCompat
    private lateinit var boxObRerank: View
    private lateinit var tvRerankPreset: TextView
    private lateinit var boxObLocalRerank: View
    private lateinit var boxObRemoteRerank: View
    private lateinit var tvObLocalRerankStatus: TextView
    private lateinit var pbObLocalRerank: ProgressBar
    private lateinit var btnObDownloadRerank: TextView
    private lateinit var etRerankUrl: EditText
    private lateinit var etRerankKey: EditText
    private lateinit var etRerankModel: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)
        db = AppDatabase.get(this)

        val d = resources.displayMetrics.density
        findViewById<ImageView>(R.id.ivAppIcon).apply {
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 14 * d)
                }
            }
        }

        tvStepBadge = findViewById(R.id.tvStepBadge)
        tvStepTitle = findViewById(R.id.tvStepTitle)
        tvStepSub = findViewById(R.id.tvStepSub)
        stepLlm = findViewById(R.id.stepLlm)
        stepAsr = findViewById(R.id.stepAsr)
        stepTts = findViewById(R.id.stepTts)
        stepEmb = findViewById(R.id.stepEmb)
        btnNext = findViewById(R.id.btnNextStep)

        tvStepBadge.setTextColor(ThemeManager.accent())
        ThemeManager.applyPrimaryButton(btnNext, 10f)

        // Step 1: LLM
        tvLlmPreset = findViewById(R.id.tvLlmPreset)
        etLlmUrl = findViewById(R.id.etLlmUrl)
        etLlmKey = findViewById(R.id.etLlmKey)
        etLlmModel = findViewById(R.id.etLlmModel)
        applyLlmPreset(llmPreset)
        tvLlmPreset.setOnClickListener { pickLlmPreset() }
        findViewById<TextView>(R.id.btnObFetchLlm).apply {
            setTextColor(ThemeManager.accent())
            setOnClickListener { fetchLlmModels() }
        }

        // Step 2: ASR
        tvAsrPreset = findViewById(R.id.tvAsrPreset)
        boxObLocalAsr = findViewById(R.id.boxObLocalAsr)
        boxObRemoteAsr = findViewById(R.id.boxObRemoteAsr)
        tvObAsrStatus = findViewById(R.id.tvObAsrStatus)
        pbObAsr = findViewById(R.id.pbObAsr)
        btnObDownloadAsr = findViewById(R.id.btnObDownloadAsr)
        etAsrUrl = findViewById(R.id.etAsrUrl)
        etAsrKey = findViewById(R.id.etAsrKey)
        etAsrModel = findViewById(R.id.etAsrModel)
        ThemeManager.applyPrimaryButton(btnObDownloadAsr, 8f)
        applyAsrMode(local = true, preset = asrPreset)
        tvAsrPreset.setOnClickListener { pickAsrMode() }
        btnObDownloadAsr.setOnClickListener { downloadLocalAsr() }

        // Step 3: TTS
        tvTtsPreset = findViewById(R.id.tvTtsPreset)
        tvSysTtsHint = findViewById(R.id.tvSysTtsHint)
        boxTtsRemote = findViewById(R.id.boxTtsRemote)
        etTtsUrl = findViewById(R.id.etTtsUrl)
        etTtsKey = findViewById(R.id.etTtsKey)
        etTtsModel = findViewById(R.id.etTtsModel)
        etTtsVoice = findViewById(R.id.etTtsVoice)
        applyTtsPreset(ttsPreset)
        tvTtsPreset.setOnClickListener { pickTtsPreset() }

        // Step 4: Embedding + Rerank
        tvEmbPreset = findViewById(R.id.tvEmbPreset)
        boxObLocalEmb = findViewById(R.id.boxObLocalEmb)
        boxObRemoteEmb = findViewById(R.id.boxObRemoteEmb)
        tvObLocalEmbStatus = findViewById(R.id.tvObLocalEmbStatus)
        pbObLocalEmb = findViewById(R.id.pbObLocalEmb)
        btnObDownloadEmb = findViewById(R.id.btnObDownloadEmb)
        etEmbUrl = findViewById(R.id.etEmbUrl)
        etEmbKey = findViewById(R.id.etEmbKey)
        etEmbModel = findViewById(R.id.etEmbModel)
        ThemeManager.applyPrimaryButton(btnObDownloadEmb, 8f)
        applyEmbPreset(embPreset)
        tvEmbPreset.setOnClickListener { pickEmbPreset() }
        btnObDownloadEmb.setOnClickListener { downloadLocalEmbedding() }

        swObRerank = findViewById(R.id.swObRerank)
        boxObRerank = findViewById(R.id.boxObRerank)
        tvRerankPreset = findViewById(R.id.tvRerankPreset)
        boxObLocalRerank = findViewById(R.id.boxObLocalRerank)
        boxObRemoteRerank = findViewById(R.id.boxObRemoteRerank)
        tvObLocalRerankStatus = findViewById(R.id.tvObLocalRerankStatus)
        pbObLocalRerank = findViewById(R.id.pbObLocalRerank)
        btnObDownloadRerank = findViewById(R.id.btnObDownloadRerank)
        etRerankUrl = findViewById(R.id.etRerankUrl)
        etRerankKey = findViewById(R.id.etRerankKey)
        etRerankModel = findViewById(R.id.etRerankModel)
        ThemeManager.applyPrimaryButton(btnObDownloadRerank, 8f)
        swObRerank.isChecked = true
        boxObRerank.visibility = View.VISIBLE
        applyRerankPreset(rerankPreset)
        swObRerank.setOnCheckedChangeListener { _, checked ->
            boxObRerank.visibility = if (checked) View.VISIBLE else View.GONE
        }
        tvRerankPreset.setOnClickListener { pickRerankPreset() }
        btnObDownloadRerank.setOnClickListener { downloadLocalRerank() }

        // 底部三按钮：左下「稍后配置」、中间「跳过」、右下「下一步 / 完成」
        findViewById<View>(R.id.btnSkipLater).setOnClickListener {
            Prefs.setOnboardingDone(true)
            finish()
        }
        findViewById<View>(R.id.btnSkipStep).setOnClickListener {
            confirmOrAdvance(isSkipAction = true)
        }
        btnNext.setOnClickListener {
            if (isCurrentStepValid()) {
                saveCurrentStep()
                advance()
            } else {
                confirmOrAdvance(isSkipAction = false)
            }
        }

        showStep(1)
    }

    private fun showStep(s: Int) {
        step = s
        tvStepBadge.text = "步骤 $step / 4"
        stepLlm.visibility = if (step == 1) View.VISIBLE else View.GONE
        stepAsr.visibility = if (step == 2) View.VISIBLE else View.GONE
        stepTts.visibility = if (step == 3) View.VISIBLE else View.GONE
        stepEmb.visibility = if (step == 4) View.VISIBLE else View.GONE
        when (step) {
            1 -> {
                tvStepTitle.text = "配置对话模型 (LLM)"
                tvStepSub.text = "默认推荐 DeepSeek，也可点击渠道栏切换其他模型"
                btnNext.text = "下一步"
            }
            2 -> {
                tvStepTitle.text = "配置语音识别 (ASR)"
                tvStepSub.text = "用于聊天按住说话转文字与实时语音通话"
                btnNext.text = "下一步"
                refreshLocalAsrStatus()
            }
            3 -> {
                tvStepTitle.text = "选择语音合成 (TTS)"
                tvStepSub.text = "默认已选「系统 TTS」，免费离线可用"
                btnNext.text = "下一步"
            }
            else -> {
                tvStepTitle.text = "向量模型与重排序"
                tvStepSub.text = "为长期记忆配置语义检索（可选开启本机/在线 Rerank）"
                btnNext.text = "完成"
                refreshLocalEmbStatus()
                refreshLocalRerankStatus()
            }
        }
    }

    private fun advance() {
        if (step < 4) {
            showStep(step + 1)
        } else {
            Prefs.setOnboardingDone(true)
            Toast.makeText(this, "初始化完成，欢迎使用星语 ✨", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun confirmOrAdvance(isSkipAction: Boolean) {
        if (!isSkipAction && isCurrentStepValid()) {
            saveCurrentStep()
            advance()
            return
        }
        val (title, msg) = when (step) {
            1 -> "未配置对话模型" to "当前未配置对话模型 (LLM)，对话功能将不可用。确定继续吗？"
            2 -> "未配置语音输入模型" to "当前未配置语音输入模型，语音输入和语音通话功能将不可用。确定继续吗？"
            3 -> "未配置语音合成模型" to "当前未完成在线 TTS 配置，将保持使用默认系统 TTS。确定继续吗？"
            else -> if (swObRerank.isChecked && !isRerankValid()) {
                "未配置重排序模型" to "已开启 Rerank 但尚未配置或下载模型，重排序将暂不生效；如未配置向量模型，长期记忆也将不可用。确定继续吗？"
            } else {
                "未配置向量模型" to "当前未配置向量模型，长期记忆功能将不可用。确定继续吗？"
            }
        }
        val posLabel = if (step < 4) "我已明白，下一步" else "我已明白，完成"
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setNegativeButton("返回配置", null)
            .setPositiveButton(posLabel) { _, _ ->
                if (step == 4) saveStep4PartialIfAny()
                advance()
            }
            .show()
    }

    private fun saveStep4PartialIfAny() {
        val embOk = if (embPreset.presetKey == "local_emb") {
            LocalEmbeddingManager.isInstalled(this)
        } else {
            etEmbUrl.text.toString().trim().startsWith("http") &&
                etEmbModel.text.toString().trim().isNotEmpty() &&
                (embPreset.presetKey == "ollama_emb" || etEmbKey.text.toString().trim().isNotEmpty())
        }
        if (embOk) {
            val embCfg = if (embPreset.presetKey == "local_emb") {
                embPreset.copy(id = ProviderConfig.newId(), isDefault = true)
            } else {
                embPreset.copy(
                    id = ProviderConfig.newId(),
                    baseUrl = etEmbUrl.text.toString().trim(),
                    apiKey = etEmbKey.text.toString().trim(),
                    model = etEmbModel.text.toString().trim(),
                    isDefault = true
                )
            }
            db.upsertProvider(embCfg)
        }
        Prefs.setRerankEnabled(swObRerank.isChecked)
        if (swObRerank.isChecked && isRerankValid()) {
            val rrCfg = if (rerankPreset.presetKey == "local_rerank") {
                rerankPreset.copy(id = ProviderConfig.newId(), isDefault = true)
            } else {
                rerankPreset.copy(
                    id = ProviderConfig.newId(),
                    baseUrl = etRerankUrl.text.toString().trim(),
                    apiKey = etRerankKey.text.toString().trim(),
                    model = etRerankModel.text.toString().trim(),
                    isDefault = true
                )
            }
            db.upsertProvider(rrCfg)
        }
    }

    private fun isRerankValid(): Boolean {
        if (!swObRerank.isChecked) return true
        return if (rerankPreset.presetKey == "local_rerank") {
            LocalRerankManager.isInstalled(this)
        } else {
            etRerankUrl.text.toString().trim().startsWith("http") &&
                etRerankKey.text.toString().trim().isNotEmpty() &&
                etRerankModel.text.toString().trim().isNotEmpty()
        }
    }

    private fun isCurrentStepValid(): Boolean = when (step) {
        1 -> {
            val url = etLlmUrl.text.toString().trim()
            val model = etLlmModel.text.toString().trim()
            val key = etLlmKey.text.toString().trim()
            val needKey = llmPreset.presetKey != "ollama" && !url.contains("127.0.0.1") && !url.contains("192.168.")
            url.startsWith("http") && model.isNotEmpty() && (!needKey || key.isNotEmpty())
        }
        2 -> {
            if (asrIsLocal) VoskModelManager.isInstalled(this)
            else etAsrUrl.text.toString().trim().startsWith("http") &&
                etAsrKey.text.toString().trim().isNotEmpty() &&
                etAsrModel.text.toString().trim().isNotEmpty()
        }
        3 -> {
            if (ttsPreset.protocol == TtsProtocol.SYSTEM_TTS) true
            else etTtsUrl.text.toString().trim().startsWith("http") &&
                etTtsKey.text.toString().trim().isNotEmpty() &&
                etTtsModel.text.toString().trim().isNotEmpty()
        }
        else -> {
            val embOk = if (embPreset.presetKey == "local_emb") {
                LocalEmbeddingManager.isInstalled(this)
            } else {
                etEmbUrl.text.toString().trim().startsWith("http") &&
                    etEmbModel.text.toString().trim().isNotEmpty() &&
                    (embPreset.presetKey == "ollama_emb" || etEmbKey.text.toString().trim().isNotEmpty())
            }
            embOk && isRerankValid()
        }
    }

    private fun saveCurrentStep() {
        when (step) {
            1 -> {
                val modelId = etLlmModel.text.toString().trim()
                val autoVision = llmPreset.supportVision || ModelFetcher.inferVisionByModelId(modelId)
                db.upsertProvider(
                    llmPreset.copy(
                        id = ProviderConfig.newId(),
                        baseUrl = etLlmUrl.text.toString().trim(),
                        apiKey = etLlmKey.text.toString().trim(),
                        model = modelId,
                        supportVision = autoVision,
                        modelsJson = ProviderConfig.encodeModels(listOf(ModelEntry(id = modelId, supportVision = autoVision))),
                        isDefault = true
                    )
                )
            }
            2 -> {
                if (asrIsLocal) {
                    Prefs.setAsrMode(0)
                } else {
                    Prefs.setAsrMode(1)
                    db.upsertProvider(
                        asrPreset.copy(
                            id = ProviderConfig.newId(),
                            baseUrl = etAsrUrl.text.toString().trim(),
                            apiKey = etAsrKey.text.toString().trim(),
                            model = etAsrModel.text.toString().trim(),
                            isDefault = true
                        )
                    )
                }
            }
            3 -> {
                val cfg = if (ttsPreset.protocol == TtsProtocol.SYSTEM_TTS) {
                    ttsPreset.copy(
                        id = db.getProviders(ProviderKind.TTS).firstOrNull { it.protocol == TtsProtocol.SYSTEM_TTS }?.id ?: ProviderConfig.newId(),
                        isDefault = true
                    )
                } else {
                    ttsPreset.copy(
                        id = ProviderConfig.newId(),
                        baseUrl = etTtsUrl.text.toString().trim(),
                        apiKey = etTtsKey.text.toString().trim(),
                        model = etTtsModel.text.toString().trim(),
                        defaultVoice = etTtsVoice.text.toString().trim(),
                        isDefault = true
                    )
                }
                db.upsertProvider(cfg)
            }
            4 -> {
                val embCfg = if (embPreset.presetKey == "local_emb") {
                    embPreset.copy(id = ProviderConfig.newId(), isDefault = true)
                } else {
                    embPreset.copy(
                        id = ProviderConfig.newId(),
                        baseUrl = etEmbUrl.text.toString().trim(),
                        apiKey = etEmbKey.text.toString().trim(),
                        model = etEmbModel.text.toString().trim(),
                        isDefault = true
                    )
                }
                db.upsertProvider(embCfg)
                Prefs.setRerankEnabled(swObRerank.isChecked)
                if (swObRerank.isChecked) {
                    val rrCfg = if (rerankPreset.presetKey == "local_rerank") {
                        rerankPreset.copy(id = ProviderConfig.newId(), isDefault = true)
                    } else {
                        rerankPreset.copy(
                            id = ProviderConfig.newId(),
                            baseUrl = etRerankUrl.text.toString().trim(),
                            apiKey = etRerankKey.text.toString().trim(),
                            model = etRerankModel.text.toString().trim(),
                            isDefault = true
                        )
                    }
                    db.upsertProvider(rrCfg)
                }
            }
        }
    }

    // ---------- Step 1 helpers ----------
    private fun applyLlmPreset(p: ProviderConfig) {
        llmPreset = p
        tvLlmPreset.text = p.name
        etLlmUrl.setText(p.baseUrl)
        etLlmModel.setText(p.model)
    }

    private fun pickLlmPreset() {
        val list = ProviderConfig.llmPresets()
        AlertDialog.Builder(this)
            .setTitle("选择对话模型渠道")
            .setItems(list.map { it.name }.toTypedArray()) { _, w -> applyLlmPreset(list[w]) }
            .show()
    }

    private fun fetchLlmModels() {
        val url = etLlmUrl.text.toString().trim()
        val key = etLlmKey.text.toString().trim()
        if (url.isBlank()) { etLlmUrl.error = "请先填写 API 地址"; return }
        Toast.makeText(this, "正在获取模型列表...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { ModelFetcher.fetchModels(url, key) }
            res.onSuccess { models ->
                AlertDialog.Builder(this@OnboardingActivity)
                    .setTitle("选择模型")
                    .setItems(models.toTypedArray()) { _, w -> etLlmModel.setText(models[w]) }
                    .show()
            }.onFailure { err ->
                Toast.makeText(this@OnboardingActivity, err.message ?: "获取失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ---------- Step 2 helpers (ASR) ----------
    private fun applyAsrMode(local: Boolean, preset: ProviderConfig) {
        asrIsLocal = local
        asrPreset = preset
        tvAsrPreset.text = if (local) "本机离线语音模型（推荐）" else preset.name
        boxObLocalAsr.visibility = if (local) View.VISIBLE else View.GONE
        boxObRemoteAsr.visibility = if (local) View.GONE else View.VISIBLE
        if (local) {
            refreshLocalAsrStatus()
        } else {
            etAsrUrl.setText(preset.baseUrl)
            etAsrModel.setText(preset.model)
        }
    }

    private fun pickAsrMode() {
        val remotes = ProviderConfig.asrPresets()
        val labels = mutableListOf("本机离线语音模型（免费离线，约 42MB）")
        remotes.forEach { labels.add(it.name) }
        AlertDialog.Builder(this)
            .setTitle("选择语音识别方式")
            .setItems(labels.toTypedArray()) { _, w ->
                if (w == 0) applyAsrMode(true, asrPreset)
                else applyAsrMode(false, remotes[w - 1])
            }
            .show()
    }

    private fun refreshLocalAsrStatus() {
        val ok = VoskModelManager.isInstalled(this)
        tvObAsrStatus.text = if (ok) {
            "状态：已安装（${VoskModelManager.installedSizeMb(this)}），离线可用"
        } else {
            "状态：未安装（约 42MB，国内多节点加速下载，装后无需流量）"
        }
        btnObDownloadAsr.text = if (ok) "✓ 已安装离线语音模型" else "下载离线中文语音模型"
    }

    private fun downloadLocalAsr() {
        btnObDownloadAsr.isEnabled = false
        pbObAsr.visibility = View.VISIBLE
        pbObAsr.progress = 2
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                VoskModelManager.downloadAndInstall(this@OnboardingActivity) { pct, msg ->
                    runOnUiThread { pbObAsr.progress = pct; tvObAsrStatus.text = msg }
                }
            }
            btnObDownloadAsr.isEnabled = true
            pbObAsr.visibility = View.GONE
            if (res.isSuccess) {
                refreshLocalAsrStatus()
                Toast.makeText(this@OnboardingActivity, "离线语音模型安装成功", Toast.LENGTH_SHORT).show()
            } else {
                tvObAsrStatus.text = "下载失败：${res.exceptionOrNull()?.message}"
            }
        }
    }

    // ---------- Step 3 helpers (TTS) ----------
    private fun applyTtsPreset(p: ProviderConfig) {
        ttsPreset = p
        tvTtsPreset.text = p.name
        val isSys = p.protocol == TtsProtocol.SYSTEM_TTS
        tvSysTtsHint.visibility = if (isSys) View.VISIBLE else View.GONE
        boxTtsRemote.visibility = if (isSys) View.GONE else View.VISIBLE
        if (!isSys) {
            etTtsUrl.setText(p.baseUrl)
            etTtsModel.setText(p.model)
            etTtsVoice.setText(p.defaultVoice)
        }
    }

    private fun pickTtsPreset() {
        val list = ProviderConfig.ttsPresets()
        AlertDialog.Builder(this)
            .setTitle("选择语音合成渠道")
            .setItems(list.map { it.name }.toTypedArray()) { _, w -> applyTtsPreset(list[w]) }
            .show()
    }

    // ---------- Step 4 helpers (Embedding + Rerank) ----------
    private fun applyEmbPreset(p: ProviderConfig) {
        embPreset = p
        tvEmbPreset.text = p.name
        val isLocal = p.presetKey == "local_emb"
        boxObLocalEmb.visibility = if (isLocal) View.VISIBLE else View.GONE
        boxObRemoteEmb.visibility = if (isLocal) View.GONE else View.VISIBLE
        if (isLocal) refreshLocalEmbStatus()
        else {
            etEmbUrl.setText(p.baseUrl)
            etEmbModel.setText(p.model)
        }
    }

    private fun pickEmbPreset() {
        val list = ProviderConfig.embeddingPresets()
        AlertDialog.Builder(this)
            .setTitle("选择向量模型渠道")
            .setItems(list.map { it.name }.toTypedArray()) { _, w -> applyEmbPreset(list[w]) }
            .show()
    }

    private fun refreshLocalEmbStatus() {
        val ok = LocalEmbeddingManager.isInstalled(this)
        tvObLocalEmbStatus.text = if (ok) {
            "状态：已安装（${LocalEmbeddingManager.installedSizeMb(this)}），ONNX 端侧深度语义向量已就绪"
        } else {
            "BGE 中文量化版（~24MB），国内镜像下载后永久离线运行"
        }
        btnObDownloadEmb.text = if (ok) "✓ 已安装 BGE 中文离线向量模型" else "下载 BGE 中文离线向量模型 (~24MB)"
    }

    private fun downloadLocalEmbedding() {
        btnObDownloadEmb.isEnabled = false
        pbObLocalEmb.visibility = View.VISIBLE
        pbObLocalEmb.progress = 5
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                LocalEmbeddingManager.downloadAndInstall(this@OnboardingActivity) { pct, msg ->
                    runOnUiThread { pbObLocalEmb.progress = pct; tvObLocalEmbStatus.text = msg }
                }
            }
            btnObDownloadEmb.isEnabled = true
            pbObLocalEmb.visibility = View.GONE
            if (res.isSuccess) {
                refreshLocalEmbStatus()
                Toast.makeText(this@OnboardingActivity, "BGE 中文离线向量模型已就绪", Toast.LENGTH_SHORT).show()
            } else {
                tvObLocalEmbStatus.text = "下载失败：${res.exceptionOrNull()?.message}"
            }
        }
    }

    private fun applyRerankPreset(p: ProviderConfig) {
        rerankPreset = p
        tvRerankPreset.text = p.name
        val isLocal = p.presetKey == "local_rerank"
        boxObLocalRerank.visibility = if (isLocal) View.VISIBLE else View.GONE
        boxObRemoteRerank.visibility = if (isLocal) View.GONE else View.VISIBLE
        if (isLocal) refreshLocalRerankStatus()
        else {
            etRerankUrl.setText(p.baseUrl)
            etRerankModel.setText(p.model)
        }
    }

    private fun pickRerankPreset() {
        val list = ProviderConfig.rerankPresets()
        AlertDialog.Builder(this)
            .setTitle("选择 Rerank 重排序渠道")
            .setItems(list.map { it.name }.toTypedArray()) { _, w -> applyRerankPreset(list[w]) }
            .show()
    }

    private fun refreshLocalRerankStatus() {
        val ok = LocalRerankManager.isInstalled(this)
        tvObLocalRerankStatus.text = if (ok) {
            "状态：已安装（${LocalRerankManager.installedSizeMb(this)}），ONNX 离线重排序已就绪"
        } else {
            "轻量量化 Cross-Encoder（~23MB），国内镜像下载后离线运行"
        }
        btnObDownloadRerank.text = if (ok) "✓ 已安装离线 Rerank 模型" else "下载本机离线 Rerank 模型 (~23MB)"
    }

    private fun downloadLocalRerank() {
        btnObDownloadRerank.isEnabled = false
        pbObLocalRerank.visibility = View.VISIBLE
        pbObLocalRerank.progress = 5
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                LocalRerankManager.downloadAndInstall(this@OnboardingActivity) { pct, msg ->
                    runOnUiThread { pbObLocalRerank.progress = pct; tvObLocalRerankStatus.text = msg }
                }
            }
            btnObDownloadRerank.isEnabled = true
            pbObLocalRerank.visibility = View.GONE
            if (res.isSuccess) {
                refreshLocalRerankStatus()
                Toast.makeText(this@OnboardingActivity, "离线 Rerank 模型已就绪", Toast.LENGTH_SHORT).show()
            } else {
                tvObLocalRerankStatus.text = "下载失败：${res.exceptionOrNull()?.message}"
            }
        }
    }
}
