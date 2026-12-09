package com.aichat.local.ui

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.MemoryBackupManager
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderKind
import com.aichat.local.util.TimeUtil

class MemorySettingsActivity : AppCompatActivity() {

    private var selectedSummaryProviderId = ""

    private lateinit var swEnabled: SwitchCompat
    private lateinit var tvSummaryModel: TextView
    private lateinit var etTriggerTurns: EditText
    private lateinit var etKeywordCount: EditText
    private lateinit var tvSummaryPromptHint: TextView
    private var editingSummaryPrompt: String = ""
    private lateinit var etWVec: EditText
    private lateinit var etWKw: EditText
    private lateinit var etWImp: EditText
    private lateinit var etWRec: EditText
    private lateinit var swForget: SwitchCompat
    private lateinit var etHalfLife: EditText
    private lateinit var etForgetThresh: EditText
    private lateinit var etGraceDays: EditText
    private lateinit var etMaxCap: EditText
    private lateinit var swOverwrite: SwitchCompat
    private lateinit var etOverwriteSim: EditText
    private lateinit var swAutoBackup: SwitchCompat
    private lateinit var tvBackupFreq: TextView
    private lateinit var tvLastBackup: TextView
    private var selectedBackupHours: Int = 24
    private val backupFreqLabels = arrayOf("每 6 小时", "每 12 小时", "每天", "每 3 天", "每周")
    private val backupFreqValues = intArrayOf(6, 12, 24, 72, 168)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_memory_settings)

        swEnabled = findViewById(R.id.swEnabled)
        tvSummaryModel = findViewById(R.id.tvSummaryModel)
        etTriggerTurns = findViewById(R.id.etTriggerTurns)
        etKeywordCount = findViewById(R.id.etKeywordCount)
        tvSummaryPromptHint = findViewById(R.id.tvSummaryPromptHint)
        etWVec = findViewById(R.id.etWVec)
        etWKw = findViewById(R.id.etWKw)
        etWImp = findViewById(R.id.etWImp)
        etWRec = findViewById(R.id.etWRec)
        swForget = findViewById(R.id.swForget)
        etHalfLife = findViewById(R.id.etHalfLife)
        etForgetThresh = findViewById(R.id.etForgetThresh)
        etGraceDays = findViewById(R.id.etGraceDays)
        etMaxCap = findViewById(R.id.etMaxCap)
        swOverwrite = findViewById(R.id.swOverwrite)
        etOverwriteSim = findViewById(R.id.etOverwriteSim)
        swAutoBackup = findViewById(R.id.swAutoBackup)
        tvBackupFreq = findViewById(R.id.tvBackupFreq)
        tvLastBackup = findViewById(R.id.tvLastBackup)

        swEnabled.isChecked = Prefs.memoryGlobalEnabled()
        selectedSummaryProviderId = Prefs.memorySummaryProviderId()
        updateSummaryModelLabel()

        etTriggerTurns.setText(Prefs.memoryTriggerTurns().toString())
        etKeywordCount.setText(Prefs.memoryKeywordCount().toString())
        editingSummaryPrompt = Prefs.memorySummaryPrompt()
        refreshPromptHint()

        etWVec.setText(Prefs.weightVector().toString())
        etWKw.setText(Prefs.weightKeyword().toString())
        etWImp.setText(Prefs.weightImportance().toString())
        etWRec.setText(Prefs.weightRecency().toString())

        swForget.isChecked = Prefs.forgettingEnabled()
        etHalfLife.setText(Prefs.forgetHalfLifeDays().toString())
        etForgetThresh.setText(Prefs.forgetMinRetention().toString())
        etGraceDays.setText(Prefs.forgetGraceDays().toString())
        etMaxCap.setText(Prefs.maxMemoriesPerCharacter().toString())

        swOverwrite.isChecked = Prefs.overwriteEnabled()
        etOverwriteSim.setText(Prefs.overwriteSimThreshold().toString())

        swAutoBackup.isChecked = Prefs.memoryAutoBackupEnabled()
        selectedBackupHours = Prefs.memoryBackupIntervalHours()
        refreshBackupUi()

        findViewById<View>(R.id.rowBackupFreq).setOnClickListener {
            val cur = backupFreqValues.indexOf(selectedBackupHours).coerceAtLeast(0)
            ModernSheet.showSingleChoice(this, "选择自动备份频率", backupFreqLabels, cur) { w ->
                selectedBackupHours = backupFreqValues[w]
                refreshBackupUi()
            }
        }
        findViewById<View>(R.id.btnBackupNow).setOnClickListener {
            MemoryBackupManager.backupAllMemories(this).onSuccess { f ->
                refreshBackupUi()
                Toast.makeText(this, "已备份：${f.name}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(this, "备份失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
        findViewById<View>(R.id.btnRestoreBackup).setOnClickListener {
            val files = MemoryBackupManager.listBackups(this)
            if (files.isEmpty()) {
                Toast.makeText(this, "暂无本地记忆备份", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val names = files.map { "${it.name} (${TimeUtil.formatFullTime(it.lastModified())})" }.toTypedArray()
            ModernSheet.showActionMenu(this, "选择要恢复的记忆备份", names) { w ->
                MemoryBackupManager.restoreFromFile(this, files[w]).onSuccess { msg ->
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(this, "恢复失败：${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnSave).setOnClickListener { save() }
        findViewById<View>(R.id.rowEditSummaryPrompt).setOnClickListener {
            ModernSheet.showPromptEditor(
                ctx = this,
                title = "编辑记忆总结提示词",
                currentText = editingSummaryPrompt,
                defaultText = Prefs.DEFAULT_SUMMARY_PROMPT,
                hint = "支持 {keyword_count} 占位符..."
            ) { updated ->
                editingSummaryPrompt = updated
                refreshPromptHint()
                Toast.makeText(this, "已更新总结提示词（记得点击右上角保存）", Toast.LENGTH_SHORT).show()
            }
        }
        tvSummaryModel.setOnClickListener { pickSummaryModel() }
    }

    private fun refreshPromptHint() {
        val isDef = editingSummaryPrompt.trim() == Prefs.DEFAULT_SUMMARY_PROMPT.trim()
        tvSummaryPromptHint.text = if (isDef) "默认 · 点击编辑" else "已自定义 · 点击编辑"
    }

    private fun updateSummaryModelLabel() {
        tvSummaryModel.text = AppDatabase.get(this).formatProviderSpec(selectedSummaryProviderId, "跟随当前角色所选 LLM")
    }

    private fun pickSummaryModel() {
        val labels = mutableListOf("跟随当前角色所选 LLM")
        val ids = mutableListOf("")
        for ((spec, label) in AppDatabase.get(this).listSelectableModels(ProviderKind.LLM)) {
            ids.add(spec)
            labels.add(label)
        }
        val cur = ids.indexOf(selectedSummaryProviderId).coerceAtLeast(0)
        ModernSheet.showSingleChoice(this, "选择记忆总结专用模型", labels.toTypedArray(), cur) { w ->
            selectedSummaryProviderId = ids[w]
            updateSummaryModelLabel()
        }
    }

    private fun save() {
        Prefs.setMemoryGlobalEnabled(swEnabled.isChecked)
        Prefs.setMemorySummaryProviderId(selectedSummaryProviderId)
        Prefs.setMemoryTriggerTurns(etTriggerTurns.text.toString().toIntOrNull() ?: 6)
        Prefs.setMemoryKeywordCount(etKeywordCount.text.toString().toIntOrNull() ?: 5)
        Prefs.setMemorySummaryPrompt(editingSummaryPrompt.trim().ifEmpty { Prefs.DEFAULT_SUMMARY_PROMPT })

        Prefs.setWeightVector(etWVec.text.toString().toFloatOrNull() ?: 0.50f)
        Prefs.setWeightKeyword(etWKw.text.toString().toFloatOrNull() ?: 0.15f)
        Prefs.setWeightImportance(etWImp.text.toString().toFloatOrNull() ?: 0.20f)
        Prefs.setWeightRecency(etWRec.text.toString().toFloatOrNull() ?: 0.15f)

        Prefs.setForgettingEnabled(swForget.isChecked)
        Prefs.setForgetHalfLifeDays(etHalfLife.text.toString().toFloatOrNull() ?: 14f)
        Prefs.setForgetMinRetention(etForgetThresh.text.toString().toFloatOrNull() ?: 0.18f)
        Prefs.setForgetGraceDays(etGraceDays.text.toString().toIntOrNull() ?: 7)
        Prefs.setMaxMemoriesPerCharacter(etMaxCap.text.toString().toIntOrNull() ?: 500)

        Prefs.setOverwriteEnabled(swOverwrite.isChecked)
        Prefs.setOverwriteSimThreshold(etOverwriteSim.text.toString().toFloatOrNull() ?: 0.88f)
        Prefs.setMemoryAutoBackupEnabled(swAutoBackup.isChecked)
        Prefs.setMemoryBackupIntervalHours(selectedBackupHours)

        Toast.makeText(this, "长期记忆设置已保存", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun refreshBackupUi() {
        val idx = backupFreqValues.indexOf(selectedBackupHours)
        tvBackupFreq.text = if (idx >= 0) backupFreqLabels[idx] else "每 ${selectedBackupHours} 小时"
        val last = Prefs.lastMemoryBackupAt()
        val cnt = MemoryBackupManager.listBackups(this).size
        tvLastBackup.text = if (last > 0L) {
            "上次备份：${TimeUtil.formatFullTime(last)}（已保留 $cnt 份）"
        } else {
            "尚未执行过记忆备份"
        }
    }
}
