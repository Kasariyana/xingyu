package com.aichat.local.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderKind

class ReplySettingsActivity : AppCompatActivity() {

    private lateinit var tvSplitRule: TextView
    private lateinit var tvSplitDelay: TextView
    private lateinit var tvSplitLength: TextView
    private lateinit var tvCreatorModel: TextView
    private lateinit var tvDnd: TextView
    private lateinit var tvPadGuard: TextView
    private lateinit var tvScheduleModel: TextView
    private lateinit var tvProactiveModel: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reply_settings)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        val swSplit = findViewById<SwitchCompat>(R.id.swSplitBubbles)
        swSplit.isChecked = Prefs.splitParagraphBubbles()
        swSplit.setOnCheckedChangeListener { _, checked -> Prefs.setSplitParagraphBubbles(checked) }
        findViewById<View>(R.id.rowSplitBubbles).setOnClickListener { swSplit.toggle() }

        tvSplitRule = findViewById(R.id.tvSplitRule)
        findViewById<View>(R.id.rowSplitRule).setOnClickListener { pickGlobalSplitRule() }

        tvSplitDelay = findViewById(R.id.tvSplitDelay)
        findViewById<View>(R.id.rowSplitDelay).setOnClickListener { editSplitDelayDialog() }

        tvSplitLength = findViewById(R.id.tvSplitLength)
        findViewById<View>(R.id.rowSplitLength).setOnClickListener { editSplitLengthDialog() }

        val swStream = findViewById<SwitchCompat>(R.id.swStreamSeg)
        swStream.isChecked = Prefs.streamSegmentEnabled()
        swStream.setOnCheckedChangeListener { _, checked -> Prefs.setStreamSegmentEnabled(checked) }
        findViewById<View>(R.id.rowStreamSeg).setOnClickListener { swStream.toggle() }

        tvCreatorModel = findViewById(R.id.tvCreatorModel)
        findViewById<View>(R.id.rowCreatorModel).setOnClickListener { pickCreatorModel() }

        tvDnd = findViewById(R.id.tvDnd)
        tvPadGuard = findViewById(R.id.tvPadGuard)
        tvScheduleModel = findViewById(R.id.tvScheduleModel)
        tvProactiveModel = findViewById(R.id.tvProactiveModel)
        findViewById<View>(R.id.rowDnd).setOnClickListener { editDndDialog() }
        findViewById<View>(R.id.rowPadGuard).setOnClickListener { editPadGuardDialog() }
        findViewById<View>(R.id.rowScheduleModel).setOnClickListener { pickScheduleModel() }
        findViewById<View>(R.id.rowProactiveModel).setOnClickListener { pickProactiveModel() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        tvSplitRule.text = CharacterEditActivity.splitRuleLabel(Prefs.splitRule(), allowGlobal = false)
        tvSplitDelay.text = "${Prefs.splitDelayMs()}ms" + if (Prefs.splitDynamicDelay()) " · 拟真" else ""
        val minL = Prefs.splitMinLen()
        val maxL = Prefs.splitMaxLen()
        val noSplit = Prefs.splitNoSplitThreshold()
        tvSplitLength.text = buildString {
            append(if (minL > 0) "合并<${minL}字" else "不合并")
            append(" · ")
            append(if (maxL > 0) "拆分>${maxL}字" else "不限长")
            if (noSplit > 0) append(" · 折叠>${noSplit}字")
        }
        val db = AppDatabase.get(this)
        tvCreatorModel.text = db.formatProviderSpec(Prefs.creatorAssistantProviderId(), "跟随全局默认")
        tvDnd.text = if (Prefs.dndEnabled()) {
            String.format("%02d:00 - %02d:00", Prefs.dndStartHour(), Prefs.dndEndHour())
        } else "已关闭"
        tvPadGuard.text = String.format("半衰%.1fh · 步长≤%.2f", Prefs.padDecayHours(), Prefs.padMaxStep())
        tvScheduleModel.text = db.formatProviderSpec(Prefs.scheduleProviderId(), "跟随角色 LLM")
        tvProactiveModel.text = db.formatProviderSpec(Prefs.proactiveProviderId(), "跟随角色 LLM")
    }

    private fun editSplitDelayDialog() {
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }
        val tvVal = TextView(this).apply {
            text = "基础间隔：${Prefs.splitDelayMs()} 毫秒"
            textSize = 14f
        }
        val sb = SeekBar(this).apply {
            max = 30 // 0 ~ 3000ms, step 100ms
            progress = (Prefs.splitDelayMs() / 100).coerceIn(0, 30)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) {
                    tvVal.text = "基础间隔：${p * 100} 毫秒"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val swDyn = SwitchCompat(this).apply {
            text = "按字数叠加拟真打字延迟"
            isChecked = Prefs.splitDynamicDelay()
            setPadding(0, (12 * d).toInt(), 0, 0)
        }
        box.addView(tvVal); box.addView(sb); box.addView(swDyn)
        ModernSheet.showCustomView(this, "分段发送延迟", box, positiveText = "保存") {
            Prefs.setSplitDelayMs(sb.progress * 100)
            Prefs.setSplitDynamicDelay(swDyn.isChecked)
            refresh()
        }
    }

    private fun editSplitLengthDialog() {
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }
        val tvMin = TextView(this).apply {
            val v = Prefs.splitMinLen()
            text = if (v > 0) "最小分段字数保护（最高优先级）：每段不少于 $v 字" else "最小分段字数保护：关闭"
            textSize = 14f
        }
        val sbMin = SeekBar(this).apply {
            max = 60
            progress = Prefs.splitMinLen().coerceIn(0, 60)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) {
                    tvMin.text = if (p > 0) "最小分段字数保护（最高优先级）：每段不少于 $p 字" else "最小分段字数保护：关闭"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val tvMax = TextView(this).apply {
            val v = Prefs.splitMaxLen()
            text = if (v > 0) "长段拆分阈值：超过 $v 字按标点自然拆分" else "长段拆分阈值：关闭（不按长度强拆）"
            textSize = 14f
            setPadding(0, (14 * d).toInt(), 0, 0)
        }
        val sbMax = SeekBar(this).apply {
            max = 20 // 0, 10, 20 ... 200
            progress = (Prefs.splitMaxLen() / 10).coerceIn(0, 20)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) {
                    tvMax.text = if (p > 0) "长段拆分阈值：超过 ${p * 10} 字按标点自然拆分" else "长段拆分阈值：关闭（不按长度强拆）"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val tvNoSplit = TextView(this).apply {
            val v = Prefs.splitNoSplitThreshold()
            text = if (v > 0) "超长文本不分段并折叠：大于 $v 字完整折叠发送" else "超长文本不分段并折叠：关闭"
            textSize = 14f
            setPadding(0, (14 * d).toInt(), 0, 0)
        }
        val sbNoSplit = SeekBar(this).apply {
            max = 40 // 0, 50, 100 ... 2000（默认 350 -> progress=7）
            progress = (Prefs.splitNoSplitThreshold() / 50).coerceIn(0, 40)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, f: Boolean) {
                    tvNoSplit.text = if (p > 0) "超长文本不分段并折叠：大于 ${p * 50} 字完整折叠发送" else "超长文本不分段并折叠：关闭"
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        box.addView(tvMin); box.addView(sbMin); box.addView(tvMax); box.addView(sbMax); box.addView(tvNoSplit); box.addView(sbNoSplit)
        ModernSheet.showCustomView(this, "分段长度阈值", box, positiveText = "保存") {
            Prefs.setSplitMinLen(sbMin.progress)
            Prefs.setSplitMaxLen(sbMax.progress * 10)
            Prefs.setSplitNoSplitThreshold(sbNoSplit.progress * 50)
            refresh()
        }
    }

    private fun editDndDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val sw = SwitchCompat(this).apply {
            text = "开启免打扰时段（期间禁止主动对话）"
            isChecked = Prefs.dndEnabled()
        }
        val etStart = EditText(this).apply {
            hint = "开始小时 (0~23，默认 23)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(Prefs.dndStartHour().toString())
        }
        val etEnd = EditText(this).apply {
            hint = "结束小时 (0~23，默认 8)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(Prefs.dndEndHour().toString())
        }
        box.addView(sw); box.addView(etStart); box.addView(etEnd)
        ModernSheet.showCustomView(this, "主动对话免打扰时段", box, positiveText = "保存") {
            Prefs.setDndEnabled(sw.isChecked)
            Prefs.setDndStartHour(etStart.text.toString().toIntOrNull() ?: 23)
            Prefs.setDndEndHour(etEnd.text.toString().toIntOrNull() ?: 8)
            refresh()
        }
    }

    private fun editPadGuardDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etHalf = EditText(this).apply {
            hint = "自然回弹半衰期（小时，默认 6）"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(Prefs.padDecayHours().toString())
        }
        val etStep = EditText(this).apply {
            hint = "单轮最大变化步长（0.05~0.5，默认 0.25）"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(Prefs.padMaxStep().toString())
        }
        box.addView(etHalf); box.addView(etStep)
        ModernSheet.showCustomView(this, "PAD 情绪防失控参数", box, positiveText = "保存") {
            Prefs.setPadDecayHours(etHalf.text.toString().toFloatOrNull() ?: 6f)
            Prefs.setPadMaxStep(etStep.text.toString().toFloatOrNull() ?: 0.25f)
            refresh()
        }
    }

    private fun pickScheduleModel() {
        val labels = mutableListOf("跟随角色自身 LLM")
        val ids = mutableListOf("")
        for ((spec, label) in AppDatabase.get(this).listSelectableModels(ProviderKind.LLM)) {
            ids.add(spec)
            labels.add(label)
        }
        val cur = ids.indexOf(Prefs.scheduleProviderId()).coerceAtLeast(0)
        ModernSheet.showSingleChoice(this, "选择日程生成专用模型", labels.toTypedArray(), cur) { w ->
            Prefs.setScheduleProviderId(ids[w])
            refresh()
        }
    }

    private fun pickProactiveModel() {
        val labels = mutableListOf("跟随角色自身 LLM")
        val ids = mutableListOf("")
        for ((spec, label) in AppDatabase.get(this).listSelectableModels(ProviderKind.LLM)) {
            ids.add(spec)
            labels.add(label)
        }
        val cur = ids.indexOf(Prefs.proactiveProviderId()).coerceAtLeast(0)
        ModernSheet.showSingleChoice(this, "选择主动对话专用模型", labels.toTypedArray(), cur) { w ->
            Prefs.setProactiveProviderId(ids[w])
            refresh()
        }
    }

    private fun pickCreatorModel() {
        val labels = mutableListOf("跟随全局默认 LLM")
        val ids = mutableListOf("")
        for ((spec, label) in AppDatabase.get(this).listSelectableModels(ProviderKind.LLM)) {
            ids.add(spec)
            labels.add(label)
        }
        val cur = ids.indexOf(Prefs.creatorAssistantProviderId()).coerceAtLeast(0)
        ModernSheet.showSingleChoice(this, "选择角色创建助手模型", labels.toTypedArray(), cur) { w ->
            Prefs.setCreatorAssistantProviderId(ids[w])
            refresh()
        }
    }

    private fun pickGlobalSplitRule() {
        CharacterEditActivity.showMultiSplitRulePicker(this, Prefs.splitRule(), allowGlobal = false) { newRule ->
            Prefs.setSplitRule(newRule)
            refresh()
        }
    }
}
