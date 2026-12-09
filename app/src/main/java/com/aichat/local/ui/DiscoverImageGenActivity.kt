package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.ai.ImageGenClient
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 发现页独立 AI 生图工具：选择已配置的生图 API 供应商，输入提示词手动生图并查看历史作品。
 */
class DiscoverImageGenActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var tvImageProvider: TextView
    private lateinit var etPrompt: EditText
    private lateinit var btnGenerate: TextView
    private lateinit var cardResult: View
    private lateinit var ivResult: ImageView
    private lateinit var tvHistoryHeader: View
    private lateinit var historyRecycler: RecyclerView

    private var selectedProviderId: String = ""
    private var latestFile: File? = null
    private val historyAdapter = HistoryAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_discover_image_gen)
        db = AppDatabase.get(this)

        tvImageProvider = findViewById(R.id.tvImageProvider)
        etPrompt = findViewById(R.id.etPrompt)
        btnGenerate = findViewById(R.id.btnGenerateImage)
        cardResult = findViewById(R.id.cardResult)
        ivResult = findViewById(R.id.ivResult)
        tvHistoryHeader = findViewById(R.id.tvHistoryHeader)
        historyRecycler = findViewById(R.id.historyRecycler)

        ThemeManager.applyPrimaryButton(btnGenerate, 10f)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnConfigImageProvider).setOnClickListener {
            startActivity(Intent(this, ProviderListActivity::class.java).putExtra("kind", ProviderKind.IMAGE))
        }
        findViewById<View>(R.id.rowPickImageModel).setOnClickListener { pickProvider() }
        btnGenerate.setOnClickListener { generate() }
        ivResult.setOnClickListener {
            latestFile?.let { f ->
                startActivity(Intent(this, ImageViewerActivity::class.java).putExtra("path", f.absolutePath))
            }
        }

        historyRecycler.layoutManager = GridLayoutManager(this, 3)
        historyRecycler.adapter = historyAdapter
    }

    override fun onResume() {
        super.onResume()
        ThemeManager.applyPrimaryButton(btnGenerate, 10f)
        refreshProvider()
        reloadHistory()
    }

    private fun resolveProvider(): ProviderConfig? {
        if (selectedProviderId.isNotBlank()) db.resolveProviderSpec(selectedProviderId)?.let { return it }
        return db.getDefaultProvider(ProviderKind.IMAGE)
    }

    private fun refreshProvider() {
        val p = resolveProvider()
        tvImageProvider.text = if (p != null) "${p.name} (${p.model})" else "未配置（点击右上角配置）"
    }

    private fun pickProvider() {
        val items = db.listSelectableModels(ProviderKind.IMAGE)
        if (items.isEmpty()) {
            startActivity(Intent(this, ProviderListActivity::class.java).putExtra("kind", ProviderKind.IMAGE))
            return
        }
        val specs = items.map { it.first }
        val labels = items.map { it.second }.toTypedArray()
        val cur = specs.indexOf(selectedProviderId).coerceAtLeast(0)
        ModernSheet.showSingleChoice(this, "选择生图模型", labels, cur) { w ->
            selectedProviderId = specs[w]
            refreshProvider()
        }
    }

    private fun generate() {
        val prompt = etPrompt.text.toString().trim()
        if (prompt.isEmpty()) {
            etPrompt.error = "请输入提示词"
            return
        }
        val p = resolveProvider()
        if (p == null) {
            ThemedDialogs.showImageProviderMissingDialog(
                this,
                "当前尚未配置图像 API 供应商，AI 生图功能暂不可用。配置完成后即可输入提示词直接创作。"
            ) {
                startActivity(Intent(this, ProviderListActivity::class.java).putExtra("kind", ProviderKind.IMAGE))
            }
            return
        }
        btnGenerate.isEnabled = false
        btnGenerate.text = "正在生成中..."

        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { ImageGenClient.generate(this@DiscoverImageGenActivity, p, prompt) }
            btnGenerate.isEnabled = true
            btnGenerate.text = "✨ 开始生成图片"

            res.onSuccess { file ->
                // 复制一份到独立发现生图目录以便历史展示与管理
                val dir = File(filesDir, "media/discover_gen").apply { mkdirs() }
                val saved = File(dir, "gen_${System.currentTimeMillis()}.jpg")
                try { file.copyTo(saved, overwrite = true) } catch (_: Exception) {}
                val showFile = if (saved.exists()) saved else file
                latestFile = showFile
                cardResult.visibility = View.VISIBLE
                Glide.with(ivResult).load(showFile).transform(RoundedCorners(20)).into(ivResult)
                reloadHistory()
            }.onFailure { err ->
                Toast.makeText(this@DiscoverImageGenActivity, "生成失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun reloadHistory() {
        val dir = File(filesDir, "media/discover_gen")
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
        tvHistoryHeader.visibility = if (files.isNotEmpty()) View.VISIBLE else View.GONE
        historyAdapter.submit(files)
    }

    private inner class HistoryAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<File> = emptyList()
        fun submit(list: List<File>) { items = list; notifyDataSetChanged() }
        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val d = parent.resources.displayMetrics.density
            val side = (parent.resources.displayMetrics.widthPixels - (36 * d).toInt()) / 3
            val iv = ImageView(parent.context).apply {
                layoutParams = ViewGroup.MarginLayoutParams(side, side).apply {
                    setMargins((3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt())
                }
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            return object : RecyclerView.ViewHolder(iv) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, pos: Int) {
            val f = items[pos]
            val iv = holder.itemView as ImageView
            Glide.with(iv).load(f).transform(RoundedCorners(12)).into(iv)
            iv.setOnClickListener {
                startActivity(Intent(this@DiscoverImageGenActivity, ImageViewerActivity::class.java).putExtra("path", f.absolutePath))
            }
            iv.setOnLongClickListener {
                AlertDialog.Builder(this@DiscoverImageGenActivity)
                    .setMessage("删除这张生成的图片？")
                    .setPositiveButton("删除") { _, _ ->
                        f.delete()
                        reloadHistory()
                    }
                    .setNegativeButton("取消", null)
                    .show()
                true
            }
        }
    }
}
