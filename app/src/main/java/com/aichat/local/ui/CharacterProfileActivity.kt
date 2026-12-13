package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.aichat.local.R
import com.aichat.local.ai.ChatEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.TavernCardCodec
import com.aichat.local.model.Character
import com.aichat.local.util.AvatarHelper

class CharacterProfileActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private var charId: String = ""
    private var ch: Character? = null

    private lateinit var ivAvatar: ImageView
    private lateinit var tvName: TextView
    private lateinit var tvModelInfo: TextView
    private lateinit var tvContextInfo: TextView
    private lateinit var tvPersona: TextView
    private lateinit var tvMemoryCount: TextView

    private val exportPngLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val c = ch ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        try {
            val bytes = TavernCardCodec.exportToPngBytes(c)
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            Toast.makeText(this, "已导出酒馆 PNG 角色卡", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "导出失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val exportJsonLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val c = ch ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        try {
            val json = TavernCardCodec.exportToV2Json(c)
            contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            Toast.makeText(this, "已导出酒馆 JSON 角色卡", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "导出失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_character_profile)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        ivAvatar = findViewById(R.id.ivAvatar)
        tvName = findViewById(R.id.tvName)
        tvModelInfo = findViewById(R.id.tvModelInfo)
        tvContextInfo = findViewById(R.id.tvContextInfo)
        tvPersona = findViewById(R.id.tvPersona)
        tvMemoryCount = findViewById(R.id.tvMemoryCount)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnEditTop).setOnClickListener { openEdit() }
        findViewById<View>(R.id.rowEditCard).setOnClickListener { openEdit() }
        findViewById<View>(R.id.rowMemories).setOnClickListener {
            startActivity(Intent(this, MemoryManageActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.rowExportTavern).setOnClickListener {
            val c = ch ?: return@setOnClickListener
            val safeName = c.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "character" }
            ModernSheet.showActionMenu(
                this,
                title = "导出酒馆角色卡",
                items = arrayOf("导出为 PNG 角色卡（含头像与 chara 数据）", "导出为 JSON 角色卡 (chara_card_v2)")
            ) { w ->
                if (w == 0) exportPngLauncher.launch("$safeName.png")
                else exportJsonLauncher.launch("$safeName.json")
            }
        }
        findViewById<View>(R.id.rowClearChat).setOnClickListener {
            ModernSheet.showConfirm(
                this,
                title = "清空聊天记录？",
                message = "仅删除对话消息，不会删除该角色的长期记忆。",
                positiveText = "清空",
                destructive = true
            ) {
                db.clearMessages(charId)
                Toast.makeText(this, "已清空聊天记录", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.btnSendMsg).setOnClickListener {
            startActivity(Intent(this, ChatActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.btnVoiceCall).setOnClickListener {
            startActivity(Intent(this, VoiceCallActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.btnDelete).setOnClickListener {
            val name = ch?.name ?: "该角色"
            ModernSheet.showConfirm(
                this,
                title = "删除「$name」？",
                message = "将同时清空该角色的聊天记录与长期记忆。",
                positiveText = "删除",
                destructive = true
            ) {
                db.deleteCharacter(charId)
                finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun openEdit() {
        startActivity(Intent(this, CharacterEditActivity::class.java).putExtra("characterId", charId))
    }

    private fun refresh() {
        val c = db.getCharacter(charId) ?: run { finish(); return }
        ch = c
        AvatarHelper.load(ivAvatar, c.id, c.name, c.avatarPath, 8)
        tvName.text = c.name
        val llm = ChatEngine.resolveLlm(db, c)
        val tts = ChatEngine.resolveTts(db, c)
        val voiceLabel = c.ttsVoice.ifBlank { tts?.defaultVoice?.ifBlank { "默认" } ?: "未配置" }
        val llmLabel = llm?.let { "${it.name} (${it.model})" } ?: "未配置"
        tvModelInfo.text = "模型：$llmLabel · 音色：$voiceLabel"
        tvContextInfo.text = "上下文 ${c.contextTurns} 轮 · 记忆注入 ${if (c.memoryEnabled) "${c.memoryInjectCount} 条" else "已关闭"}"
        tvPersona.text = c.systemPrompt.ifBlank { "暂未设置人设提示词，点击「编辑角色卡」补充。" }
        tvMemoryCount.text = "${db.getMemoryCount(c.id)} 条"
    }
}
