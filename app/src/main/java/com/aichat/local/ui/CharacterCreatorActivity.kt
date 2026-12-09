package com.aichat.local.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.ai.LlmClient
import com.aichat.local.ai.LlmMessage
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import com.aichat.local.util.AvatarHelper
import com.aichat.local.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * AI 对话式角色卡创建助手：通过几轮问答收集用户想法，一键生成完整的角色卡设定并回填。
 */
class CharacterCreatorActivity : AppCompatActivity() {

    private data class Turn(val fromAssistant: Boolean, val text: String, val ts: Long = System.currentTimeMillis())

    private lateinit var db: AppDatabase
    private lateinit var tvTitle: TextView
    private lateinit var tvAssistantModel: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var etInput: EditText
    private lateinit var btnSend: TextView
    private lateinit var btnGenerate: TextView

    private val turns = mutableListOf<Turn>()
    private val adapter = Adapter()
    private var busy = false

    private val interviewSystemPrompt = """
你是「星语」App 的 AI 角色卡创作助手。你的任务是通过轻松、简短的多轮问答（共 3~4 轮），帮助用户构思一个鲜活、有辨识度的 AI 聊天角色。
规则：
1. 每次只提 1 个清晰、具体的问题，回复控制在 80 字以内，不要一次抛出一堆问题。
2. 依次了解：① 角色身份与性格特点；② 与用户的关系和故事背景；③ 说话风格、口头禅与回复习惯/禁忌。
3. 当收集到 3 轮左右有效信息后，简短总结要点，并提示用户“可以点击右上角「生成角色卡」，也可以继续补充细节”。
    """.trimIndent()

    private val generatePrompt = """
请根据以上全部对话内容，生成一张完整、可直接用于角色扮演聊天的角色卡。
严格只输出一个 JSON 对象，不要包含任何 markdown 代码块或额外解释：
{
  "name": "角色名称",
  "appearance": "详细的外貌与穿搭特征（发色发型、瞳色、体型、气质、常穿风格，用于生图保持长相一致，50~120字）",
  "systemPrompt": "详细的身份设定（身份、年龄/外貌印象、性格特质、内心动机、生活习惯等，150~350字）",
  "replyRules": "清晰的回复规则（口吻、语气词、字数与分段习惯、禁止跳戏/禁止列表等，80~200字）",
  "worldInfo": "世界观与背景设定（所处环境、共同经历或故事舞台，50~150字）",
  "userRelation": "与用户的关系（例如：合租室友、青梅竹马、专属心理陪伴师）",
  "greeting": "符合人设的自然开场白（20~80字）",
  "exampleDialogue": "2~3 组典型示例对话，格式为：\n用户：...\n角色：..."
}
    """.trimIndent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_character_creator)
        db = AppDatabase.get(this)

        tvTitle = findViewById(R.id.tvTitle)
        tvAssistantModel = findViewById(R.id.tvAssistantModel)
        recycler = findViewById(R.id.recycler)
        etInput = findViewById(R.id.etInput)
        btnSend = findViewById(R.id.btnSend)
        btnGenerate = findViewById(R.id.btnGenerate)

        recycler.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        recycler.adapter = adapter

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.rowAssistantModel).setOnClickListener { pickAssistantModel() }
        btnSend.setOnClickListener { sendAnswer() }
        btnGenerate.setOnClickListener { generateCard() }

        refreshModelLabel()

        turns.add(
            Turn(
                true,
                "你好！我是角色卡创作助手 ✨ 我会通过 3~4 个小问题帮你打造一个立体生动的新角色。\n\n第 1 个问题：你想创建一个什么样的角色？（比如名字、性别、职业身份或大致性格，随便说说就行）"
            )
        )
        adapter.notifyDataSetChanged()
    }

    private fun resolveAssistantLlm(): ProviderConfig? {
        return db.resolveProviderSpec(Prefs.creatorAssistantProviderId(), ProviderKind.LLM)
    }

    private fun refreshModelLabel() {
        val pid = Prefs.creatorAssistantProviderId()
        val p = resolveAssistantLlm()
        tvAssistantModel.text = when {
            p == null -> "未配置 LLM（请先在设置中配置）"
            pid.isBlank() -> "跟随全局默认 (${p.name} · ${p.model})"
            else -> "${p.name} (${p.model})"
        }
    }

    private fun pickAssistantModel() {
        val labels = mutableListOf("跟随全局默认 LLM")
        val ids = mutableListOf("")
        for ((spec, label) in db.listSelectableModels(ProviderKind.LLM)) {
            ids.add(spec)
            labels.add(label)
        }
        val cur = ids.indexOf(Prefs.creatorAssistantProviderId()).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("选择角色创建助手模型")
            .setSingleChoiceItems(labels.toTypedArray(), cur) { d, w ->
                Prefs.setCreatorAssistantProviderId(ids[w])
                refreshModelLabel()
                d.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun sendAnswer() {
        if (busy) return
        val txt = etInput.text.toString().trim()
        if (txt.isEmpty()) return
        val llm = resolveAssistantLlm()
        if (llm == null) {
            Toast.makeText(this, "请先在「我 → 设置 → AI 与模型」配置至少一个聊天模型", Toast.LENGTH_LONG).show()
            return
        }
        etInput.setText("")
        turns.add(Turn(false, txt))
        adapter.notifyItemInserted(turns.lastIndex)
        recycler.scrollToPosition(turns.lastIndex)

        setBusy(true, "助手正在思考...")
        lifecycleScope.launch {
            val msgs = mutableListOf(LlmMessage("system", interviewSystemPrompt))
            for (t in turns) {
                msgs.add(LlmMessage(if (t.fromAssistant) "assistant" else "user", t.text))
            }
            val res = withContext(Dispatchers.IO) { LlmClient.chat(llm, msgs, temperatureOverride = 0.7f, maxTokensOverride = 512) }
            setBusy(false, "AI 角色创建助手")
            res.onSuccess { reply ->
                turns.add(Turn(true, reply))
                adapter.notifyItemInserted(turns.lastIndex)
                recycler.scrollToPosition(turns.lastIndex)
            }.onFailure { err ->
                Toast.makeText(this@CharacterCreatorActivity, "助手回复失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun generateCard() {
        if (busy) return
        if (turns.none { !it.fromAssistant }) {
            Toast.makeText(this, "请先至少回答 1 个问题再生成角色卡", Toast.LENGTH_SHORT).show()
            return
        }
        val llm = resolveAssistantLlm()
        if (llm == null) {
            Toast.makeText(this, "请先配置至少一个聊天模型 (LLM)", Toast.LENGTH_LONG).show()
            return
        }
        setBusy(true, "正在生成角色卡...")
        lifecycleScope.launch {
            val transcript = buildString {
                for (t in turns) {
                    append(if (t.fromAssistant) "助手：" else "用户：").append(t.text).append("\n")
                }
            }
            val msgs = listOf(
                LlmMessage("system", "你是专业的 AI 角色卡编剧，擅长把用户的口语描述整理成高质量、结构化的角色设定 JSON。"),
                LlmMessage("user", "【对话记录】\n$transcript\n\n$generatePrompt")
            )
            val res = withContext(Dispatchers.IO) { LlmClient.chat(llm, msgs, temperatureOverride = 0.6f, maxTokensOverride = 1800) }
            setBusy(false, "AI 角色创建助手")
            res.onSuccess { raw ->
                try {
                    val start = raw.indexOf('{')
                    val end = raw.lastIndexOf('}')
                    if (start < 0 || end <= start) throw IllegalArgumentException("模型未返回有效 JSON")
                    val obj = JSONObject(raw.substring(start, end + 1))
                    val data = Intent().apply {
                        putExtra("name", obj.optString("name", "").trim())
                        putExtra("appearance", obj.optString("appearance", "").trim())
                        putExtra("systemPrompt", obj.optString("systemPrompt", "").trim())
                        putExtra("replyRules", obj.optString("replyRules", "").trim())
                        putExtra("worldInfo", obj.optString("worldInfo", "").trim())
                        putExtra("userRelation", obj.optString("userRelation", "").trim())
                        putExtra("greeting", obj.optString("greeting", "").trim())
                        putExtra("exampleDialogue", obj.optString("exampleDialogue", "").trim())
                    }
                    setResult(Activity.RESULT_OK, data)
                    Toast.makeText(this@CharacterCreatorActivity, "角色卡已生成并回填", Toast.LENGTH_SHORT).show()
                    finish()
                } catch (e: Exception) {
                    Toast.makeText(this@CharacterCreatorActivity, "解析生成结果失败：${e.message}", Toast.LENGTH_LONG).show()
                }
            }.onFailure { err ->
                Toast.makeText(this@CharacterCreatorActivity, "生成失败：${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun setBusy(b: Boolean, title: String) {
        busy = b
        tvTitle.text = title
        btnSend.isEnabled = !b
        btnGenerate.isEnabled = !b
    }

    private inner class Adapter : RecyclerView.Adapter<VH>() {
        override fun getItemViewType(pos: Int) = if (turns[pos].fromAssistant) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val layout = if (viewType == 0) R.layout.item_msg_other else R.layout.item_msg_self
            return VH(LayoutInflater.from(parent.context).inflate(layout, parent, false))
        }
        override fun getItemCount() = turns.size
        override fun onBindViewHolder(h: VH, pos: Int) {
            val t = turns[pos]
            if (t.fromAssistant) {
                AvatarHelper.load(h.avatar, "creator_bot", "助", null)
            } else {
                AvatarHelper.load(h.avatar, "me", Prefs.myName(), Prefs.myAvatar())
            }
            h.msgText.text = t.text
        }
    }

    private class VH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: ImageView = v.findViewById(R.id.avatar)
        val msgText: TextView = v.findViewById(R.id.msgText)
    }
}
