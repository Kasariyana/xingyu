package com.aichat.local.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.MomentPost
import com.aichat.local.util.TimeUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

/**
 * 角色朋友圈管理页：查看、手动编辑文案/配图、删除该角色发布过的朋友圈。
 */
class MomentsManageActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var charId: String
    private lateinit var recycler: RecyclerView
    private lateinit var tvEmpty: TextView
    private val adapter = ManageAdapter()

    private var editingImagePath: String? = null
    private var editingPreviewIv: ImageView? = null
    private var editingRemoveBtn: View? = null

    private val editPickedImage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val out = res.data?.getStringExtra(ImageEditActivity.EXTRA_OUT_PATH)
            if (!out.isNullOrBlank()) {
                editingImagePath = out
                editingPreviewIv?.let { iv ->
                    iv.visibility = View.VISIBLE
                    Glide.with(iv).load(File(out)).transform(RoundedCorners(14)).into(iv)
                }
                editingRemoveBtn?.visibility = View.VISIBLE
            }
        }
    }

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            editPickedImage.launch(
                Intent(this, ImageEditActivity::class.java)
                    .putExtra(ImageEditActivity.EXTRA_URI, uri.toString())
                    .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_CHAT)
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_moments_manage)
        db = AppDatabase.get(this)
        charId = intent.getStringExtra("characterId") ?: run { finish(); return }

        val ch = db.getCharacter(charId)
        findViewById<TextView>(R.id.tvTitle).text = if (ch != null) "${ch.name} · 星圈管理" else "星圈管理"
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        recycler = findViewById(R.id.recycler)
        tvEmpty = findViewById(R.id.tvEmpty)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        lifecycleScope.launch {
            db.version.collectLatest { reload() }
        }
        reload()
    }

    private fun reload() {
        val list = db.getMomentsByAuthor(charId, 200)
        adapter.submit(list)
        tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun showEditDialog(post: MomentPost) {
        editingImagePath = post.imagePath
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }
        val et = EditText(this).apply {
            setText(post.text)
            hint = "星圈文案..."
            minLines = 3
            gravity = Gravity.TOP
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
        }
        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams((112 * d).toInt(), (112 * d).toInt()).apply { topMargin = (12 * d).toInt() }
            scaleType = ImageView.ScaleType.CENTER_CROP
            if (!post.imagePath.isNullOrBlank() && File(post.imagePath).exists()) {
                visibility = View.VISIBLE
                Glide.with(this).load(File(post.imagePath)).transform(RoundedCorners(14)).into(this)
            } else {
                visibility = View.GONE
            }
        }
        editingPreviewIv = iv

        val imgActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = (10 * d).toInt()
            }
        }
        val btnReplace = TextView(this).apply {
            text = if (post.imagePath.isNullOrBlank()) "+ 添加配图" else "更换配图"
            textSize = 13.5f
            setTextColor(ThemeManager.accent())
            setPadding(0, (4 * d).toInt(), (18 * d).toInt(), (4 * d).toInt())
            setOnClickListener { pickImage.launch("image/*") }
        }
        val btnRemoveImg = TextView(this).apply {
            text = "移除配图"
            textSize = 13.5f
            setTextColor(resources.getColor(R.color.wx_red, theme))
            setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
            visibility = if (!post.imagePath.isNullOrBlank()) View.VISIBLE else View.GONE
            setOnClickListener {
                editingImagePath = null
                iv.visibility = View.GONE
                visibility = View.GONE
            }
        }
        editingRemoveBtn = btnRemoveImg
        imgActions.addView(btnReplace)
        imgActions.addView(btnRemoveImg)

        box.addView(et)
        box.addView(iv)
        box.addView(imgActions)

        AlertDialog.Builder(this)
            .setTitle("编辑星圈动态")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                val newText = et.text.toString().trim()
                if (newText.isEmpty() && editingImagePath.isNullOrBlank()) {
                    Toast.makeText(this, "文案和配图不能同时为空", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                db.updateMoment(post.id, newText, editingImagePath)
                Toast.makeText(this, "已更新星圈动态", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private inner class ManageAdapter : RecyclerView.Adapter<ManageVH>() {
        private var items: List<MomentPost> = emptyList()
        fun submit(list: List<MomentPost>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ManageVH {
            val d = parent.resources.displayMetrics.density
            val card = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_panel_item)
                setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = (10 * d).toInt()
                }
            }
            val tvMeta = TextView(parent.context).apply {
                tag = "meta"
                textSize = 12f
                setTextColor(parent.resources.getColor(R.color.wx_text_hint, parent.context.theme))
            }
            val tvText = TextView(parent.context).apply {
                tag = "text"
                textSize = 15f
                setTextColor(parent.resources.getColor(R.color.wx_text_primary, parent.context.theme))
                setLineSpacing(0f, 1.2f)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (6 * d).toInt()
                }
            }
            val ivPhoto = ImageView(parent.context).apply {
                tag = "photo"
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams((132 * d).toInt(), (132 * d).toInt()).apply {
                    topMargin = (8 * d).toInt()
                }
            }
            val actionRow = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = (10 * d).toInt()
                }
            }
            val btnEdit = TextView(parent.context).apply {
                tag = "edit"
                text = "编辑"
                textSize = 13f
                setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
            }
            val btnDelete = TextView(parent.context).apply {
                tag = "delete"
                text = "删除"
                textSize = 13f
                setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = (10 * d).toInt()
                }
            }
            actionRow.addView(btnEdit)
            actionRow.addView(btnDelete)

            card.addView(tvMeta)
            card.addView(tvText)
            card.addView(ivPhoto)
            card.addView(actionRow)
            return ManageVH(card)
        }

        override fun onBindViewHolder(holder: ManageVH, position: Int) {
            val post = items[position]
            val d = resources.displayMetrics.density
            val commentCount = db.getMomentComments(post.id).size
            holder.tvMeta.text = "${TimeUtil.formatFullTime(post.createdAt)}  ·  ${post.likes.size} 赞  ·  $commentCount 评论"
            holder.tvText.visibility = if (post.text.isNotBlank()) View.VISIBLE else View.GONE
            holder.tvText.text = post.text

            val img = post.imagePath
            if (!img.isNullOrBlank() && File(img).exists()) {
                holder.ivPhoto.visibility = View.VISIBLE
                Glide.with(holder.ivPhoto).load(File(img)).transform(RoundedCorners((8 * d).toInt())).into(holder.ivPhoto)
                holder.ivPhoto.setOnClickListener {
                    startActivity(Intent(this@MomentsManageActivity, ImageViewerActivity::class.java).putExtra("path", img))
                }
            } else {
                holder.ivPhoto.visibility = View.GONE
            }

            val accent = ThemeManager.accent()
            holder.btnEdit.setTextColor(accent)
            holder.btnEdit.background = GradientDrawable().apply {
                cornerRadius = 16 * d
                setColor(Color.argb(24, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
            holder.btnEdit.setOnClickListener { showEditDialog(post) }

            val red = resources.getColor(R.color.wx_red, theme)
            holder.btnDelete.setTextColor(red)
            holder.btnDelete.background = GradientDrawable().apply {
                cornerRadius = 16 * d
                setColor(Color.argb(24, Color.red(red), Color.green(red), Color.blue(red)))
            }
            holder.btnDelete.setOnClickListener {
                AlertDialog.Builder(this@MomentsManageActivity)
                    .setTitle("删除星圈动态")
                    .setMessage("确定删除这条星圈动态及所有评论吗？")
                    .setPositiveButton("删除") { _, _ ->
                        db.deleteMoment(post.id)
                        Toast.makeText(this@MomentsManageActivity, "已删除", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
    }

    private class ManageVH(v: View) : RecyclerView.ViewHolder(v) {
        val tvMeta: TextView = v.findViewWithTag("meta")
        val tvText: TextView = v.findViewWithTag("text")
        val ivPhoto: ImageView = v.findViewWithTag("photo")
        val btnEdit: TextView = v.findViewWithTag("edit")
        val btnDelete: TextView = v.findViewWithTag("delete")
    }
}
