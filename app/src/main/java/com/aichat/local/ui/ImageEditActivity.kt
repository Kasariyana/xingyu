package com.aichat.local.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.aichat.local.R
import java.io.File
import java.io.FileOutputStream

/**
 * 仿微信图片预览与编辑页：
 * - MODE_CHAT: 默认进入预览态（左下角「编辑」，右下角「发送」），点击「编辑」后展开 5 个白色小图标工具栏 + 右下角「发送」
 * - MODE_AVATAR: 自动进入 1:1 可拖动缩放裁剪（左下「取消」，右下「完成」）
 */
class ImageEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_URI = "uri"
        const val EXTRA_PATH = "path"
        const val EXTRA_MODE = "mode"
        const val EXTRA_OUT_PATH = "out_path"
        const val MODE_AVATAR = "avatar"
        const val MODE_CHAT = "chat"
    }

    private lateinit var editView: ImageEditView
    private lateinit var colorBar: LinearLayout
    private lateinit var previewBottomBar: View
    private lateinit var editBottomBar: View
    private lateinit var avatarBottomBar: View
    private lateinit var btnIconBrush: ImageView

    private var mode = MODE_CHAT
    private var inEditMode = false
    private var selectedColor: Int = Color.parseColor("#FA5151")

    private val palette = intArrayOf(
        Color.parseColor("#FA5151"),
        Color.parseColor("#FFC300"),
        Color.parseColor("#07C160"),
        Color.parseColor("#10AEFF"),
        Color.parseColor("#A855F7"),
        Color.WHITE,
        Color.parseColor("#191919")
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        setContentView(R.layout.activity_image_edit)

        editView = findViewById(R.id.editView)
        colorBar = findViewById(R.id.colorBar)
        previewBottomBar = findViewById(R.id.previewBottomBar)
        editBottomBar = findViewById(R.id.editBottomBar)
        avatarBottomBar = findViewById(R.id.avatarBottomBar)
        btnIconBrush = findViewById(R.id.btnIconBrush)

        val btnBackTop = findViewById<ImageView>(R.id.btnBackTop)
        btnBackTop.setColorFilter(Color.WHITE)

        val btnSendPreview = findViewById<TextView>(R.id.btnSendPreview)
        val btnSendEdit = findViewById<TextView>(R.id.btnSendEdit)
        val btnConfirmAvatar = findViewById<TextView>(R.id.btnConfirmAvatar)
        ThemeManager.applyPrimaryButton(btnSendPreview, 6f)
        ThemeManager.applyPrimaryButton(btnSendEdit, 6f)
        ThemeManager.applyPrimaryButton(btnConfirmAvatar, 6f)

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_CHAT
        val bmp = loadInputBitmap()
        if (bmp == null) {
            Toast.makeText(this, "无法读取图片", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        editView.setBitmap(bmp)

        if (mode == MODE_AVATAR) {
            // 头像模式：自动 1:1 可拖动缩放裁剪
            editView.cropSquareEnabled = true
            previewBottomBar.visibility = View.GONE
            editBottomBar.visibility = View.GONE
            avatarBottomBar.visibility = View.VISIBLE
            btnBackTop.setOnClickListener { finish() }
            findViewById<View>(R.id.btnCancelAvatar).setOnClickListener { finish() }
            btnConfirmAvatar.setOnClickListener { saveAndReturn() }
        } else {
            // 普通图片模式：先预览（左下编辑、右下发送），点编辑再进 5 图标编辑态
            editView.cropSquareEnabled = false
            editView.doodleColor = selectedColor
            setupColorBar()
            showPreviewMode()

            btnBackTop.setOnClickListener {
                if (inEditMode) {
                    editView.doodleEnabled = false
                    colorBar.visibility = View.GONE
                    btnIconBrush.clearColorFilter()
                    showPreviewMode()
                } else {
                    finish()
                }
            }
            findViewById<View>(R.id.btnEnterEdit).setOnClickListener { showEditMode() }
            btnSendPreview.setOnClickListener { saveAndReturn() }
            btnSendEdit.setOnClickListener { saveAndReturn() }

            // 5 个简洁白色小图标工具
            btnIconBrush.setOnClickListener {
                editView.doodleEnabled = !editView.doodleEnabled
                colorBar.visibility = if (editView.doodleEnabled) View.VISIBLE else View.GONE
                if (editView.doodleEnabled) {
                    btnIconBrush.setColorFilter(ThemeManager.accent())
                } else {
                    btnIconBrush.clearColorFilter()
                }
            }
            findViewById<View>(R.id.btnIconUndo).setOnClickListener { editView.undoStroke() }
            findViewById<View>(R.id.btnIconRotate).setOnClickListener { editView.rotate90() }
            findViewById<View>(R.id.btnIconFlip).setOnClickListener { editView.flipHorizontal() }
            findViewById<View>(R.id.btnIconReset).setOnClickListener {
                editView.resetAll()
                editView.doodleEnabled = false
                colorBar.visibility = View.GONE
                btnIconBrush.clearColorFilter()
            }
        }
    }

    private fun showPreviewMode() {
        inEditMode = false
        previewBottomBar.visibility = View.VISIBLE
        editBottomBar.visibility = View.GONE
        avatarBottomBar.visibility = View.GONE
    }

    private fun showEditMode() {
        inEditMode = true
        previewBottomBar.visibility = View.GONE
        editBottomBar.visibility = View.VISIBLE
        avatarBottomBar.visibility = View.GONE
    }

    private fun setupColorBar() {
        colorBar.removeAllViews()
        val d = resources.displayMetrics.density
        palette.forEachIndexed { idx, c ->
            val selected = c == selectedColor
            val s = if (selected) (24 * d).toInt() else (20 * d).toInt()
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    val strokeW = if (selected) (2.5f * d).toInt() else (1.5f * d).toInt()
                    setStroke(strokeW, if (selected) Color.WHITE else Color.parseColor("#AAFFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(s, s).apply {
                    if (idx < palette.lastIndex) marginEnd = (14 * d).toInt()
                    gravity = Gravity.CENTER_VERTICAL
                }
                setOnClickListener {
                    selectedColor = c
                    editView.doodleColor = c
                    setupColorBar()
                }
            }
            colorBar.addView(dot)
        }
    }

    private fun loadInputBitmap(): Bitmap? {
        return try {
            val uriStr = intent.getStringExtra(EXTRA_URI)
            val path = intent.getStringExtra(EXTRA_PATH)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (!uriStr.isNullOrBlank()) {
                val uri = Uri.parse(uriStr)
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                opts.inSampleSize = calcSampleSize(opts.outWidth, opts.outHeight, 2048)
                opts.inJustDecodeBounds = false
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            } else if (!path.isNullOrBlank() && File(path).exists()) {
                BitmapFactory.decodeFile(path, opts)
                opts.inSampleSize = calcSampleSize(opts.outWidth, opts.outHeight, 2048)
                opts.inJustDecodeBounds = false
                BitmapFactory.decodeFile(path, opts)
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun calcSampleSize(w: Int, h: Int, maxDim: Int): Int {
        var s = 1
        while (w / s > maxDim || h / s > maxDim) s *= 2
        return s
    }

    private fun saveAndReturn() {
        val outBmp = editView.exportResult() ?: return
        try {
            val subDir = if (mode == MODE_AVATAR) "avatars" else "media/images"
            val dir = File(filesDir, subDir).apply { mkdirs() }
            val outFile = File(dir, "${mode}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                outBmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_OUT_PATH, outFile.absolutePath))
            finish()
        } catch (e: Exception) {
            Toast.makeText(this, "保存图片失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
