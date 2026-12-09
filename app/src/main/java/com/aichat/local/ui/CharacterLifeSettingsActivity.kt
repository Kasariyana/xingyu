package com.aichat.local.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.PadEngine
import com.aichat.local.ai.ProactiveEngine
import com.aichat.local.ai.ScheduleEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.Character
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CharacterLifeSettingsActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private var ch: Character? = null
    private var binding = false

    private lateinit var swPadEnabled: SwitchCompat
    private lateinit var tvPadStatus: TextView
    private lateinit var tvPadBaseline: TextView
    private lateinit var swScheduleEnabled: SwitchCompat
    private lateinit var tvCurSchedule: TextView
    private lateinit var swDelayReply: SwitchCompat
    private lateinit var tvBusyDelay: TextView
    private lateinit var swWakePoke: SwitchCompat
    private lateinit var swProactive: SwitchCompat
    private lateinit var tvProactiveLevel: TextView
    private lateinit var tvProactiveLimits: TextView

    private val levelNames = arrayOf("低（偶尔想起）", "中（自然适中）", "高（粘人活跃）")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_character_life_settings)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        swPadEnabled = findViewById(R.id.swPadEnabled)
        tvPadStatus = findViewById(R.id.tvPadStatus)
        tvPadBaseline = findViewById(R.id.tvPadBaseline)
        swScheduleEnabled = findViewById(R.id.swScheduleEnabled)
        tvCurSchedule = findViewById(R.id.tvCurSchedule)
        swDelayReply = findViewById(R.id.swDelayReply)
        tvBusyDelay = findViewById(R.id.tvBusyDelay)
        swWakePoke = findViewById(R.id.swWakePoke)
        swProactive = findViewById(R.id.swProactive)
        tvProactiveLevel = findViewById(R.id.tvProactiveLevel)
        tvProactiveLimits = findViewById(R.id.tvProactiveLimits)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        swPadEnabled.setOnCheckedChangeListener { _, checked ->
            if (!binding) updateChar { it.copy(padEnabled = checked) }
        }
        findViewById<View>(R.id.btnEditBaseline).setOnClickListener { showBaselineDialog() }
        findViewById<View>(R.id.btnResetPad).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            db.updatePadState(c.id, c.padBaseP, c.padBaseA, c.padBaseD)
            Toast.makeText(this, "已重置为性格基线情绪", Toast.LENGTH_SHORT).show()
            refresh()
        }

        swScheduleEnabled.setOnCheckedChangeListener { _, checked ->
            if (!binding) {
                updateChar { it.copy(scheduleEnabled = checked) }
                if (checked) regenScheduleAsync(force = false)
            }
        }
        findViewById<View>(R.id.rowViewSchedule).setOnClickListener { showScheduleDialog() }
        swDelayReply.setOnCheckedChangeListener { _, checked ->
            if (!binding) updateChar { it.copy(delayReplyEnabled = checked) }
        }
        findViewById<View>(R.id.rowBusyDelay).setOnClickListener { showBusyDelayDialog() }
        swWakePoke.setOnCheckedChangeListener { _, checked ->
            if (!binding) updateChar { it.copy(wakeUpOnPoke = checked) }
        }

        swProactive.setOnCheckedChangeListener { _, checked ->
            if (!binding) updateChar { it.copy(proactiveEnabled = checked) }
        }
        findViewById<View>(R.id.rowProactiveLevel).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            AlertDialog.Builder(this)
                .setTitle("主动意愿强度")
                .setSingleChoiceItems(levelNames, c.proactiveLevel.coerceIn(0, 2)) { d, w ->
                    updateChar { it.copy(proactiveLevel = w) }
                    d.dismiss()
                }
                .setNegativeButton("取消", null)
                .show()
        }
        findViewById<View>(R.id.rowProactiveLimits).setOnClickListener { showProactiveLimitsDialog() }
        findViewById<View>(R.id.btnTestProactive).setOnClickListener { testProactiveNow() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun updateChar(transform: (Character) -> Character) {
        val cur = db.getCharacter(charId) ?: return
        db.upsertCharacter(transform(cur))
        refresh()
    }

    private fun refresh() {
        val c = db.getCharacter(charId) ?: run { finish(); return }
        ch = c
        binding = true
        swPadEnabled.isChecked = c.padEnabled
        tvPadStatus.text = "当前：${PadEngine.formatBrief(c)}"
        tvPadBaseline.text = String.format("性格基线：P=%.2f, A=%.2f, D=%.2f", c.padBaseP, c.padBaseA, c.padBaseD)

        swScheduleEnabled.isChecked = c.scheduleEnabled
        val slot = ScheduleEngine.getCurrentSlot(this, c)
        tvCurSchedule.text = slot?.let { "${ScheduleEngine.availabilityLabel(it.availability)} · ${it.activity}" } ?: "今日未生成"
        swDelayReply.isChecked = c.delayReplyEnabled
        tvBusyDelay.text = "${c.busyDelayMinSec} ~ ${c.busyDelayMaxSec} 秒"
        swWakePoke.isChecked = c.wakeUpOnPoke

        swProactive.isChecked = c.proactiveEnabled
        tvProactiveLevel.text = levelNames[c.proactiveLevel.coerceIn(0, 2)]
        val today = ScheduleEngine.todayStr()
        val sentToday = if (c.proactiveSentDate == today) c.proactiveSentToday else 0
        tvProactiveLimits.text = "冷却 ${c.proactiveCooldownMin}分 · 今日 $sentToday/${c.proactiveDailyLimit}次"
        binding = false
    }

    private fun showBaselineDialog() {
        val c = ch ?: return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etP = EditText(this).apply {
            hint = "愉悦度基线 P (-1.0 ~ 1.0)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(c.padBaseP.toString())
        }
        val etA = EditText(this).apply {
            hint = "唤醒度基线 A (-1.0 ~ 1.0)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(c.padBaseA.toString())
        }
        val etD = EditText(this).apply {
            hint = "支配度基线 D (-1.0 ~ 1.0)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(c.padBaseD.toString())
        }
        box.addView(etP); box.addView(etA); box.addView(etD)

        AlertDialog.Builder(this)
            .setTitle("设置性格情绪基线")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val bp = (etP.text.toString().toFloatOrNull() ?: c.padBaseP).coerceIn(-1f, 1f)
                val ba = (etA.text.toString().toFloatOrNull() ?: c.padBaseA).coerceIn(-1f, 1f)
                val bd = (etD.text.toString().toFloatOrNull() ?: c.padBaseD).coerceIn(-1f, 1f)
                updateChar { it.copy(padBaseP = bp, padBaseA = ba, padBaseD = bd) }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showScheduleDialog() {
        val c = ch ?: return
        val today = ScheduleEngine.todayStr()
        val slots = db.getSchedules(c.id, today)
        val body = if (slots.isEmpty()) {
            "今日尚未生成日程，点击「立即生成今日日程」由 AI 根据角色人设与近期记忆自动规划。"
        } else {
            slots.joinToString("\n\n") { s ->
                val tag = ScheduleEngine.availabilityLabel(s.availability)
                val mood = if (s.moodHint.isNotBlank()) "（${s.moodHint}）" else ""
                String.format("%02d:00-%02d:00  [%s]\n%s%s", s.startHour, s.endHour, tag, s.activity, mood)
            }
        }
        AlertDialog.Builder(this)
            .setTitle("${c.name} · $today 日程")
            .setMessage(body)
            .setPositiveButton(if (slots.isEmpty()) "立即生成今日日程" else "重新生成") { _, _ ->
                regenScheduleAsync(force = true)
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun regenScheduleAsync(force: Boolean) {
        val c = ch ?: return
        Toast.makeText(this, "正在为「${c.name}」规划今日日程...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { ScheduleEngine.ensureTodaySchedule(this@CharacterLifeSettingsActivity, c, force) }
            refresh()
            res.onSuccess { list ->
                Toast.makeText(this@CharacterLifeSettingsActivity, "今日日程已就绪（共 ${list.size} 个时段）", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(this@CharacterLifeSettingsActivity, "生成日程失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showBusyDelayDialog() {
        val c = ch ?: return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etMin = EditText(this).apply {
            hint = "最小延迟（秒，默认 30）"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(c.busyDelayMinSec.toString())
        }
        val etMax = EditText(this).apply {
            hint = "最大延迟（秒，默认 180）"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(c.busyDelayMaxSec.toString())
        }
        box.addView(etMin); box.addView(etMax)

        AlertDialog.Builder(this)
            .setTitle("忙碌时随机延迟回复范围")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val minS = (etMin.text.toString().toIntOrNull() ?: 30).coerceIn(5, 3600)
                val maxS = (etMax.text.toString().toIntOrNull() ?: 180).coerceIn(minS, 7200)
                updateChar { it.copy(busyDelayMinSec = minS, busyDelayMaxSec = maxS) }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showProactiveLimitsDialog() {
        val c = ch ?: return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etCool = EditText(this).apply {
            hint = "最短冷却间隔（分钟，默认 180）"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(c.proactiveCooldownMin.toString())
        }
        val etLimit = EditText(this).apply {
            hint = "每日主动次数上限（默认 3）"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(c.proactiveDailyLimit.toString())
        }
        box.addView(etCool); box.addView(etLimit)

        AlertDialog.Builder(this)
            .setTitle("主动对话频率保护")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val cool = (etCool.text.toString().toIntOrNull() ?: 180).coerceIn(15, 1440)
                val lim = (etLimit.text.toString().toIntOrNull() ?: 3).coerceIn(1, 20)
                updateChar { it.copy(proactiveCooldownMin = cool, proactiveDailyLimit = lim) }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun testProactiveNow() {
        val c = ch ?: return
        Toast.makeText(this, "正在触发「${c.name}」主动发一条消息...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { ProactiveEngine.triggerProactiveOnce(this@CharacterLifeSettingsActivity, c, force = true) }
            refresh()
            res.onSuccess { msg ->
                Toast.makeText(this@CharacterLifeSettingsActivity, "已发送：${msg.take(36)}", Toast.LENGTH_LONG).show()
            }.onFailure { err ->
                Toast.makeText(this@CharacterLifeSettingsActivity, "触发失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
