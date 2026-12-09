package com.aichat.local.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.aichat.local.R
import com.aichat.local.data.Prefs
import com.aichat.local.util.AvatarHelper

class MeFragment : Fragment() {

    private lateinit var meAvatar: ImageView
    private lateinit var meName: TextView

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
            Intent(requireContext(), ImageEditActivity::class.java)
                .putExtra(ImageEditActivity.EXTRA_URI, uri.toString())
                .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_AVATAR)
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_me, container, false)
        meAvatar = v.findViewById(R.id.meAvatar)
        meName = v.findViewById(R.id.meName)

        v.findViewById<View>(R.id.meProfileRow).setOnClickListener {
            startActivity(Intent(requireContext(), MyProfileActivity::class.java))
        }
        v.findViewById<View>(R.id.rowServices).setOnClickListener {
            startActivity(Intent(requireContext(), ServicesActivity::class.java))
        }
        v.findViewById<View>(R.id.rowSettings).setOnClickListener {
            startActivity(Intent(requireContext(), SettingsActivity::class.java))
        }
        return v
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        if (!isAdded) return
        meName.text = Prefs.myName()
        AvatarHelper.load(meAvatar, "me", Prefs.myName(), Prefs.myAvatar(), 8)
    }

    private fun showEditProfileDialog() {
        val options = arrayOf("修改我的昵称", "更换我的头像")
        AlertDialog.Builder(requireContext())
            .setTitle("个人资料")
            .setItems(options) { _, which ->
                if (which == 0) {
                    val et = EditText(requireContext()).apply {
                        setText(Prefs.myName())
                        setPadding(48, 32, 48, 16)
                    }
                    AlertDialog.Builder(requireContext())
                        .setTitle("修改昵称")
                        .setView(et)
                        .setPositiveButton("保存") { _, _ ->
                            val n = et.text.toString().trim()
                            if (n.isNotEmpty()) {
                                Prefs.setMyName(n)
                                refresh()
                            }
                        }
                        .setNegativeButton("取消", null)
                        .show()
                } else {
                    pickAvatar.launch("image/*")
                }
            }
            .show()
    }
}
