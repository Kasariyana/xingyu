package com.aichat.local.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.aichat.local.R
import com.aichat.local.ai.SkillEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderKind
import com.aichat.local.model.SkillKind

/**
 * 「服务 / Skills 技能中心」：
 * - 管理内置技能（定时提醒、随手待办、实时天气、网页链接阅读）与云端工具直达
 * - 管理自定义 Prompt (SKILL.md) 与 HTTP Webhook 技能
 */
class ServicesActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var tvReminderTodoCount: TextView
    private lateinit var tvWeatherCity: TextView
    private lateinit var tvCustomEmpty: View
    private lateinit var customSkillsContainer: LinearLayout

    private val importMdLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (raw.isBlank()) {
                Toast.makeText(this, "文件内容为空", Toast.LENGTH_SHORT).show()
                return@registerForActivityResult
            }
            val parsed = SkillEngine.parseSkillMarkdown(raw)
            db.upsertSkill(parsed)
            Toast.makeText(this, "已导入技能「${parsed.name}」", Toast.LENGTH_SHORT).show()
            refresh()
        } catch (e: Exception) {
            Toast.makeText(this, "导入失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_services)
        db = AppDatabase.get(this)

        tvReminderTodoCount = findViewById(R.id.tvReminderTodoCount)
        tvWeatherCity = findViewById(R.id.tvWeatherCity)
        tvCustomEmpty = findViewById(R.id.tvCustomEmpty)
        customSkillsContainer = findViewById(R.id.customSkillsContainer)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnAddSkill).setOnClickListener { anchor ->
            val pm = PopupMenu(this, anchor)
            pm.menu.add(0, 1, 0, "新建 Prompt 技能 (SKILL.md)")
            pm.menu.add(0, 2, 1, "新建 HTTP Webhook 技能")
            pm.menu.add(0, 3, 2, "从文件导入 SKILL.md")
            pm.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> startActivity(Intent(this, SkillEditActivity::class.java).putExtra("kind", SkillKind.PROMPT))
                    2 -> startActivity(Intent(this, SkillEditActivity::class.java).putExtra("kind", SkillKind.HTTP))
                    3 -> importMdLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                }
                true
            }
            pm.show()
        }

        findViewById<View>(R.id.rowReminderTodo).setOnClickListener {
            startActivity(Intent(this, ReminderTodoActivity::class.java))
        }

        val swRemind = findViewById<SwitchCompat>(R.id.swRemind)
        swRemind.isChecked = Prefs.skillRemindEnabled()
        swRemind.setOnCheckedChangeListener { _, checked -> Prefs.setSkillRemindEnabled(checked) }

        val swTodo = findViewById<SwitchCompat>(R.id.swTodo)
        swTodo.isChecked = Prefs.skillTodoEnabled()
        swTodo.setOnCheckedChangeListener { _, checked -> Prefs.setSkillTodoEnabled(checked) }

        val swWeather = findViewById<SwitchCompat>(R.id.swWeather)
        swWeather.isChecked = Prefs.skillWeatherEnabled()
        swWeather.setOnCheckedChangeListener { _, checked -> Prefs.setSkillWeatherEnabled(checked) }
        findViewById<View>(R.id.rowWeatherCity).setOnClickListener { showEditCityDialog() }

        val swFetchUrl = findViewById<SwitchCompat>(R.id.swFetchUrl)
        swFetchUrl.isChecked = Prefs.skillFetchUrlEnabled()
        swFetchUrl.setOnCheckedChangeListener { _, checked -> Prefs.setSkillFetchUrlEnabled(checked) }

        findViewById<View>(R.id.rowWebSearch).setOnClickListener {
            startActivity(Intent(this, SearchConfigActivity::class.java))
        }
        findViewById<View>(R.id.rowImageGen).setOnClickListener {
            startActivity(Intent(this, ProviderListActivity::class.java).putExtra("kind", ProviderKind.IMAGE))
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val activeRem = db.getReminders().count { !it.done }
        val activeTodo = db.getTodos().count { !it.done }
        tvReminderTodoCount.text = "$activeRem 提醒 · $activeTodo 待办"

        val city = Prefs.skillDefaultCity()
        tvWeatherCity.text = if (city.isNotBlank()) "默认城市：$city（点击修改）" else "点击设置默认城市"

        val skills = db.getSkills()
        customSkillsContainer.removeAllViews()
        tvCustomEmpty.visibility = if (skills.isEmpty()) View.VISIBLE else View.GONE

        val d = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        skills.forEachIndexed { idx, s ->
            if (idx > 0) {
                val div = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                        marginStart = (16 * d).toInt()
                        marginEnd = (16 * d).toInt()
                    }
                    setBackgroundColor(resources.getColor(R.color.wx_divider, theme))
                }
                customSkillsContainer.addView(div)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
                setOnClickListener {
                    startActivity(Intent(this@ServicesActivity, SkillEditActivity::class.java).putExtra("skillId", s.id))
                }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val badge = TextView(this).apply {
                text = if (s.kind == SkillKind.HTTP) "HTTP" else "MD"
                textSize = 10f
                setTextColor(accent)
                setPadding((6 * d).toInt(), (2 * d).toInt(), (6 * d).toInt(), (2 * d).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 6 * d
                    setColor(Color.argb(26, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
            }
            val tvName = TextView(this).apply {
                text = s.name
                textSize = 15f
                setTextColor(resources.getColor(R.color.wx_text_primary, theme))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (8 * d).toInt()
                }
            }
            titleRow.addView(badge)
            titleRow.addView(tvName)

            val tvDesc = TextView(this).apply {
                text = s.description.ifBlank { if (s.kind == SkillKind.HTTP) s.httpUrl else "点击编辑技能指令" }
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(resources.getColor(R.color.wx_text_secondary, theme))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (3 * d).toInt()
                }
            }
            col.addView(titleRow)
            col.addView(tvDesc)

            val sw = SwitchCompat(this).apply {
                isChecked = s.enabled
                ThemeManager.applySwitch(this)
                setOnCheckedChangeListener { _, checked -> db.setSkillEnabled(s.id, checked) }
            }

            row.addView(col)
            row.addView(sw)
            customSkillsContainer.addView(row)
        }
    }

    private fun showEditCityDialog() {
        val d = resources.displayMetrics.density
        val et = EditText(this).apply {
            setText(Prefs.skillDefaultCity())
            hint = "例如：北京 / 上海 / 深圳"
            isSingleLine = true
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
        }
        val wrap = FrameLayout(this).apply {
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("默认天气城市")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                Prefs.setSkillDefaultCity(et.text.toString().trim())
                refresh()
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
