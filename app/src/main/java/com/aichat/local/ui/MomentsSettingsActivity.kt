package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.MomentsEngine
import com.aichat.local.ai.ScheduleEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.Character
import com.aichat.local.model.ProviderKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MomentsSettingsActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private var ch: Character? = null
    private var binding = false

    private lateinit var swMoments: SwitchCompat
    private lateinit var tvMomentsImgMode: TextView
    private lateinit var boxMomentsImgCount: View
    private lateinit var tvMomentsImgCount: TextView
    private lateinit var sbMomentsImgCount: SeekBar
    private lateinit var sbCooldown: SeekBar
    private lateinit var sbDailyLimit: SeekBar
    private lateinit var tvCooldown: TextView
    private lateinit var tvDailyLimit: TextView
    private lateinit var tvTodayStat: TextView

    private val imgModeLabels = arrayOf("关闭（仅文字）", "开启（总是配图）", "随机（按内容决定是否配图）")
    private val imgModeShort = arrayOf("关闭", "开启", "随机")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_moments_settings)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        swMoments = findViewById(R.id.swMoments)
        tvMomentsImgMode = findViewById(R.id.tvMomentsImgMode)
        boxMomentsImgCount = findViewById(R.id.boxMomentsImgCount)
        tvMomentsImgCount = findViewById(R.id.tvMomentsImgCount)
        sbMomentsImgCount = findViewById(R.id.sbMomentsImgCount)
        sbCooldown = findViewById(R.id.sbCooldown)
        sbDailyLimit = findViewById(R.id.sbDailyLimit)
        tvCooldown = findViewById(R.id.tvCooldown)
        tvDailyLimit = findViewById(R.id.tvDailyLimit)
        tvTodayStat = findViewById(R.id.tvTodayStat)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.rowManageMoments).setOnClickListener {
            startActivity(Intent(this, MomentsManageActivity::class.java).putExtra("characterId", charId))
        }
        swMoments.setOnCheckedChangeListener { _, checked ->
            if (!binding) updateChar { it.copy(momentsEnabled = checked) }
        }
        findViewById<View>(R.id.rowMomentsImgMode).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            val curMode = com.aichat.local.data.Prefs.momentsImageMode(charId, c.momentsWithImage)
            ModernSheet.showSingleChoice(this, "星圈配图模式", imgModeLabels, curMode) { w ->
                if (w != 0 && db.getProviders(ProviderKind.IMAGE).isEmpty()) {
                    ThemedDialogs.showImageProviderMissingDialog(
                        this,
                        "开启星圈自动配图需要先配置一个图像 API 供应商，配置完成后角色发圈时即可自动生成配图。"
                    ) {
                        startActivity(
                            Intent(this, ProviderListActivity::class.java)
                                .putExtra("kind", ProviderKind.IMAGE)
                        )
                    }
                    return@showSingleChoice
                }
                com.aichat.local.data.Prefs.setMomentsImageMode(charId, w)
                updateChar { it.copy(momentsWithImage = (w != 0)) }
            }
        }
        sbMomentsImgCount.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (binding) return
                tvMomentsImgCount.text = "${(progress + 1).coerceIn(1, 9)} 张"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val cnt = ((sb?.progress ?: 0) + 1).coerceIn(1, 9)
                com.aichat.local.data.Prefs.setMomentsImageCount(charId, cnt)
                refresh()
            }
        })

        val sbListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (binding) return
                val coolMin = ((sbCooldown.progress + 1) * 30).coerceIn(30, 1440)
                val limit = (sbDailyLimit.progress + 1).coerceIn(1, 5)
                tvCooldown.text = formatCooldown(coolMin)
                tvDailyLimit.text = "$limit 条 / 天"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val coolMin = ((sbCooldown.progress + 1) * 30).coerceIn(30, 1440)
                val limit = (sbDailyLimit.progress + 1).coerceIn(1, 5)
                updateChar { it.copy(momentsCooldownMin = coolMin, momentsDailyLimit = limit) }
            }
        }
        sbCooldown.setOnSeekBarChangeListener(sbListener)
        sbDailyLimit.setOnSeekBarChangeListener(sbListener)

        val btnPostNow = findViewById<TextView>(R.id.btnPostNow)
        ThemeManager.applyPrimaryButton(btnPostNow, 10f)
        btnPostNow.setOnClickListener {
            val c = ch ?: return@setOnClickListener
            btnPostNow.isEnabled = false
            Toast.makeText(this, "正在让「${c.name}」构思星圈动态...", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) { MomentsEngine.generateCharacterMomentBlocking(this@MomentsSettingsActivity, c, force = true) }
                btnPostNow.isEnabled = true
                refresh()
                res.onSuccess { post ->
                    Toast.makeText(this@MomentsSettingsActivity, "已发布星圈：${post.text.take(30)}", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(this@MomentsSettingsActivity, "发布失败：${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ThemeManager.applyPrimaryButton(findViewById(R.id.btnPostNow), 10f)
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
        findViewById<TextView>(R.id.tvTitle).text = "${c.name} · 星圈"
        swMoments.isChecked = c.momentsEnabled
        val imgMode = com.aichat.local.data.Prefs.momentsImageMode(charId, c.momentsWithImage)
        tvMomentsImgMode.text = imgModeShort[imgMode.coerceIn(0, 2)]
        boxMomentsImgCount.visibility = if (imgMode == 0) View.GONE else View.VISIBLE
        val imgCount = com.aichat.local.data.Prefs.momentsImageCount(charId)
        sbMomentsImgCount.progress = (imgCount - 1).coerceIn(0, 8)
        tvMomentsImgCount.text = "$imgCount 张"
        sbCooldown.progress = ((c.momentsCooldownMin / 30) - 1).coerceIn(0, 47)
        sbDailyLimit.progress = (c.momentsDailyLimit - 1).coerceIn(0, 4)
        tvCooldown.text = formatCooldown(c.momentsCooldownMin)
        tvDailyLimit.text = "${c.momentsDailyLimit} 条 / 天"
        val sentToday = if (c.momentsSentDate == ScheduleEngine.todayStr()) c.momentsSentToday else 0
        tvTodayStat.text = "今日已发布 $sentToday / ${c.momentsDailyLimit} 条，发圈内容会自动写入长期记忆"
        binding = false
    }
}
