package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.aichat.local.R

/**
 * 一级设置页：严格收敛为 5 个极简入口，选项卡不外显任何配置细节
 */
class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.rowProviders).setOnClickListener {
            startActivity(Intent(this, ProviderHubActivity::class.java))
        }
        findViewById<View>(R.id.rowReplySettings).setOnClickListener {
            startActivity(Intent(this, ReplySettingsActivity::class.java))
        }
        findViewById<View>(R.id.rowMemorySettings).setOnClickListener {
            startActivity(Intent(this, MemorySettingsActivity::class.java))
        }
        findViewById<View>(R.id.rowVoiceConfig).setOnClickListener {
            startActivity(Intent(this, VoiceConfigActivity::class.java))
        }
        findViewById<View>(R.id.rowUsageStats).setOnClickListener {
            startActivity(Intent(this, UsageStatsActivity::class.java))
        }
        findViewById<View>(R.id.rowLogs).setOnClickListener {
            startActivity(Intent(this, LogViewerActivity::class.java))
        }
        findViewById<View>(R.id.rowGeneral).setOnClickListener {
            startActivity(Intent(this, GeneralSettingsActivity::class.java))
        }
        findViewById<View>(R.id.rowAbout).setOnClickListener {
            ThemedDialogs.showAboutDialog(this)
        }
    }
}
