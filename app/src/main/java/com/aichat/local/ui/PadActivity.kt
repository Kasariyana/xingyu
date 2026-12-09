package com.aichat.local.ui

import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.aichat.local.R
import com.aichat.local.ai.PadEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import kotlin.math.roundToInt

class PadActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private var ch: Character? = null
    private var binding = false

    private lateinit var padChart: PadChartView
    private lateinit var tvMoodBadge: TextView
    private lateinit var swPadEnabled: SwitchCompat
    private lateinit var tvPadInfluence: TextView
    private lateinit var swPadMoodBlock: SwitchCompat
    private lateinit var sbBaseP: SeekBar
    private lateinit var sbBaseA: SeekBar
    private lateinit var sbBaseD: SeekBar
    private lateinit var tvValP: TextView
    private lateinit var tvValA: TextView
    private lateinit var tvValD: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pad)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        padChart = findViewById(R.id.padChart)
        tvMoodBadge = findViewById(R.id.tvMoodBadge)
        swPadEnabled = findViewById(R.id.swPadEnabled)
        tvPadInfluence = findViewById(R.id.tvPadInfluence)
        swPadMoodBlock = findViewById(R.id.swPadMoodBlock)
        sbBaseP = findViewById(R.id.sbBaseP)
        sbBaseA = findViewById(R.id.sbBaseA)
        sbBaseD = findViewById(R.id.sbBaseD)
        tvValP = findViewById(R.id.tvValP)
        tvValA = findViewById(R.id.tvValA)
        tvValD = findViewById(R.id.tvValD)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        swPadEnabled.setOnCheckedChangeListener { _, checked ->
            if (!binding) {
                val c = db.getCharacter(charId) ?: return@setOnCheckedChangeListener
                db.upsertCharacter(c.copy(padEnabled = checked))
                refresh()
            }
        }
        findViewById<View>(R.id.rowPadInfluence).setOnClickListener {
            val curLevel = Prefs.padInfluenceLevel(charId)
            ModernSheet.showSingleChoice(
                this,
                "情绪对回复的影响强度",
                PadEngine.INFLUENCE_LABELS,
                curLevel
            ) { picked ->
                Prefs.setPadInfluenceLevel(charId, picked)
                refresh()
            }
        }
        swPadMoodBlock.setOnCheckedChangeListener { _, checked ->
            if (!binding) Prefs.setPadMoodBlockEnabled(charId, checked)
        }
        findViewById<View>(R.id.rowPadMoodBlock).setOnClickListener { swPadMoodBlock.toggle() }

        findViewById<View>(R.id.btnResetPad).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            db.updatePadState(c.id, c.padBaseP, c.padBaseA, c.padBaseD)
            Toast.makeText(this, "已恢复为性格基线情绪", Toast.LENGTH_SHORT).show()
            refresh()
        }

        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (binding) return
                val bp = (sbBaseP.progress - 100) / 100f
                val ba = (sbBaseA.progress - 100) / 100f
                val bd = (sbBaseD.progress - 100) / 100f
                tvValP.text = String.format("%+.2f", bp)
                tvValA.text = String.format("%+.2f", ba)
                tvValD.text = String.format("%+.2f", bd)
                val c = ch ?: return
                val cur = PadEngine.currentPad(c)
                padChart.updateValues(cur.p, cur.a, cur.d, bp, ba, bd)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val c = db.getCharacter(charId) ?: return
                val bp = (sbBaseP.progress - 100) / 100f
                val ba = (sbBaseA.progress - 100) / 100f
                val bd = (sbBaseD.progress - 100) / 100f
                db.upsertCharacter(c.copy(padBaseP = bp, padBaseA = ba, padBaseD = bd))
                ch = db.getCharacter(charId)
            }
        }
        sbBaseP.setOnSeekBarChangeListener(listener)
        sbBaseA.setOnSeekBarChangeListener(listener)
        sbBaseD.setOnSeekBarChangeListener(listener)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val c = db.getCharacter(charId) ?: run { finish(); return }
        ch = c
        binding = true
        findViewById<TextView>(R.id.tvTitle).text = "${c.name} · 情绪状态"
        val cur = PadEngine.currentPad(c)
        val label = PadEngine.describeLabel(cur)
        tvMoodBadge.text = label
        tvMoodBadge.background = ThemeManager.pillDrawable(ThemeManager.accent(), 14f, resources.displayMetrics.density)
        padChart.updateValues(cur.p, cur.a, cur.d, c.padBaseP, c.padBaseA, c.padBaseD)

        swPadEnabled.isChecked = c.padEnabled
        tvPadInfluence.text = PadEngine.influenceLabel(Prefs.padInfluenceLevel(charId))
        swPadMoodBlock.isChecked = Prefs.padMoodBlockEnabled(charId)
        sbBaseP.progress = ((c.padBaseP + 1f) * 100f).roundToInt().coerceIn(0, 200)
        sbBaseA.progress = ((c.padBaseA + 1f) * 100f).roundToInt().coerceIn(0, 200)
        sbBaseD.progress = ((c.padBaseD + 1f) * 100f).roundToInt().coerceIn(0, 200)
        tvValP.text = String.format("%+.2f", c.padBaseP)
        tvValA.text = String.format("%+.2f", c.padBaseA)
        tvValD.text = String.format("%+.2f", c.padBaseD)
        binding = false
    }
}
