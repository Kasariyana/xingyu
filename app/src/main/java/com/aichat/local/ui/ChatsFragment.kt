package com.aichat.local.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.model.Character
import com.aichat.local.util.AvatarHelper
import com.aichat.local.util.TimeUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatsFragment : Fragment() {

    private lateinit var recycler: RecyclerView
    private lateinit var emptyView: View
    private val adapter = Adapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_list, container, false)
        recycler = v.findViewById(R.id.recycler)
        emptyView = v.findViewById(R.id.emptyView)
        recycler.layoutManager = LinearLayoutManager(requireContext())
        recycler.adapter = adapter
        v.findViewById<View>(R.id.btnEmptyAdd).setOnClickListener {
            startActivity(Intent(requireContext(), CharacterEditActivity::class.java))
        }
        return v
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val db = AppDatabase.get(requireContext())
        viewLifecycleOwner.lifecycleScope.launch {
            db.version.collectLatest { refresh() }
        }
    }

    override fun onResume() {
        super.onResume()
        viewLifecycleOwner.lifecycleScope.launch { refresh() }
    }

    private suspend fun refresh() {
        if (!isAdded) return
        val ctx = context?.applicationContext ?: return
        val list = withContext(Dispatchers.IO) {
            AppDatabase.get(ctx).getChatListCharacters()
        }
        if (!isAdded) return
        adapter.submitList(list)
        emptyView.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private inner class Adapter : ListAdapter<Character, VH>(CHAR_DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_conversation, parent, false))

        override fun onBindViewHolder(h: VH, pos: Int) {
            val ch = getItem(pos)
            val ctx = h.itemView.context
            h.rowRoot.setBackgroundColor(
                ContextCompat.getColor(ctx, if (ch.pinned) R.color.wx_pinned_bg else R.color.wx_surface)
            )
            AvatarHelper.load(h.avatar, ch.id, ch.name, ch.avatarPath)
            h.name.text = ch.name
            h.time.text = TimeUtil.formatListTime(ch.lastMsgTime)

            if (ch.draft.isNotBlank()) {
                val s = SpannableString("[草稿] ${ch.draft}")
                s.setSpan(ForegroundColorSpan(Color.parseColor("#FA5151")), 0, 4, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                h.preview.text = s
            } else {
                h.preview.text = ch.lastMsgPreview
            }

            if (ch.unread > 0) {
                h.unreadBadge.visibility = View.VISIBLE
                h.unreadBadge.text = if (ch.muted) "" else if (ch.unread > 99) "99+" else ch.unread.toString()
            } else {
                h.unreadBadge.visibility = View.GONE
            }

            h.itemView.setOnClickListener {
                startActivity(Intent(ctx, ChatActivity::class.java).putExtra("characterId", ch.id))
            }
            h.itemView.setOnLongClickListener {
                showContextMenu(ch)
                true
            }
        }
    }

    private fun showContextMenu(ch: Character) {
        val db = AppDatabase.get(requireContext())
        val options = arrayOf(
            if (ch.pinned) "取消置顶" else "置顶聊天",
            if (ch.unread > 0) "标为已读" else "标为未读",
            if (ch.muted) "取消免打扰" else "消息免打扰",
            "删除该聊天"
        )
        ModernSheet.showActionMenu(
            requireContext(),
            title = ch.name,
            items = options,
            destructiveIndices = setOf(3)
        ) { which ->
            when (which) {
                0 -> viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { db.setPinned(ch.id, !ch.pinned) }
                1 -> viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { db.setUnread(ch.id, if (ch.unread > 0) 0 else 1) }
                2 -> viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { db.setMuted(ch.id, !ch.muted) }
                3 -> ModernSheet.showConfirm(
                    requireContext(),
                    title = "删除该聊天？",
                    message = "仅从最近聊天列表移除，不会删除角色卡，也不会删除历史聊天记录与记忆。",
                    positiveText = "删除",
                    destructive = true
                ) {
                    viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) { db.removeFromChatList(ch.id) }
                }
            }
        }
    }

    private class VH(v: View) : RecyclerView.ViewHolder(v) {
        val rowRoot: View = v.findViewById(R.id.rowRoot)
        val avatar: ImageView = v.findViewById(R.id.avatar)
        val unreadBadge: TextView = v.findViewById(R.id.unreadBadge)
        val name: TextView = v.findViewById(R.id.name)
        val time: TextView = v.findViewById(R.id.time)
        val preview: TextView = v.findViewById(R.id.preview)
    }

    companion object {
        private val CHAR_DIFF = object : DiffUtil.ItemCallback<Character>() {
            override fun areItemsTheSame(oldItem: Character, newItem: Character) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: Character, newItem: Character) = oldItem == newItem
        }
    }
}
