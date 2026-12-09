package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.util.AvatarHelper
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DiscoverFragment : Fragment() {

    private lateinit var previewWrap: View
    private lateinit var previewAvatar: ImageView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_discover, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        previewWrap = view.findViewById(R.id.momentsPreviewWrap)
        previewAvatar = view.findViewById(R.id.momentsPreviewAvatar)

        view.findViewById<View>(R.id.rowDiscoverSearch).setOnClickListener {
            startActivity(Intent(requireContext(), DiscoverSearchActivity::class.java))
        }
        view.findViewById<View>(R.id.rowDiscoverImageGen).setOnClickListener {
            startActivity(Intent(requireContext(), DiscoverImageGenActivity::class.java))
        }
        view.findViewById<View>(R.id.rowMoments).setOnClickListener {
            startActivity(Intent(requireContext(), MomentsActivity::class.java))
        }
        view.findViewById<View>(R.id.rowFavorites).setOnClickListener {
            startActivity(Intent(requireContext(), FavoritesActivity::class.java))
        }

        val db = AppDatabase.get(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            db.version.collectLatest { refreshBadge() }
        }
        refreshBadge()
    }

    override fun onResume() {
        super.onResume()
        refreshBadge()
    }

    private fun refreshBadge() {
        val ctx = context ?: return
        if (!Prefs.momentsUnread()) {
            previewWrap.visibility = View.GONE
            return
        }
        val latest = AppDatabase.get(ctx).getMoments(1).firstOrNull()
        if (latest != null && latest.authorId != "me") {
            val ch = AppDatabase.get(ctx).getCharacter(latest.authorId)
            if (ch != null) {
                AvatarHelper.load(previewAvatar, ch.id, ch.name, ch.avatarPath, 4)
            } else {
                previewAvatar.setImageResource(R.drawable.ic_launcher_app)
            }
            previewWrap.visibility = View.VISIBLE
        } else {
            previewWrap.visibility = View.GONE
        }
    }
}
