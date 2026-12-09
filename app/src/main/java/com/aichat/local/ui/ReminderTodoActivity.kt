package com.aichat.local.ui

import android.graphics.Paint
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.ai.SkillEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.ReminderItem
import com.aichat.local.model.TodoItem
import com.aichat.local.util.TimeUtil
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ReminderTodoActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var tabReminders: TextView
    private lateinit var tabTodos: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var tvEmpty: TextView
    private var tab = 0 // 0=提醒, 1=待办
    private val adapter = ListAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reminder_todo)
        db = AppDatabase.get(this)

        tabReminders = findViewById(R.id.tabReminders)
        tabTodos = findViewById(R.id.tabTodos)
        recycler = findViewById(R.id.recycler)
        tvEmpty = findViewById(R.id.tvEmpty)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnAddItem).setOnClickListener { showAddDialog() }
        tabReminders.setOnClickListener { switchTab(0) }
        tabTodos.setOnClickListener { switchTab(1) }

        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        lifecycleScope.launch {
            db.version.collectLatest { reload() }
        }
        switchTab(0)
    }

    private fun switchTab(idx: Int) {
        tab = idx
        val active = ThemeManager.accent()
        val inactive = resources.getColor(R.color.wx_text_secondary, theme)
        tabReminders.setTextColor(if (tab == 0) active else inactive)
        tabTodos.setTextColor(if (tab == 1) active else inactive)
        reload()
    }

    private fun reload() {
        if (tab == 0) {
            val list = db.getReminders()
            adapter.submitReminders(list)
            tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        } else {
            val list = db.getTodos()
            adapter.submitTodos(list)
            tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun showAddDialog() {
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }
        val etContent = EditText(this).apply {
            hint = if (tab == 0) "提醒内容（如：喝水 / 开会）" else "待办事项内容"
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
        }
        box.addView(etContent)
        var etTime: EditText? = null
        if (tab == 0) {
            etTime = EditText(this).apply {
                hint = "时间（如 +30m、+2h、20:30 或 2026-12-09 20:30）"
                setText("+30m")
                isSingleLine = true
                setBackgroundResource(R.drawable.bg_input_box)
                setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (10 * d).toInt()
                }
            }
            box.addView(etTime)
        }
        AlertDialog.Builder(this)
            .setTitle(if (tab == 0) "新建定时提醒" else "新建待办事项")
            .setView(box)
            .setPositiveButton("添加") { _, _ ->
                val txt = etContent.text.toString().trim()
                if (txt.isEmpty()) return@setPositiveButton
                if (tab == 0) {
                    val ts = SkillEngine.parseReminderTime(etTime?.text?.toString().orEmpty())
                    if (ts == null) {
                        Toast.makeText(this, "时间格式无法识别", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val ch = db.getAllCharacters().firstOrNull()
                    val saved = db.insertReminder(
                        ReminderItem(
                            characterId = ch?.id.orEmpty(),
                            characterName = ch?.name ?: "星语",
                            content = txt,
                            triggerAt = ts
                        )
                    )
                    SkillEngine.scheduleInProcessReminder(applicationContext, saved)
                } else {
                    db.insertTodo(TodoItem(content = txt))
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private inner class ListAdapter : RecyclerView.Adapter<VH>() {
        private var reminders: List<ReminderItem> = emptyList()
        private var todos: List<TodoItem> = emptyList()
        private var mode = 0

        fun submitReminders(list: List<ReminderItem>) {
            mode = 0; reminders = list; notifyDataSetChanged()
        }
        fun submitTodos(list: List<TodoItem>) {
            mode = 1; todos = list; notifyDataSetChanged()
        }

        override fun getItemCount() = if (mode == 0) reminders.size else todos.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val d = parent.resources.displayMetrics.density
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_panel_item)
                setPadding((12 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (8 * d).toInt()
                }
            }
            val cb = CheckBox(parent.context).apply { tag = "cb" }
            val col = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (6 * d).toInt()
                }
            }
            val tvMain = TextView(parent.context).apply {
                tag = "main"
                textSize = 15f
                setTextColor(parent.resources.getColor(R.color.wx_text_primary, parent.context.theme))
            }
            val tvSub = TextView(parent.context).apply {
                tag = "sub"
                textSize = 12f
                setTextColor(parent.resources.getColor(R.color.wx_text_secondary, parent.context.theme))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (2 * d).toInt()
                }
            }
            val btnDel = TextView(parent.context).apply {
                tag = "del"
                text = "删除"
                textSize = 12.5f
                setTextColor(parent.resources.getColor(R.color.wx_red, parent.context.theme))
                setPadding((10 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt())
            }
            col.addView(tvMain)
            col.addView(tvSub)
            row.addView(cb)
            row.addView(col)
            row.addView(btnDel)
            return VH(row)
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            h.cb.setOnCheckedChangeListener(null)
            if (mode == 0) {
                val r = reminders[pos]
                h.cb.isChecked = r.done
                h.tvMain.text = r.content
                h.tvMain.paintFlags = if (r.done) (h.tvMain.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG) else (h.tvMain.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv())
                val status = if (r.done) "已完成" else TimeUtil.formatFullTime(r.triggerAt)
                h.tvSub.text = "${r.characterName.ifBlank { "星语" }} · $status"
                h.tvSub.visibility = View.VISIBLE
                h.cb.setOnCheckedChangeListener { _, checked -> db.markReminderDone(r.id, checked) }
                h.btnDel.setOnClickListener { db.deleteReminder(r.id) }
            } else {
                val t = todos[pos]
                h.cb.isChecked = t.done
                h.tvMain.text = t.content
                h.tvMain.paintFlags = if (t.done) (h.tvMain.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG) else (h.tvMain.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv())
                h.tvSub.text = TimeUtil.formatFullTime(t.createdAt)
                h.tvSub.visibility = View.VISIBLE
                h.cb.setOnCheckedChangeListener { _, checked -> db.toggleTodo(t.id, checked) }
                h.btnDel.setOnClickListener { db.deleteTodo(t.id) }
            }
        }
    }

    private class VH(v: View) : RecyclerView.ViewHolder(v) {
        val cb: CheckBox = v.findViewWithTag("cb")
        val tvMain: TextView = v.findViewWithTag("main")
        val tvSub: TextView = v.findViewWithTag("sub")
        val btnDel: TextView = v.findViewWithTag("del")
    }
}
