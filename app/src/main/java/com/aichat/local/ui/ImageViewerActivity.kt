package com.aichat.local.ui

import android.app.Dialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.util.TimeUtil
import com.bumptech.glide.Glide
import java.io.File

/**
 * 沉浸式图片查看页：
 * - 双指缩放 / 双击放大还原 / 拖拽查看
 * - 右下角极简白色三点图标，点击弹出仿聊天「+」面板风格的底部操作菜单：
 *   1. 保存到本地
 *   2. 定位聊天位置
 *   3. 会话全部图片（3 列缩略图画廊，点击无缝切换大图）
 */
class ImageViewerActivity : AppCompatActivity() {

    private var chromeVisible = true
    private var currentPath: String = ""
    private var characterId: String? = null
    private var currentMsgId: Long = -1L

    private lateinit var photo: ZoomImageView
    private lateinit var topBar: View
    private lateinit var tvInfo: TextView
    private lateinit var btnMore: ImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#0D0F14")
        window.navigationBarColor = Color.parseColor("#0D0F14")
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        setContentView(R.layout.activity_image_viewer)

        currentPath = intent.getStringExtra("path") ?: run { finish(); return }
        characterId = intent.getStringExtra("characterId")
        currentMsgId = intent.getLongExtra("msgId", -1L)

        photo = findViewById(R.id.photoView)
        topBar = findViewById(R.id.viewerTopBar)
        tvInfo = findViewById(R.id.tvImageInfo)
        btnMore = findViewById(R.id.btnViewerMore)
        val btnClose = findViewById<ImageView>(R.id.btnClose)

        btnClose.setColorFilter(Color.WHITE)
        btnMore.setColorFilter(Color.WHITE)

        if (!bindImage(currentPath)) {
            Toast.makeText(this, "图片文件不存在", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        photo.onSingleTap = {
            chromeVisible = !chromeVisible
            val targetAlpha = if (chromeVisible) 1f else 0f
            if (chromeVisible) {
                topBar.visibility = View.VISIBLE
                btnMore.visibility = View.VISIBLE
            }
            topBar.animate().alpha(targetAlpha).setDuration(180).withEndAction {
                if (!chromeVisible) topBar.visibility = View.GONE
            }.start()
            btnMore.animate().alpha(targetAlpha).setDuration(180).withEndAction {
                if (!chromeVisible) btnMore.visibility = View.GONE
            }.start()
        }

        btnClose.setOnClickListener { finish() }
        btnMore.setOnClickListener { showActionSheet() }
    }

    private fun bindImage(path: String): Boolean {
        if (path.startsWith("http://") || path.startsWith("https://")) {
            currentPath = path
            tvInfo.text = "网络图片"
            photo.resetZoom()
            Glide.with(this).load(path).into(photo)
            return true
        }
        val srcFile = File(path)
        if (!srcFile.exists()) return false
        currentPath = path
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        val infoParts = mutableListOf<String>()
        if (opts.outWidth > 0 && opts.outHeight > 0) infoParts.add("${opts.outWidth} × ${opts.outHeight}")
        infoParts.add(TimeUtil.formatSize(srcFile.length()))
        tvInfo.text = infoParts.joinToString("  ·  ")
        photo.resetZoom()
        Glide.with(this).load(srcFile).into(photo)
        return true
    }

    /**
     * 底部弹出仿聊天「+」面板风格的现代圆角网格菜单：
     * 保存到本地 / 定位聊天位置 / 会话全部图片
     */
    private fun showActionSheet() {
        val d = resources.displayMetrics.density
        val sheetBg = ContextCompat.getColor(this, R.color.wx_input_bar_bg)
        val itemBg = ContextCompat.getColor(this, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)
        val iconTint = ContextCompat.getColor(this, R.color.wx_icon_tint)
        val dividerColor = ContextCompat.getColor(this, R.color.wx_divider)

        val dlg = Dialog(this)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(sheetBg)
                cornerRadii = floatArrayOf(20 * d, 20 * d, 20 * d, 20 * d, 0f, 0f, 0f, 0f)
            }
            setPadding(0, (10 * d).toInt(), 0, (16 * d).toInt())
        }

        // 顶部柔和拉条
        val handle = View(this).apply {
            background = GradientDrawable().apply {
                setColor(dividerColor)
                cornerRadius = 2 * d
            }
            layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (4 * d).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = (14 * d).toInt()
            }
        }
        root.addView(handle)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding((16 * d).toInt(), (4 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
        }

        fun addGridAction(iconRes: Int, label: String, onClick: () -> Unit) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    dlg.dismiss()
                    onClick()
                }
            }
            val tile = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams((58 * d).toInt(), (58 * d).toInt())
                background = GradientDrawable().apply {
                    setColor(itemBg)
                    cornerRadius = 14 * d
                }
            }
            val iv = ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(iconTint)
                layoutParams = FrameLayout.LayoutParams((26 * d).toInt(), (26 * d).toInt(), Gravity.CENTER)
            }
            tile.addView(iv)
            val tv = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(textSecondary)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (8 * d).toInt() }
            }
            col.addView(tile)
            col.addView(tv)
            row.addView(col)
        }

        // 1. 保存到本地
        addGridAction(R.drawable.ic_save_local, "保存到本地") { saveCurrentToGallery() }

        // 2. 定位聊天位置（若有聊天上下文）
        val cid = characterId
        if (!cid.isNullOrBlank() && currentMsgId > 0L) {
            addGridAction(R.drawable.ic_locate_chat, "定位聊天位置") {
                val i = Intent(this, ChatActivity::class.java).apply {
                    putExtra("characterId", cid)
                    putExtra("jumpMsgId", currentMsgId)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(i)
                finish()
            }
        }

        // 3. 当前会话中所有图片（若有聊天上下文）
        if (!cid.isNullOrBlank()) {
            addGridAction(R.drawable.ic_album, "会话所有图片") { showSessionImagesGallery(cid) }
        }

        root.addView(row)

        // 分割线 + 取消按钮
        root.addView(View(this).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.6f * d).toInt().coerceAtLeast(1))
        })
        root.addView(TextView(this).apply {
            text = "取消"
            textSize = 15f
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (48 * d).toInt())
            setOnClickListener { dlg.dismiss() }
        })

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    private fun saveCurrentToGallery() {
        val srcFile = File(currentPath)
        if (!srcFile.exists()) {
            Toast.makeText(this, "图片文件不存在", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "xingyu_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/XingYu")
                }
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { out ->
                    srcFile.inputStream().use { it.copyTo(out) }
                }
                Toast.makeText(this, "已保存到本地相册", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "保存失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 显示当前会话中所有图片的 3 列网格画廊，点击即可无缝切换查看
     */
    private fun showSessionImagesGallery(cid: String) {
        val imgs = AppDatabase.get(this).getMessages(cid, 800)
            .filter { it.kind == MsgKind.IMAGE && !it.mediaPath.isNullOrBlank() && File(it.mediaPath!!).exists() }
            .reversed()
        if (imgs.isEmpty()) {
            Toast.makeText(this, "当前会话暂无图片", Toast.LENGTH_SHORT).show()
            return
        }

        val d = resources.displayMetrics.density
        val accent = ThemeManager.accent()
        val sheetBg = ContextCompat.getColor(this, R.color.wx_surface)
        val textPrimary = ContextCompat.getColor(this, R.color.wx_text_primary)
        val textSecondary = ContextCompat.getColor(this, R.color.wx_text_secondary)

        val dlg = Dialog(this)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(sheetBg)
                cornerRadii = floatArrayOf(20 * d, 20 * d, 20 * d, 20 * d, 0f, 0f, 0f, 0f)
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((18 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
        }
        header.addView(TextView(this).apply {
            text = "当前会话图片（${imgs.size}）"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(this).apply {
            text = "关闭"
            textSize = 14f
            setTextColor(textSecondary)
            setPadding((8 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt())
            setOnClickListener { dlg.dismiss() }
        })
        root.addView(header)

        val rv = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@ImageViewerActivity, 3)
            setPadding((8 * d).toInt(), 0, (8 * d).toInt(), (16 * d).toInt())
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.62f).toInt()
            )
        }
        rv.adapter = object : RecyclerView.Adapter<GalleryVH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GalleryVH {
                val cellSize = (resources.displayMetrics.widthPixels - (16 * d).toInt()) / 3
                val box = FrameLayout(parent.context).apply {
                    layoutParams = ViewGroup.LayoutParams(cellSize, cellSize)
                    setPadding((3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt())
                }
                val iv = ImageView(parent.context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                val border = View(parent.context).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    background = GradientDrawable().apply {
                        setColor(Color.TRANSPARENT)
                        setStroke((2.5f * d).toInt(), accent)
                    }
                }
                box.addView(iv)
                box.addView(border)
                return GalleryVH(box, iv, border)
            }

            override fun getItemCount() = imgs.size

            override fun onBindViewHolder(h: GalleryVH, pos: Int) {
                val msg: ChatMsg = imgs[pos]
                val p = msg.mediaPath ?: return
                Glide.with(h.iv).load(File(p)).into(h.iv)
                h.border.visibility = if (p == currentPath) View.VISIBLE else View.GONE
                h.itemView.setOnClickListener {
                    currentMsgId = msg.id
                    bindImage(p)
                    dlg.dismiss()
                }
            }
        }
        root.addView(rv)

        dlg.setContentView(root)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dlg.show()
    }

    private class GalleryVH(v: View, val iv: ImageView, val border: View) : RecyclerView.ViewHolder(v)
}
