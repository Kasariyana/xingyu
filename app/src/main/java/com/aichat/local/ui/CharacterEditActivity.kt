package com.aichat.local.ui

import android.net.Uri
import android.os.Bundle
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.TavernCardCodec
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.model.ProviderKind
import com.aichat.local.util.AvatarHelper
import java.io.File

class CharacterEditActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private var editing: Character? = null
    private var avatarPath: String? = null
    private var selectedLlmId: String = ""
    private var selectedTtsId: String = ""
    private var splitBubbles: Int = 0
    private var splitRule: String = ""
    private var streamSegment: Int = 0

    private lateinit var ivAvatar: ImageView
    private lateinit var etName: EditText
    private lateinit var etGreeting: EditText
    private lateinit var etAppearance: EditText
    private lateinit var etSystemPrompt: EditText
    private lateinit var etReplyRules: EditText
    private lateinit var etExampleDialogue: EditText
    private lateinit var etWorldInfo: EditText
    private lateinit var etUserRelation: EditText
    private lateinit var tvLlmProvider: TextView
    private lateinit var etContextTurns: EditText
    private lateinit var swMemoryEnabled: SwitchCompat
    private lateinit var etMemoryInject: EditText
    private lateinit var tvSplitMode: TextView
    private lateinit var tvSplitRule: TextView
    private lateinit var tvStreamSeg: TextView
    private lateinit var tvTtsProvider: TextView
    private lateinit var etTtsVoice: EditText
    private lateinit var swMimoAutoStyle: SwitchCompat

    private val launchCreator = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK && res.data != null) {
            val d = res.data!!
            d.getStringExtra("name")?.takeIf { it.isNotBlank() }?.let { etName.setText(it) }
            d.getStringExtra("appearance")?.takeIf { it.isNotBlank() }?.let { etAppearance.setText(it) }
            d.getStringExtra("systemPrompt")?.takeIf { it.isNotBlank() }?.let { etSystemPrompt.setText(it) }
            d.getStringExtra("replyRules")?.takeIf { it.isNotBlank() }?.let { etReplyRules.setText(it) }
            d.getStringExtra("worldInfo")?.takeIf { it.isNotBlank() }?.let { etWorldInfo.setText(it) }
            d.getStringExtra("userRelation")?.takeIf { it.isNotBlank() }?.let { etUserRelation.setText(it) }
            d.getStringExtra("greeting")?.takeIf { it.isNotBlank() }?.let { etGreeting.setText(it) }
            d.getStringExtra("exampleDialogue")?.takeIf { it.isNotBlank() }?.let { etExampleDialogue.setText(it) }
            AvatarHelper.load(ivAvatar, editing?.id ?: "new", etName.text.toString().ifBlank { "角" }, avatarPath, 8)
        }
    }

    private val importTavern = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@registerForActivityResult
            TavernCardCodec.importFromBytes(this, bytes).onSuccess { c ->
                etName.setText(c.name)
                etAppearance.setText(c.appearance)
                etSystemPrompt.setText(c.systemPrompt)
                etReplyRules.setText(c.replyRules)
                etExampleDialogue.setText(c.exampleDialogue)
                etWorldInfo.setText(c.worldInfo)
                etGreeting.setText(c.greeting)
                etUserRelation.setText(c.userRelation)
                if (!c.avatarPath.isNullOrBlank()) avatarPath = c.avatarPath
                etContextTurns.setText(c.contextTurns.toString())
                swMemoryEnabled.isChecked = c.memoryEnabled
                etMemoryInject.setText(c.memoryInjectCount.toString())
                splitBubbles = c.splitBubbles
                splitRule = c.splitRule
                streamSegment = c.streamSegment
                etTtsVoice.setText(c.ttsVoice)
                swMimoAutoStyle.isChecked = com.aichat.local.voice.TtsRouter.isMimoAutoStyleEnabled(c)
                AvatarHelper.load(ivAvatar, editing?.id ?: "new", c.name, avatarPath, 8)
                refreshProviderLabels()
                Toast.makeText(this, "已导入酒馆角色卡「${c.name}」", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(this, err.message ?: "导入失败", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "读取文件失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val cropAvatar = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            val out = res.data?.getStringExtra(ImageEditActivity.EXTRA_OUT_PATH)
            if (!out.isNullOrBlank()) {
                avatarPath = out
                AvatarHelper.load(ivAvatar, editing?.id ?: "new", etName.text.toString().ifBlank { "角" }, avatarPath, 8)
            }
        }
    }

    private val pickAvatar = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        cropAvatar.launch(
            android.content.Intent(this, ImageEditActivity::class.java)
                .putExtra(ImageEditActivity.EXTRA_URI, uri.toString())
                .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_AVATAR)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_character_edit)
        db = AppDatabase.get(this)

        ivAvatar = findViewById(R.id.ivAvatar)
        etName = findViewById(R.id.etName)
        etGreeting = findViewById(R.id.etGreeting)
        etAppearance = findViewById(R.id.etAppearance)
        etSystemPrompt = findViewById(R.id.etSystemPrompt)
        etReplyRules = findViewById(R.id.etReplyRules)
        etExampleDialogue = findViewById(R.id.etExampleDialogue)
        etWorldInfo = findViewById(R.id.etWorldInfo)
        etUserRelation = findViewById(R.id.etUserRelation)
        tvLlmProvider = findViewById(R.id.tvLlmProvider)
        etContextTurns = findViewById(R.id.etContextTurns)
        swMemoryEnabled = findViewById(R.id.swMemoryEnabled)
        etMemoryInject = findViewById(R.id.etMemoryInject)
        tvSplitMode = findViewById(R.id.tvSplitMode)
        tvSplitRule = findViewById(R.id.tvSplitRule)
        tvStreamSeg = findViewById(R.id.tvStreamSeg)
        tvTtsProvider = findViewById(R.id.tvTtsProvider)
        etTtsVoice = findViewById(R.id.etTtsVoice)
        swMimoAutoStyle = findViewById(R.id.swMimoAutoStyle)
        swMimoAutoStyle.isChecked = true
        findViewById<android.view.View>(R.id.rowMimoAutoStyle).setOnClickListener { swMimoAutoStyle.toggle() }

        val charId = intent.getStringExtra("characterId")
        editing = charId?.let { db.getCharacter(it) }

        findViewById<TextView>(R.id.tvTitle).text = if (editing == null) "新建角色卡" else "编辑角色卡"
        findViewById<android.view.View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<android.view.View>(R.id.btnSave).setOnClickListener { save() }
        findViewById<android.view.View>(R.id.btnAiCreator).setOnClickListener {
            launchCreator.launch(android.content.Intent(this, CharacterCreatorActivity::class.java))
        }
        findViewById<android.view.View>(R.id.btnImportTavern).setOnClickListener {
            importTavern.launch(arrayOf("image/png", "application/json", "*/*"))
        }
        findViewById<android.view.View>(R.id.rowAvatar).setOnClickListener { pickAvatar.launch("image/*") }
        findViewById<android.view.View>(R.id.rowLlmProvider).setOnClickListener { pickProvider(ProviderKind.LLM) }
        findViewById<android.view.View>(R.id.rowTtsProvider).setOnClickListener { pickProvider(ProviderKind.TTS) }
        findViewById<android.view.View>(R.id.btnPickVoice).setOnClickListener { pickCommonVoice() }
        findViewById<android.view.View>(R.id.rowSplitMode).setOnClickListener { pickTriState("长回复分段发送", splitBubbles) { splitBubbles = it; refreshProviderLabels() } }
        findViewById<android.view.View>(R.id.rowSplitRule).setOnClickListener { pickSplitRule() }
        findViewById<android.view.View>(R.id.rowStreamSeg).setOnClickListener { pickTriState("流式分段输出", streamSegment) { streamSegment = it; refreshProviderLabels() } }

        editing?.let { ch ->
            avatarPath = ch.avatarPath
            selectedLlmId = ch.llmProviderId
            selectedTtsId = ch.ttsProviderId
            splitBubbles = ch.splitBubbles
            splitRule = ch.splitRule
            streamSegment = ch.streamSegment
            etName.setText(ch.name)
            etGreeting.setText(ch.greeting)
            etAppearance.setText(ch.appearance)
            etSystemPrompt.setText(ch.systemPrompt)
            etReplyRules.setText(ch.replyRules)
            etExampleDialogue.setText(ch.exampleDialogue)
            etWorldInfo.setText(ch.worldInfo)
            etUserRelation.setText(ch.userRelation)
            etContextTurns.setText(ch.contextTurns.toString())
            swMemoryEnabled.isChecked = ch.memoryEnabled
            etMemoryInject.setText(ch.memoryInjectCount.toString())
            etTtsVoice.setText(ch.ttsVoice)
            swMimoAutoStyle.isChecked = com.aichat.local.voice.TtsRouter.isMimoAutoStyleEnabled(ch)
        }

        AvatarHelper.load(ivAvatar, editing?.id ?: "new", editing?.name ?: "角", avatarPath, 8)
        refreshProviderLabels()
    }

    private fun refreshProviderLabels() {
        tvLlmProvider.text = db.formatProviderSpec(selectedLlmId, "跟随全局默认")
        tvTtsProvider.text = if (selectedTtsId.isBlank()) {
            "跟随全局默认"
        } else {
            db.getProvider(selectedTtsId)?.name ?: "跟随全局默认"
        }
        tvSplitMode.text = triLabel(splitBubbles)
        tvSplitRule.text = splitRuleLabel(splitRule, allowGlobal = true)
        tvStreamSeg.text = triLabel(streamSegment)
    }

    private fun triLabel(v: Int) = when (v) {
        1 -> "开启"
        2 -> "关闭"
        else -> "跟随全局"
    }

    private fun pickTriState(title: String, cur: Int, onPick: (Int) -> Unit) {
        val opts = arrayOf("跟随全局", "开启", "关闭")
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(opts, cur.coerceIn(0, 2)) { d, w ->
                onPick(w)
                d.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun pickSplitRule() {
        showMultiSplitRulePicker(this, splitRule, allowGlobal = true) { newRule ->
            splitRule = newRule
            refreshProviderLabels()
        }
    }

    companion object {
        fun parseSplitRules(raw: String): Pair<Set<String>, List<String>> {
            val s = raw.trim()
            if (s.isEmpty()) return emptySet<String>() to emptyList()
            val flags = linkedSetOf<String>()
            val customs = mutableListOf<String>()
            for (part in s.split(",")) {
                val p = part.trim()
                when {
                    p == "blank_line" || p == "newline" || p == "sentence" -> flags.add(p)
                    p.startsWith("custom_u:") -> {
                        val decoded = try {
                            java.net.URLDecoder.decode(p.removePrefix("custom_u:"), "UTF-8")
                        } catch (_: Exception) { "" }
                        if (decoded.isNotEmpty() && decoded !in customs) customs.add(decoded)
                    }
                    p.startsWith("custom:") -> {
                        val v = p.removePrefix("custom:")
                        if (v.isNotEmpty() && v !in customs) customs.add(v)
                    }
                    p.isNotEmpty() -> {
                        if (p !in customs) customs.add(p)
                    }
                }
            }
            return flags to customs
        }

        fun encodeSplitRules(flags: Set<String>, customDelims: List<String>): String {
            val out = mutableListOf<String>()
            if ("blank_line" in flags) out.add("blank_line")
            if ("newline" in flags) out.add("newline")
            if ("sentence" in flags) out.add("sentence")
            for (raw in customDelims) {
                val c = raw.trim()
                if (c.isNotEmpty()) {
                    val enc = try { java.net.URLEncoder.encode(c, "UTF-8") } catch (_: Exception) { c }
                    out.add("custom_u:$enc")
                }
            }
            return out.joinToString(",")
        }

        fun splitRuleLabel(rule: String, allowGlobal: Boolean): String {
            if (rule.isBlank()) return if (allowGlobal) "跟随全局" else "按句末标点"
            val (flags, customs) = parseSplitRules(rule)
            val labels = mutableListOf<String>()
            if ("blank_line" in flags) labels.add("空行")
            if ("newline" in flags) labels.add("换行")
            if ("sentence" in flags) labels.add("句末标点")
            if (customs.isNotEmpty()) {
                val preview = if (customs.size <= 2) customs.joinToString(" / ") else "${customs.take(2).joinToString(" / ")} 等${customs.size}项"
                labels.add("自定义($preview)")
            }
            return if (labels.isEmpty()) (if (allowGlobal) "跟随全局" else "按句末标点") else labels.joinToString(" + ")
        }

        fun showMultiSplitRulePicker(
            ctx: android.content.Context,
            currentRule: String,
            allowGlobal: Boolean,
            onSave: (String) -> Unit
        ) {
            val d = ctx.resources.displayMetrics.density
            val accent = ThemeManager.accent()
            val textPrimary = androidx.core.content.ContextCompat.getColor(ctx, R.color.wx_text_primary)
            val textSecondary = androidx.core.content.ContextCompat.getColor(ctx, R.color.wx_text_secondary)
            val softBg = android.graphics.Color.argb(24, android.graphics.Color.red(accent), android.graphics.Color.green(accent), android.graphics.Color.blue(accent))

            val (initFlags, initCustoms) = parseSplitRules(
                if (!allowGlobal && currentRule.isBlank()) "sentence" else currentRule
            )
            val customList = initCustoms.toMutableList()

            val sv = android.widget.ScrollView(ctx)
            val box = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
            }
            val cbBlank = android.widget.CheckBox(ctx).apply {
                text = "按空行分段（双换行）"
                setTextColor(textPrimary)
                isChecked = "blank_line" in initFlags
            }
            val cbNewline = android.widget.CheckBox(ctx).apply {
                text = "按换行分段（单换行）"
                setTextColor(textPrimary)
                isChecked = "newline" in initFlags
            }
            val cbSentence = android.widget.CheckBox(ctx).apply {
                text = "按句末标点分段（。！？）"
                setTextColor(textPrimary)
                isChecked = "sentence" in initFlags
            }
            val tvCustom = TextView(ctx).apply {
                text = "自定义分隔规则（可添加多个，与其他勾选叠加生效）"
                textSize = 12.5f
                setTextColor(textSecondary)
                setPadding(0, (10 * d).toInt(), 0, (6 * d).toInt())
            }

            val chipsContainer = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.VERTICAL
            }

            fun renderCustomChips() {
                chipsContainer.removeAllViews()
                customList.forEachIndexed { idx, delim ->
                    val row = android.widget.LinearLayout(ctx).apply {
                        orientation = android.widget.LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding((10 * d).toInt(), (7 * d).toInt(), (10 * d).toInt(), (7 * d).toInt())
                        background = android.graphics.drawable.GradientDrawable().apply {
                            cornerRadius = 10 * d
                            setColor(softBg)
                        }
                        layoutParams = android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = (6 * d).toInt() }
                    }
                    row.addView(TextView(ctx).apply {
                        text = delim
                        textSize = 13.5f
                        setTextColor(accent)
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    row.addView(TextView(ctx).apply {
                        text = "✕"
                        textSize = 14f
                        setTextColor(textSecondary)
                        setPadding((8 * d).toInt(), (2 * d).toInt(), (4 * d).toInt(), (2 * d).toInt())
                        setOnClickListener {
                            customList.removeAt(idx)
                            renderCustomChips()
                        }
                    })
                    chipsContainer.addView(row)
                }
            }
            renderCustomChips()

            val addRow = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (4 * d).toInt() }
            }
            val etCustom = EditText(ctx).apply {
                hint = "如：|||、---、///"
                isSingleLine = true
                textSize = 14f
                setTextColor(textPrimary)
                setHintTextColor(textSecondary)
                setBackgroundResource(R.drawable.bg_input_box)
                setPadding((12 * d).toInt(), (9 * d).toInt(), (12 * d).toInt(), (9 * d).toInt())
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val btnAddCustom = TextView(ctx).apply {
                text = "+ 添加"
                textSize = 13f
                setTextColor(android.graphics.Color.WHITE)
                setTypeface(null, android.graphics.Typeface.BOLD)
                gravity = android.view.Gravity.CENTER
                background = ThemeManager.pillDrawable(accent, 9f, d)
                setPadding((14 * d).toInt(), (9 * d).toInt(), (14 * d).toInt(), (9 * d).toInt())
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = (8 * d).toInt() }
                setOnClickListener {
                    val v = etCustom.text.toString().trim()
                    if (v.isNotEmpty()) {
                        if (v !in customList) customList.add(v)
                        etCustom.setText("")
                        renderCustomChips()
                    }
                }
            }
            addRow.addView(etCustom)
            addRow.addView(btnAddCustom)

            box.addView(cbBlank)
            box.addView(cbNewline)
            box.addView(cbSentence)
            box.addView(tvCustom)
            box.addView(chipsContainer)
            box.addView(addRow)
            sv.addView(box)

            ModernSheet.showCustomView(
                ctx = ctx,
                title = "分段规则（可多选）",
                contentView = sv,
                positiveText = "确定",
                negativeText = "取消",
                neutralText = if (allowGlobal) "跟随全局" else null,
                onNeutral = if (allowGlobal) ({ onSave("") }) else null
            ) {
                val chosen = linkedSetOf<String>()
                if (cbBlank.isChecked) chosen.add("blank_line")
                if (cbNewline.isChecked) chosen.add("newline")
                if (cbSentence.isChecked) chosen.add("sentence")
                val pending = etCustom.text.toString().trim()
                if (pending.isNotEmpty() && pending !in customList) customList.add(pending)
                val encoded = encodeSplitRules(chosen, customList)
                if (encoded.isEmpty() && !allowGlobal) {
                    onSave("sentence")
                } else {
                    onSave(encoded)
                }
            }
        }
    }

    private fun pickProvider(kind: String) {
        val labels = mutableListOf("跟随全局默认")
        val ids = mutableListOf("")
        if (kind == ProviderKind.LLM) {
            for ((spec, label) in db.listSelectableModels(ProviderKind.LLM)) {
                ids.add(spec)
                labels.add(label)
            }
        } else {
            for (p in db.getProviders(kind)) {
                labels.add("${p.name} (${p.model.ifBlank { p.presetKey }})")
                ids.add(p.id)
            }
        }
        val cur = if (kind == ProviderKind.LLM) selectedLlmId else selectedTtsId
        val checked = ids.indexOf(cur).coerceAtLeast(0)
        ModernSheet.showSingleChoice(
            this,
            if (kind == ProviderKind.LLM) "选择聊天模型 (供应商 · 模型)" else "选择 TTS 供应商",
            labels.toTypedArray(),
            checked
        ) { which ->
            if (kind == ProviderKind.LLM) selectedLlmId = ids[which] else selectedTtsId = ids[which]
            refreshProviderLabels()
        }
    }

    private fun pickCommonVoice() {
        val voices = arrayOf(
            "冰糖 (MiMo 2.5 清澈甜美女声 · 默认)",
            "茉莉 (MiMo 2.5 温柔知性女声)",
            "苏打 (MiMo 2.5 阳光活力男声)",
            "白桦 (MiMo 2.5 沉稳磁性男声)",
            "Mia (MiMo 2.5 青春英文女声)",
            "Chloe (MiMo 2.5 温暖英文女声)",
            "Milo (MiMo 2.5 友善英文男声)",
            "Dean (MiMo 2.5 低沉英文男声)",
            "mimo_default (MiMo 系统默认)",
            "alloy (OpenAI)",
            "nova (OpenAI)",
            "shimmer (OpenAI)",
            "echo (OpenAI)",
            "onyx (OpenAI)"
        )
        val rawValues = arrayOf(
            "冰糖", "茉莉", "苏打", "白桦", "Mia", "Chloe", "Milo", "Dean", "mimo_default",
            "alloy", "nova", "shimmer", "echo", "onyx"
        )
        val curIdx = rawValues.indexOf(etTtsVoice.text.toString().trim())
        ModernSheet.showSingleChoice(this, "选择常用音色", voices, curIdx) { which ->
            etTtsVoice.setText(rawValues[which])
        }
    }

    private fun save() {
        val name = etName.text.toString().trim()
        if (name.isEmpty()) {
            Toast.makeText(this, "请填写角色名称", Toast.LENGTH_SHORT).show()
            return
        }
        val turns = etContextTurns.text.toString().trim().toIntOrNull()?.coerceIn(1, 50) ?: 15
        val inject = etMemoryInject.text.toString().trim().toIntOrNull()?.coerceIn(0, 30) ?: 5
        val greeting = etGreeting.text.toString().trim()

        val isNew = editing == null
        val ch = (editing ?: Character(name = name)).copy(
            name = name,
            avatarPath = avatarPath,
            greeting = greeting,
            appearance = etAppearance.text.toString().trim(),
            systemPrompt = etSystemPrompt.text.toString().trim(),
            replyRules = etReplyRules.text.toString().trim(),
            exampleDialogue = etExampleDialogue.text.toString().trim(),
            worldInfo = etWorldInfo.text.toString().trim(),
            userRelation = etUserRelation.text.toString().trim(),
            llmProviderId = selectedLlmId,
            ttsProviderId = selectedTtsId,
            ttsVoice = etTtsVoice.text.toString().trim(),
            ttsStyle = if (swMimoAutoStyle.isChecked) "AUTO" else "OFF",
            splitBubbles = splitBubbles,
            splitRule = splitRule,
            streamSegment = streamSegment,
            contextTurns = turns,
            memoryEnabled = swMemoryEnabled.isChecked,
            memoryInjectCount = inject
        )
        db.upsertCharacter(ch)
        Toast.makeText(this, if (isNew) "角色卡已创建，可在通讯录发起聊天" else "角色卡已保存", Toast.LENGTH_SHORT).show()
        finish()
    }
}
