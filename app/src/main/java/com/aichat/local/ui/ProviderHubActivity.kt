package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.aichat.local.R
import com.aichat.local.model.ProviderKind

/**
 * 模型与供应商分类导航页（卡片化分组，不外显任何配置明细）
 */
class ProviderHubActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_provider_hub)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.rowLlm).setOnClickListener { openList(ProviderKind.LLM) }
        findViewById<View>(R.id.rowTts).setOnClickListener { openList(ProviderKind.TTS) }
        findViewById<View>(R.id.rowAsr).setOnClickListener { openList(ProviderKind.ASR) }
        findViewById<View>(R.id.rowImage).setOnClickListener { openList(ProviderKind.IMAGE) }
        findViewById<View>(R.id.rowWebSearch).setOnClickListener {
            startActivity(Intent(this, SearchConfigActivity::class.java))
        }
        findViewById<View>(R.id.rowEmb).setOnClickListener { openList(ProviderKind.EMBEDDING) }
        findViewById<View>(R.id.rowRerank).setOnClickListener { openList(ProviderKind.RERANK) }
    }

    private fun openList(kind: String) {
        startActivity(Intent(this, ProviderListActivity::class.java).putExtra("kind", kind))
    }
}
