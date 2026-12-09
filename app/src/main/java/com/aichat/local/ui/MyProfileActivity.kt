package com.aichat.local.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.aichat.local.R
import com.aichat.local.data.Prefs
import com.aichat.local.util.AvatarHelper
import java.io.File

/**
 * 微信风格个人名片页：点击聊天页自己头像或「我」页顶部资料卡片进入。
 */
class MyProfileActivity : AppCompatActivity() {

    private lateinit var ivAvatar: ImageView
    private lateinit var tvName: TextView
    private lateinit var tvBio: TextView
    private lateinit var tvRowName: TextView
    private lateinit var tvRowBio: TextView

    private val cropAvatar = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val out = res.data?.getStringExtra(ImageEditActivity.EXTRA_OUT_PATH)
            if (!out.isNullOrBlank()) {
                Prefs.setMyAvatar(out)
                refresh()
            }
        }
    }

    private val pickAvatar = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        cropAvatar.launch(
            Intent(this, ImageEditActivity::class.java)
                .putExtra(ImageEditActivity.EXTRA_URI, uri.toString())
                .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_AVATAR)
        )
    }

    private val editCover = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val out = res.data?.getStringExtra(ImageEditActivity.EXTRA_OUT_PATH)
            if (!out.isNullOrBlank()) {
                Prefs.setMomentsCoverPath(out)
                Toast.makeText(this, "已更换星圈封面", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickCover = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        editCover.launch(
            Intent(this, ImageEditActivity::class.java)
                .putExtra(ImageEditActivity.EXTRA_URI, uri.toString())
                .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_AVATAR)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_my_profile)

        ivAvatar = findViewById(R.id.ivAvatar)
        tvName = findViewById(R.id.tvName)
        tvBio = findViewById(R.id.tvBio)
        tvRowName = findViewById(R.id.tvRowName)
        tvRowBio = findViewById(R.id.tvRowBio)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        ivAvatar.setOnClickListener {
            val path = Prefs.myAvatar()
            if (!path.isNullOrBlank() && File(path).exists()) {
                startActivity(Intent(this, ImageViewerActivity::class.java).putExtra("path", path))
            } else {
                pickAvatar.launch("image/*")
            }
        }
        findViewById<View>(R.id.rowAvatar).setOnClickListener { pickAvatar.launch("image/*") }
        findViewById<View>(R.id.rowName).setOnClickListener { showEditNameDialog() }
        findViewById<View>(R.id.rowBio).setOnClickListener { showEditBioDialog() }
        findViewById<View>(R.id.rowCover).setOnClickListener { pickCover.launch("image/*") }
        findViewById<View>(R.id.rowMoments).setOnClickListener {
            startActivity(Intent(this, MomentsActivity::class.java))
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val name = Prefs.myName()
        val bio = Prefs.myBio()
        AvatarHelper.load(ivAvatar, "me", name, Prefs.myAvatar(), 8)
        tvName.text = name
        tvRowName.text = name
        tvBio.text = if (bio.isNotBlank()) bio else "未填写个性签名"
        tvRowBio.text = if (bio.isNotBlank()) bio else "未填写"
    }

    private fun showEditNameDialog() {
        val d = resources.displayMetrics.density
        val et = EditText(this).apply {
            setText(Prefs.myName())
            hint = "输入你的名字"
            isSingleLine = true
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        }
        val wrap = android.widget.FrameLayout(this).apply {
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("修改名字")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) {
                    Prefs.setMyName(n)
                    refresh()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showEditBioDialog() {
        val d = resources.displayMetrics.density
        val et = EditText(this).apply {
            setText(Prefs.myBio())
            hint = "写一句个性签名..."
            maxLines = 3
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        }
        val wrap = android.widget.FrameLayout(this).apply {
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
            addView(et)
        }
        AlertDialog.Builder(this)
            .setTitle("个性签名")
            .setView(wrap)
            .setPositiveButton("保存") { _, _ ->
                Prefs.setMyBio(et.text.toString().trim())
                refresh()
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
