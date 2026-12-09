package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderKind
import com.aichat.local.voice.VoskModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VoiceConfigActivity : AppCompatActivity() {

    private val asrModes = arrayOf("本机离线模型 (Vosk)", "在线 ASR 供应商")

    private lateinit var tvAsrMode: TextView
    private lateinit var tvOnlineAsrStatus: TextView
    private lateinit var tvModelStatus: TextView
    private lateinit var etBargeIn: EditText
    private lateinit var dlProgress: ProgressBar
    private lateinit var btnDownloadModel: TextView
    private lateinit var btnDeleteModel: TextView
    private var downloading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voice_config)

        tvAsrMode = findViewById(R.id.tvAsrMode)
        tvOnlineAsrStatus = findViewById(R.id.tvOnlineAsrStatus)
        tvModelStatus = findViewById(R.id.tvModelStatus)
        etBargeIn = findViewById(R.id.etBargeIn)
        dlProgress = findViewById(R.id.dlProgress)
        btnDownloadModel = findViewById(R.id.btnDownloadModel)
        btnDeleteModel = findViewById(R.id.btnDeleteModel)

        ThemeManager.applyPrimaryButton(btnDownloadModel, 8f)
        etBargeIn.setText(Prefs.bargeInThreshold().toString())

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnSave).setOnClickListener {
            Prefs.setBargeInThreshold(etBargeIn.text.toString().toIntOrNull() ?: 1650)
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
            finish()
        }

        findViewById<View>(R.id.rowAsrMode).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("选择语音识别引擎")
                .setSingleChoiceItems(asrModes, Prefs.asrMode()) { d, w ->
                    Prefs.setAsrMode(w)
                    refreshStatus()
                    d.dismiss()
                }
                .setNegativeButton("取消", null)
                .show()
        }

        findViewById<View>(R.id.rowOnlineAsr).setOnClickListener {
            startActivity(Intent(this, ProviderListActivity::class.java).putExtra("kind", ProviderKind.ASR))
        }

        btnDownloadModel.setOnClickListener { startDownload() }
        btnDeleteModel.setOnClickListener {
            if (downloading) return@setOnClickListener
            VoskModelManager.deleteModel(this)
            refreshStatus()
            Toast.makeText(this, "已删除离线语音模型", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        tvAsrMode.text = asrModes[Prefs.asrMode()]
        val defAsr = AppDatabase.get(this).getDefaultProvider(ProviderKind.ASR)
        tvOnlineAsrStatus.text = defAsr?.let { "${it.name} (${it.model})" } ?: "未配置"

        val ok = VoskModelManager.isInstalled(this)
        tvModelStatus.text = if (ok) {
            "状态：已安装（${VoskModelManager.installedSizeMb(this)}），支持离线实时语音通话与按住说话"
        } else {
            "状态：未安装（约 42MB，国内多节点加速下载，装后离线可用）"
        }
        btnDownloadModel.text = if (ok) "重新下载 / 更新模型" else "下载离线语音模型"
        btnDeleteModel.visibility = if (ok) View.VISIBLE else View.GONE
    }

    private fun startDownload() {
        if (downloading) return
        downloading = true
        btnDownloadModel.isEnabled = false
        dlProgress.visibility = View.VISIBLE
        dlProgress.progress = 0

        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                VoskModelManager.downloadAndInstall(this@VoiceConfigActivity) { pct, msg ->
                    runOnUiThread {
                        dlProgress.progress = pct
                        tvModelStatus.text = msg
                    }
                }
            }
            downloading = false
            btnDownloadModel.isEnabled = true
            dlProgress.visibility = View.GONE
            if (res.isSuccess) {
                refreshStatus()
                Toast.makeText(this@VoiceConfigActivity, "离线语音模型安装成功", Toast.LENGTH_SHORT).show()
            } else {
                tvModelStatus.text = "下载失败：${res.exceptionOrNull()?.message}"
            }
        }
    }
}
