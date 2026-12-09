package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.util.AvatarHelper

/**
 * 微信风格精简「聊天信息」页：情绪状态、每日日程、主动对话、长期记忆、回复工具均为独立页面，选项卡不外显配置。
 */
class ChatSettingsActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String

    private lateinit var ivAvatar: ImageView
    private lateinit var tvName: TextView
    private lateinit var swPinned: SwitchCompat
    private lateinit var swMuted: SwitchCompat
    private var binding = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_chat_settings)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        ivAvatar = findViewById(R.id.ivAvatar)
        tvName = findViewById(R.id.tvName)
        swPinned = findViewById(R.id.swPinned)
        swMuted = findViewById(R.id.swMuted)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.rowProfile).setOnClickListener {
            startActivity(Intent(this, CharacterProfileActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.rowPad).setOnClickListener {
            startActivity(Intent(this, PadActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.rowSchedule).setOnClickListener {
            startActivity(Intent(this, ScheduleActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.rowProactive).setOnClickListener {
            startActivity(Intent(this, ProactiveSettingsActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.rowMoments).setOnClickListener {
            startActivity(Intent(this, MomentsSettingsActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.rowMemories).setOnClickListener {
            startActivity(Intent(this, MemoryManageActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.rowReplyStrategy).setOnClickListener {
            startActivity(Intent(this, ChatReplySettingsActivity::class.java).putExtra("characterId", charId))
        }
        findViewById<View>(R.id.rowSearch).setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java).putExtra("characterId", charId))
        }

        swPinned.setOnCheckedChangeListener { _, checked ->
            if (!binding) db.setPinned(charId, checked)
        }
        swMuted.setOnCheckedChangeListener { _, checked ->
            if (!binding) db.setMuted(charId, checked)
        }

        findViewById<View>(R.id.btnClearChat).setOnClickListener {
            ModernSheet.showConfirm(
                this,
                "清空聊天记录？",
                "不会删除该角色的长期记忆。",
                positiveText = "清空",
                destructive = true
            ) {
                db.clearMessages(charId)
                Toast.makeText(this, "已清空聊天记录", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val c = db.getCharacter(charId) ?: run { finish(); return }
        binding = true
        AvatarHelper.load(ivAvatar, c.id, c.name, c.avatarPath, 8)
        tvName.text = c.name
        swPinned.isChecked = c.pinned
        swMuted.isChecked = c.muted
        binding = false
    }
}
