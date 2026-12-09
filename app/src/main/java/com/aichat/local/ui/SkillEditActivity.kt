package com.aichat.local.ui

import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.ai.SkillEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.SkillItem
import com.aichat.local.model.SkillKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SkillEditActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private var editing: SkillItem? = null
    private var kind: String = SkillKind.PROMPT
    private var method: String = "GET"

    private lateinit var tvKind: TextView
    private lateinit var etName: EditText
    private lateinit var etDesc: EditText
    private lateinit var etTriggers: EditText
    private lateinit var boxHttp: View
    private lateinit var tvMethod: TextView
    private lateinit var etUrl: EditText
    private lateinit var etHeaders: EditText
    private lateinit var tvContentLabel: TextView
    private lateinit var btnImportMd: View
    private lateinit var etContent: EditText
    private lateinit var btnTest: TextView

    private val pickMd = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val parsed = SkillEngine.parseSkillMarkdown(raw, etName.text.toString().ifBlank { "自定义技能" })
            if (etName.text.isNullOrBlank()) etName.setText(parsed.name)
            if (etDesc.text.isNullOrBlank() && parsed.description.isNotBlank()) etDesc.setText(parsed.description)
            etContent.setText(parsed.content)
            Toast.makeText(this, "已载入 Markdown 内容", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "读取失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_skill_edit)
        db = AppDatabase.get(this)

        tvKind = findViewById(R.id.tvKind)
        etName = findViewById(R.id.etName)
        etDesc = findViewById(R.id.etDesc)
        etTriggers = findViewById(R.id.etTriggers)
        boxHttp = findViewById(R.id.boxHttp)
        tvMethod = findViewById(R.id.tvMethod)
        etUrl = findViewById(R.id.etUrl)
        etHeaders = findViewById(R.id.etHeaders)
        tvContentLabel = findViewById(R.id.tvContentLabel)
        btnImportMd = findViewById(R.id.btnImportMd)
        etContent = findViewById(R.id.etContent)
        btnTest = findViewById(R.id.btnTest)

        val sid = intent.getStringExtra("skillId")
        if (!sid.isNullOrBlank()) {
            editing = db.getSkill(sid)
            editing?.let { s ->
                kind = s.kind
                method = s.httpMethod
                etName.setText(s.name)
                etDesc.setText(s.description)
                etTriggers.setText(s.triggers)
                etUrl.setText(s.httpUrl)
                etHeaders.setText(s.httpHeaders)
                etContent.setText(s.content)
                findViewById<View>(R.id.btnDelete).visibility = View.VISIBLE
            }
        } else {
            kind = intent.getStringExtra("kind") ?: SkillKind.PROMPT
        }

        tvKind.setOnClickListener {
            val opts = arrayOf("Prompt 技能 (SKILL.md)", "HTTP Webhook 技能")
            AlertDialog.Builder(this)
                .setTitle("选择技能类型")
                .setItems(opts) { _, w ->
                    kind = if (w == 0) SkillKind.PROMPT else SkillKind.HTTP
                    refreshModeUi()
                }
                .show()
        }
        tvMethod.setOnClickListener {
            val opts = arrayOf("GET", "POST")
            AlertDialog.Builder(this)
                .setTitle("选择请求方式")
                .setItems(opts) { _, w ->
                    method = opts[w]
                    tvMethod.text = method
                }
                .show()
        }

        btnImportMd.setOnClickListener { pickMd.launch(arrayOf("text/*", "application/octet-stream", "*/*")) }
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnSave).setOnClickListener { save() }
        findViewById<View>(R.id.btnDelete).setOnClickListener {
            editing?.let {
                db.deleteSkill(it.id)
                Toast.makeText(this, "已删除技能", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        btnTest.setOnClickListener { testHttp() }
        refreshModeUi()
    }

    private fun refreshModeUi() {
        val isHttp = kind == SkillKind.HTTP
        tvKind.text = if (isHttp) "HTTP Webhook 技能" else "Prompt 技能 (SKILL.md)"
        boxHttp.visibility = if (isHttp) View.VISIBLE else View.GONE
        tvMethod.text = method
        tvContentLabel.text = if (isHttp) "POST 请求体模板（支持 {{arg}}）" else "技能指令正文 (Markdown)"
        btnImportMd.visibility = if (isHttp) View.GONE else View.VISIBLE
        btnTest.visibility = if (isHttp) View.VISIBLE else View.GONE
    }

    private fun buildSkill(): SkillItem {
        val base = editing ?: SkillItem(name = "")
        return base.copy(
            name = etName.text.toString().trim(),
            kind = kind,
            description = etDesc.text.toString().trim(),
            triggers = etTriggers.text.toString().trim(),
            content = etContent.text.toString().trim(),
            httpMethod = method,
            httpUrl = etUrl.text.toString().trim(),
            httpHeaders = etHeaders.text.toString().trim()
        )
    }

    private fun save() {
        val s = buildSkill()
        if (s.name.isBlank()) {
            etName.error = "请填写技能名称"
            return
        }
        if (s.kind == SkillKind.HTTP && s.httpUrl.isBlank()) {
            etUrl.error = "请填写请求 URL"
            return
        }
        if (s.kind == SkillKind.PROMPT && s.content.isBlank()) {
            etContent.error = "请填写技能指令正文"
            return
        }
        db.upsertSkill(s)
        Toast.makeText(this, "已保存技能", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun testHttp() {
        val s = buildSkill()
        Toast.makeText(this, "正在测试请求...", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) { SkillEngine.executeHttpSkill(s, "test") }
            val msg = res.fold({ "成功：${it.take(180)}" }, { "失败：${it.message}" })
            Toast.makeText(this@SkillEditActivity, msg, Toast.LENGTH_LONG).show()
        }
    }
}
