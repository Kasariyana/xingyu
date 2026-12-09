package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.aichat.local.R
import com.aichat.local.ai.ChatEngine
import com.aichat.local.ai.SmartVoicePolicy
import com.aichat.local.ai.WebSearchClient
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.Character
import com.aichat.local.model.ProviderKind

class ChatReplySettingsActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private var ch: Character? = null

    private lateinit var tvSplitMode: TextView
    private lateinit var tvSplitRule: TextView
    private lateinit var tvStreamSeg: TextView
    private lateinit var tvTtsMode: TextView
    private lateinit var divTtsFreq: View
    private lateinit var rowTtsFreq: View
    private lateinit var tvTtsFreq: TextView
    private lateinit var swImageGen: SwitchCompat
    private lateinit var tvImageFreq: TextView
    private lateinit var swWebSearch: SwitchCompat
    private lateinit var swSkillsTool: SwitchCompat
    private var binding = false

    private val freqLabels = arrayOf("仅用户要求时", "适中（自然偶尔分享）", "积极（经常配图分享）")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat_reply_settings)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        tvSplitMode = findViewById(R.id.tvSplitMode)
        tvSplitRule = findViewById(R.id.tvSplitRule)
        tvStreamSeg = findViewById(R.id.tvStreamSeg)
        tvTtsMode = findViewById(R.id.tvTtsMode)
        divTtsFreq = findViewById(R.id.divTtsFreq)
        rowTtsFreq = findViewById(R.id.rowTtsFreq)
        tvTtsFreq = findViewById(R.id.tvTtsFreq)
        swImageGen = findViewById(R.id.swImageGen)
        tvImageFreq = findViewById(R.id.tvImageFreq)
        swWebSearch = findViewById(R.id.swWebSearch)
        swSkillsTool = findViewById(R.id.swSkillsTool)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.rowSplitMode).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            pickTriState("长回复分段发送", c.splitBubbles) { v ->
                db.setSplitConfig(charId, v, c.splitRule, c.streamSegment)
                refresh()
            }
        }
        findViewById<View>(R.id.rowSplitRule).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            pickSplitRule(c)
        }
        findViewById<View>(R.id.rowStreamSeg).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            pickTriState("流式分段输出", c.streamSegment) { v ->
                db.setSplitConfig(charId, c.splitBubbles, c.splitRule, v)
                refresh()
            }
        }
        findViewById<View>(R.id.rowTtsMode).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            val labels = arrayOf(
                "关闭（始终文字）",
                "智能情境随机（按日程与情绪自动切换，整轮一致）",
                "始终语音"
            )
            val curIdx = when (c.ttsAutoVoiceMode) {
                SmartVoicePolicy.MODE_SMART -> 1
                SmartVoicePolicy.MODE_ALWAYS -> 2
                else -> 0
            }
            ModernSheet.showSingleChoice(this, "语音回复模式", labels, curIdx) { w ->
                val newMode = when (w) {
                    1 -> SmartVoicePolicy.MODE_SMART
                    2 -> SmartVoicePolicy.MODE_ALWAYS
                    else -> SmartVoicePolicy.MODE_OFF
                }
                if (newMode != SmartVoicePolicy.MODE_OFF && ChatEngine.resolveTts(db, c) == null) {
                    Toast.makeText(this, "请先在「设置 → 模型与供应商 → 语音合成」配置 TTS", Toast.LENGTH_LONG).show()
                }
                db.setTtsAutoVoiceConfig(charId, newMode, c.ttsAutoFreq)
                refresh()
            }
        }
        rowTtsFreq.setOnClickListener {
            val c = ch ?: return@setOnClickListener
            val labels = arrayOf("偶尔（克制自然）", "适中（贴合日程与情绪）", "频繁（更常发语音）")
            ModernSheet.showSingleChoice(this, "智能语音频率", labels, c.ttsAutoFreq.coerceIn(0, 2)) { w ->
                db.setTtsAutoVoiceConfig(charId, c.ttsAutoVoiceMode, w)
                refresh()
            }
        }

        swImageGen.setOnCheckedChangeListener { _, checked ->
            if (binding) return@setOnCheckedChangeListener
            val c = ch ?: return@setOnCheckedChangeListener
            if (checked && db.getProviders(ProviderKind.IMAGE).isEmpty()) {
                binding = true
                swImageGen.isChecked = false
                binding = false
                ThemedDialogs.showImageProviderMissingDialog(
                    this,
                    "开启角色主动生图需要先配置一个图像 API 供应商，配置完成后角色即可在聊天中为你分享画面。"
                ) {
                    startActivity(
                        Intent(this, ProviderListActivity::class.java)
                            .putExtra("kind", ProviderKind.IMAGE)
                    )
                }
                return@setOnCheckedChangeListener
            }
            db.setToolConfig(charId, checked, c.imageGenFreq, c.webSearchEnabled)
            refresh()
        }
        findViewById<View>(R.id.rowImageFreq).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            ModernSheet.showSingleChoice(this, "生图分享频率", freqLabels, c.imageGenFreq.coerceIn(0, 2)) { w ->
                db.setToolConfig(charId, c.imageGenEnabled, w, c.webSearchEnabled)
                refresh()
            }
        }
        swWebSearch.setOnCheckedChangeListener { _, checked ->
            if (binding) return@setOnCheckedChangeListener
            val c = ch ?: return@setOnCheckedChangeListener
            if (checked && !WebSearchClient.isConfigured()) {
                Toast.makeText(this, "请先在「设置 → 模型与供应商 → 联网搜索」配置 Tavily 或 SearXNG", Toast.LENGTH_LONG).show()
            }
            db.setToolConfig(charId, c.imageGenEnabled, c.imageGenFreq, checked)
            refresh()
        }
        swSkillsTool.setOnCheckedChangeListener { _, checked ->
            if (binding) return@setOnCheckedChangeListener
            com.aichat.local.data.Prefs.setSkillsToolEnabled(charId, checked)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val c = db.getCharacter(charId) ?: run { finish(); return }
        ch = c
        binding = true
        tvSplitMode.text = triLabel(c.splitBubbles)
        tvSplitRule.text = CharacterEditActivity.splitRuleLabel(c.splitRule, allowGlobal = true)
        tvStreamSeg.text = triLabel(c.streamSegment)
        tvTtsMode.text = SmartVoicePolicy.modeLabel(c.ttsAutoVoiceMode)
        val isSmart = c.ttsAutoVoiceMode == SmartVoicePolicy.MODE_SMART
        divTtsFreq.visibility = if (isSmart) View.VISIBLE else View.GONE
        rowTtsFreq.visibility = if (isSmart) View.VISIBLE else View.GONE
        tvTtsFreq.text = SmartVoicePolicy.freqLabel(c.ttsAutoFreq)
        swImageGen.isChecked = c.imageGenEnabled
        tvImageFreq.text = freqLabels[c.imageGenFreq.coerceIn(0, 2)]
        swWebSearch.isChecked = c.webSearchEnabled
        swSkillsTool.isChecked = com.aichat.local.data.Prefs.skillsToolEnabled(charId)
        binding = false
    }

    private fun triLabel(v: Int) = when (v) {
        1 -> "开启"
        2 -> "关闭"
        else -> "跟随全局"
    }

    private fun pickTriState(title: String, cur: Int, onPick: (Int) -> Unit) {
        ModernSheet.showSingleChoice(this, title, arrayOf("跟随全局", "开启", "关闭"), cur.coerceIn(0, 2)) { w ->
            onPick(w)
        }
    }

    private fun pickSplitRule(c: Character) {
        CharacterEditActivity.showMultiSplitRulePicker(this, c.splitRule, allowGlobal = true) { newRule ->
            db.setSplitConfig(charId, c.splitBubbles, newRule, c.streamSegment)
            refresh()
        }
    }
}
