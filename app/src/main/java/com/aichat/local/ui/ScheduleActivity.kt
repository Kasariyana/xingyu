package com.aichat.local.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.ScheduleEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ScheduleAvailability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class ScheduleActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private var ch: Character? = null
    private var selectedDate: String = ScheduleEngine.todayStr()
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private var binding = false

    private lateinit var tvSelectedDate: TextView
    private lateinit var timelineContainer: LinearLayout
    private lateinit var tvEmptySched: TextView
    private lateinit var swScheduleEnabled: SwitchCompat
    private lateinit var swDelayReply: SwitchCompat
    private lateinit var swWakePoke: SwitchCompat
    private lateinit var boxPokeAwakeMin: View
    private lateinit var tvPokeAwakeMin: TextView
    private lateinit var sbPokeAwakeMin: SeekBar
    private lateinit var sbMinDelay: SeekBar
    private lateinit var sbMaxDelay: SeekBar
    private lateinit var tvMinDelay: TextView
    private lateinit var tvMaxDelay: TextView
    private lateinit var tvScheduleModel: TextView
    private lateinit var tvSchedulePromptHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_schedule)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        tvSelectedDate = findViewById(R.id.tvSelectedDate)
        timelineContainer = findViewById(R.id.timelineContainer)
        tvEmptySched = findViewById(R.id.tvEmptySched)
        swScheduleEnabled = findViewById(R.id.swScheduleEnabled)
        swDelayReply = findViewById(R.id.swDelayReply)
        swWakePoke = findViewById(R.id.swWakePoke)
        boxPokeAwakeMin = findViewById(R.id.boxPokeAwakeMin)
        tvPokeAwakeMin = findViewById(R.id.tvPokeAwakeMin)
        sbPokeAwakeMin = findViewById(R.id.sbPokeAwakeMin)
        sbMinDelay = findViewById(R.id.sbMinDelay)
        sbMaxDelay = findViewById(R.id.sbMaxDelay)
        tvMinDelay = findViewById(R.id.tvMinDelay)
        tvMaxDelay = findViewById(R.id.tvMaxDelay)
        tvScheduleModel = findViewById(R.id.tvScheduleModel)
        tvSchedulePromptHint = findViewById(R.id.tvSchedulePromptHint)

        findViewById<View>(R.id.rowScheduleModel).setOnClickListener { pickScheduleModel() }
        findViewById<View>(R.id.rowSchedulePrompt).setOnClickListener {
            ModernSheet.showPromptEditor(
                ctx = this,
                title = "编辑日程生成提示词",
                currentText = Prefs.schedulePrompt(charId),
                defaultText = Prefs.DEFAULT_SCHEDULE_PROMPT,
                hint = "支持 {my_name} 占位符..."
            ) { updated ->
                Prefs.setSchedulePrompt(charId, updated)
                refresh()
                Toast.makeText(this, "已保存日程生成提示词", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        val btnRegen = findViewById<TextView>(R.id.btnRegen)
        ThemeManager.applyPrimaryButton(btnRegen, 14f)
        btnRegen.setOnClickListener { regenTodaySchedule() }

        findViewById<View>(R.id.btnPrevDay).setOnClickListener { shiftDay(-1) }
        findViewById<View>(R.id.btnNextDay).setOnClickListener { shiftDay(1) }
        val openPicker = View.OnClickListener {
            ThemedDatePicker.show(this, selectedDate) { picked ->
                selectedDate = picked
                refresh()
            }
        }
        tvSelectedDate.setOnClickListener(openPicker)
        findViewById<View>(R.id.btnPickDate).setOnClickListener(openPicker)

        swScheduleEnabled.setOnCheckedChangeListener { _, checked ->
            if (!binding) {
                updateChar { it.copy(scheduleEnabled = checked) }
                if (checked && db.getSchedules(charId, ScheduleEngine.todayStr()).isEmpty()) {
                    regenTodaySchedule()
                }
            }
        }
        swDelayReply.setOnCheckedChangeListener { _, checked ->
            if (!binding) updateChar { it.copy(delayReplyEnabled = checked) }
        }
        swWakePoke.setOnCheckedChangeListener { _, checked ->
            if (!binding) updateChar { it.copy(wakeUpOnPoke = checked) }
        }

        val sbListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (binding) return
                val minS = (sbMinDelay.progress * 10).coerceAtLeast(10)
                val maxS = (sbMaxDelay.progress * 10).coerceAtLeast(minS)
                tvMinDelay.text = "${minS} 秒"
                tvMaxDelay.text = "${maxS} 秒"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val minS = (sbMinDelay.progress * 10).coerceAtLeast(10)
                val maxS = (sbMaxDelay.progress * 10).coerceAtLeast(minS)
                updateChar { it.copy(busyDelayMinSec = minS, busyDelayMaxSec = maxS) }
            }
        }
        sbMinDelay.setOnSeekBarChangeListener(sbListener)
        sbMaxDelay.setOnSeekBarChangeListener(sbListener)

        sbPokeAwakeMin.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (binding) return
                val min = (progress + 1) * 5 // 5 ~ 120 分钟
                tvPokeAwakeMin.text = "$min 分钟"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val min = ((sb?.progress ?: 2) + 1) * 5
                Prefs.setPokeAwakeMinutes(charId, min)
            }
        })
    }

    override fun onResume() {
        super.onResume()
        ThemeManager.applyPrimaryButton(findViewById(R.id.btnRegen), 14f)
        refresh()
    }

    private fun shiftDay(delta: Int) {
        try {
            val d = dayFmt.parse(selectedDate) ?: return
            val cal = Calendar.getInstance().apply { time = d; add(Calendar.DAY_OF_YEAR, delta) }
            selectedDate = dayFmt.format(cal.time)
            refresh()
        } catch (_: Exception) {}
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
        findViewById<TextView>(R.id.tvTitle).text = "${c.name} · 每日日程"
        val isToday = selectedDate == ScheduleEngine.todayStr()
        tvSelectedDate.text = if (isToday) "$selectedDate（今天）" else selectedDate

        swScheduleEnabled.isChecked = c.scheduleEnabled
        swDelayReply.isChecked = c.delayReplyEnabled
        swWakePoke.isChecked = c.wakeUpOnPoke
        boxPokeAwakeMin.visibility = if (c.wakeUpOnPoke) View.VISIBLE else View.GONE
        val awakeMin = Prefs.pokeAwakeMinutes(charId).coerceIn(5, 120)
        sbPokeAwakeMin.progress = ((awakeMin / 5) - 1).coerceIn(0, 23)
        tvPokeAwakeMin.text = "$awakeMin 分钟"
        sbMinDelay.progress = (c.busyDelayMinSec / 10).coerceIn(1, 60)
        sbMaxDelay.progress = (c.busyDelayMaxSec / 10).coerceIn(1, 120)
        tvMinDelay.text = "${c.busyDelayMinSec} 秒"
        tvMaxDelay.text = "${c.busyDelayMaxSec} 秒"
        tvScheduleModel.text = db.formatProviderSpec(Prefs.characterScheduleProviderId(charId), "跟随全局日程模型")
        val isDefPrompt = Prefs.schedulePrompt(charId).trim() == Prefs.DEFAULT_SCHEDULE_PROMPT.trim()
        tvSchedulePromptHint.text = if (isDefPrompt) "默认 · 点击编辑" else "已自定义 · 点击编辑"
        binding = false

        renderTimeline(isToday)
    }

    private fun pickScheduleModel() {
        val labels = mutableListOf("跟随全局日程模型")
        val ids = mutableListOf("")
        for ((spec, label) in db.listSelectableModels(com.aichat.local.model.ProviderKind.LLM)) {
            ids.add(spec)
            labels.add(label)
        }
        val cur = ids.indexOf(Prefs.characterScheduleProviderId(charId)).coerceAtLeast(0)
        ModernSheet.showSingleChoice(this, "选择该角色日程生成模型", labels.toTypedArray(), cur) { w ->
            Prefs.setCharacterScheduleProviderId(charId, ids[w])
            refresh()
        }
    }

    private fun renderTimeline(isToday: Boolean) {
        timelineContainer.removeAllViews()
        val slots = db.getSchedules(charId, selectedDate)
        tvEmptySched.visibility = if (slots.isEmpty()) View.VISIBLE else View.GONE
        val nowHour = ScheduleEngine.currentHour()
        val dens = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val inf = LayoutInflater.from(this)

        for (s in slots) {
            val v = inf.inflate(R.layout.item_schedule_slot, timelineContainer, false)
            val isNow = isToday && (nowHour in s.startHour until s.endHour)
            val color = when (s.availability) {
                ScheduleAvailability.SLEEPING -> Color.parseColor("#6366F1")
                ScheduleAvailability.BUSY -> Color.parseColor("#F59E0B")
                else -> accent
            }
            v.findViewById<TextView>(R.id.tvStart).apply {
                text = String.format("%02d:00", s.startHour)
                if (isNow) setTextColor(accent)
            }
            v.findViewById<View>(R.id.viewDot).background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            v.findViewById<TextView>(R.id.tvRange).text =
                String.format("%02d:00 - %02d:00%s", s.startHour, s.endHour, if (isNow) "  ·  正在进行" else "")
            v.findViewById<TextView>(R.id.tvStatusPill).apply {
                text = ScheduleEngine.availabilityLabel(s.availability)
                background = ThemeManager.pillDrawable(color, 10f, dens)
            }
            v.findViewById<TextView>(R.id.tvActivity).text = s.activity
            val tvMood = v.findViewById<TextView>(R.id.tvMoodHint)
            if (s.moodHint.isNotBlank()) {
                tvMood.visibility = View.VISIBLE
                tvMood.text = s.moodHint
            }
            timelineContainer.addView(v)
        }
    }

    private fun regenTodaySchedule() {
        val c = ch ?: return
        selectedDate = ScheduleEngine.todayStr()
        Toast.makeText(this, "正在为「${c.name}」规划今日日程...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { ScheduleEngine.ensureTodaySchedule(this@ScheduleActivity, c, forceRegen = true) }
            refresh()
            res.onSuccess { list ->
                Toast.makeText(this@ScheduleActivity, "今日日程已生成（${list.size} 个时段）", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(this@ScheduleActivity, "生成失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
