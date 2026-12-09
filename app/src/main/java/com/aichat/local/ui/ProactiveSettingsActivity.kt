package com.aichat.local.ui

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.ProactiveEngine
import com.aichat.local.ai.ScheduleEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.Character
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ProactiveSettingsActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private var ch: Character? = null
    private var binding = false

    private lateinit var swProactive: SwitchCompat
    private lateinit var segLow: TextView
    private lateinit var segMid: TextView
    private lateinit var segHigh: TextView
    private lateinit var sbCooldown: SeekBar
    private lateinit var sbDailyLimit: SeekBar
    private lateinit var tvCooldown: TextView
    private lateinit var tvDailyLimit: TextView
    private lateinit var tvTodayStat: TextView
    private lateinit var tvProactivePromptHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_proactive_settings)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        swProactive = findViewById(R.id.swProactive)
        segLow = findViewById(R.id.segLow)
        segMid = findViewById(R.id.segMid)
        segHigh = findViewById(R.id.segHigh)
        sbCooldown = findViewById(R.id.sbCooldown)
        sbDailyLimit = findViewById(R.id.sbDailyLimit)
        tvCooldown = findViewById(R.id.tvCooldown)
        tvDailyLimit = findViewById(R.id.tvDailyLimit)
        tvTodayStat = findViewById(R.id.tvTodayStat)
        tvProactivePromptHint = findViewById(R.id.tvProactivePromptHint)

        findViewById<View>(R.id.rowProactivePrompt).setOnClickListener {
            ModernSheet.showPromptEditor(
                ctx = this,
                title = "编辑主动对话提示词",
                currentText = com.aichat.local.data.Prefs.proactivePrompt(charId),
                defaultText = com.aichat.local.data.Prefs.DEFAULT_PROACTIVE_PROMPT,
                hint = "支持 {my_name} 占位符..."
            ) { updated ->
                com.aichat.local.data.Prefs.setProactivePrompt(charId, updated)
                refresh()
                Toast.makeText(this, "已保存主动对话提示词", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        swProactive.setOnCheckedChangeListener { _, checked ->
            if (!binding) updateChar { it.copy(proactiveEnabled = checked) }
        }
        segLow.setOnClickListener { updateChar { it.copy(proactiveLevel = 0) } }
        segMid.setOnClickListener { updateChar { it.copy(proactiveLevel = 1) } }
        segHigh.setOnClickListener { updateChar { it.copy(proactiveLevel = 2) } }

        val sbListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (binding) return
                val coolMin = ((sbCooldown.progress + 1) * 15).coerceIn(15, 720)
                val limit = (sbDailyLimit.progress + 1).coerceIn(1, 15)
                tvCooldown.text = formatCooldown(coolMin)
                tvDailyLimit.text = "$limit 次 / 天"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val coolMin = ((sbCooldown.progress + 1) * 15).coerceIn(15, 720)
                val limit = (sbDailyLimit.progress + 1).coerceIn(1, 15)
                updateChar { it.copy(proactiveCooldownMin = coolMin, proactiveDailyLimit = limit) }
            }
        }
        sbCooldown.setOnSeekBarChangeListener(sbListener)
        sbDailyLimit.setOnSeekBarChangeListener(sbListener)

        val btnTest = findViewById<TextView>(R.id.btnTestProactive)
        ThemeManager.applyPrimaryButton(btnTest, 10f)
        btnTest.setOnClickListener {
            val c = ch ?: return@setOnClickListener
            Toast.makeText(this, "正在触发「${c.name}」主动发消息...", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) { ProactiveEngine.triggerProactiveOnce(this@ProactiveSettingsActivity, c, force = true) }
                refresh()
                res.onSuccess { msg ->
                    Toast.makeText(this@ProactiveSettingsActivity, "已发送：${msg.take(36)}", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(this@ProactiveSettingsActivity, "触发失败：${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ThemeManager.applyPrimaryButton(findViewById(R.id.btnTestProactive), 10f)
        refresh()
    }

    private fun updateChar(transform: (Character) -> Character) {
        val cur = db.getCharacter(charId) ?: return
        db.upsertCharacter(transform(cur))
        refresh()
    }

    private fun formatCooldown(min: Int): String = if (min >= 60) {
        val h = min / 60
        val m = min % 60
        if (m == 0) "${h} 小时" else "${h} 小时 ${m} 分"
    } else "${min} 分钟"

    private fun refresh() {
        val c = db.getCharacter(charId) ?: run { finish(); return }
        ch = c
        binding = true
        findViewById<TextView>(R.id.tvTitle).text = "${c.name} · 主动对话"
        swProactive.isChecked = c.proactiveEnabled
        val dens = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val secondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        listOf(segLow, segMid, segHigh).forEachIndexed { idx, tv ->
            if (idx == c.proactiveLevel.coerceIn(0, 2)) {
                tv.background = ThemeManager.pillDrawable(accent, 6f, dens)
                tv.setTextColor(Color.WHITE)
            } else {
                tv.background = null
                tv.setTextColor(secondary)
            }
        }
        sbCooldown.progress = ((c.proactiveCooldownMin / 15) - 1).coerceIn(0, 47)
        sbDailyLimit.progress = (c.proactiveDailyLimit - 1).coerceIn(0, 14)
        tvCooldown.text = formatCooldown(c.proactiveCooldownMin)
        tvDailyLimit.text = "${c.proactiveDailyLimit} 次 / 天"
        val sentToday = if (c.proactiveSentDate == ScheduleEngine.todayStr()) c.proactiveSentToday else 0
        tvTodayStat.text = "今日已主动发起 $sentToday / ${c.proactiveDailyLimit} 次（受全局免打扰时段与睡眠状态保护）"
        val isDef = com.aichat.local.data.Prefs.proactivePrompt(charId).trim() == com.aichat.local.data.Prefs.DEFAULT_PROACTIVE_PROMPT.trim()
        tvProactivePromptHint.text = if (isDef) "默认 · 点击编辑" else "已自定义 · 点击编辑"
        binding = false
    }
}
