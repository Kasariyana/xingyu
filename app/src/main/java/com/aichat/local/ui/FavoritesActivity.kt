package com.aichat.local.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.FavoriteItem
import com.aichat.local.model.MsgKind
import com.aichat.local.util.TimeUtil

class FavoritesActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var tvEmpty: TextView
    private val allFavs = mutableListOf<FavoriteItem>()
    private val shownFavs = mutableListOf<FavoriteItem>()
    private val adapter = FavAdapter()
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_favorites)
        db = AppDatabase.get(this)
        tvEmpty = findViewById(R.id.tvEmpty)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        val rv = findViewById<RecyclerView>(R.id.recycler)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        findViewById<EditText>(R.id.etSearchFav).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                query = s?.toString()?.trim().orEmpty()
                applyFilter()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        reload()
    }

    private fun reload() {
        allFavs.clear()
        allFavs.addAll(db.getFavorites())
        applyFilter()
    }

    private fun applyFilter() {
        shownFavs.clear()
        val q = query.lowercase()
        shownFavs.addAll(allFavs.filter {
            q.isEmpty() || it.text.lowercase().contains(q) || it.senderName.lowercase().contains(q) || it.characterName.lowercase().contains(q)
        })
        tvEmpty.visibility = if (shownFavs.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private inner class FavAdapter : RecyclerView.Adapter<VH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_memory, parent, false))

        override fun getItemCount() = shownFavs.size

        override fun onBindViewHolder(h: VH, pos: Int) {
            val f = shownFavs[pos]
            h.meta.text = f.senderName
            h.ret.text = TimeUtil.formatFullTime(f.createdAt)
            h.content.text = when (f.kind) {
                MsgKind.IMAGE -> "[图片] ${f.text}"
                MsgKind.VOICE -> "[语音] ${f.text}"
                else -> f.text
            }
            h.sub.text = "来自与「${f.characterName}」的聊天"
            h.itemView.setOnClickListener {
                if (f.kind == MsgKind.IMAGE && !f.mediaPath.isNullOrBlank()) {
                    startActivity(Intent(this@FavoritesActivity, ImageViewerActivity::class.java).putExtra("path", f.mediaPath))
                } else {
                    ModernSheet.showActionMenu(
                        this@FavoritesActivity,
                        title = f.senderName,
                        items = arrayOf("复制内容", "删除收藏"),
                        destructiveIndices = setOf(1)
                    ) { w ->
                        if (w == 0) {
                            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("fav", f.text))
                            Toast.makeText(this@FavoritesActivity, "已复制", Toast.LENGTH_SHORT).show()
                        } else {
                            db.deleteFavorite(f.id)
                            reload()
                        }
                    }
                }
            }
            h.itemView.setOnLongClickListener {
                ModernSheet.showConfirm(
                    this@FavoritesActivity,
                    title = "删除收藏",
                    message = "删除这条收藏？",
                    positiveText = "删除",
                    destructive = true
                ) {
                    db.deleteFavorite(f.id)
                    reload()
                }
                true
            }
        }
    }

    private class VH(v: View) : RecyclerView.ViewHolder(v) {
        val meta: TextView = v.findViewById(R.id.tvMeta)
        val ret: TextView = v.findViewById(R.id.tvRetention)
        val content: TextView = v.findViewById(R.id.tvContent)
        val sub: TextView = v.findViewById(R.id.tvKeywords)
    }
}
