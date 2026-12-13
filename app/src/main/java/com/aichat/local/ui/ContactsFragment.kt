package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ContactsFragment : Fragment() {

    private sealed class Row {
        data class StaticEntry(val iconRes: Int, val title: String) : Row()
        data class Section(val letter: String) : Row()
        data class CharRow(val ch: Character, val showDivider: Boolean) : Row()
        data class Footer(val text: String) : Row()
    }

    private lateinit var recycler: RecyclerView
    private lateinit var lm: LinearLayoutManager
    private lateinit var indexBar: LinearLayout
    private lateinit var indexPopup: TextView
    private val adapter = Adapter()
    private val sectionPos = mutableMapOf<String, Int>()
    private val letters = listOf("↑") + ('A'..'Z').map { it.toString() } + listOf("#")

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val v = inflater.inflate(R.layout.fragment_contacts, container, false)
        recycler = v.findViewById(R.id.recycler)
        indexBar = v.findViewById(R.id.indexBar)
        indexPopup = v.findViewById(R.id.indexPopup)
        lm = LinearLayoutManager(requireContext())
        recycler.layoutManager = lm
        recycler.adapter = adapter
        setupIndexBar()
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

    private fun setupIndexBar() {
        indexBar.removeAllViews()
        val textColor = ContextCompat.getColor(requireContext(), R.color.wx_text_secondary)
        for (l in letters) {
            val tv = TextView(requireContext()).apply {
                text = l
                textSize = 10f
                setTextColor(textColor)
                gravity = android.view.Gravity.CENTER
                setPadding(0, 1, 0, 1)
            }
            indexBar.addView(tv)
        }
        indexBar.setOnTouchListener { v, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val idx = ((ev.y / v.height.coerceAtLeast(1)) * letters.size).toInt().coerceIn(0, letters.lastIndex)
                    val l = letters[idx]
                    indexPopup.text = l
                    indexPopup.visibility = View.VISIBLE
                    if (l == "↑") lm.scrollToPositionWithOffset(0, 0)
                    else sectionPos[l]?.let { lm.scrollToPositionWithOffset(it, 0) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    indexPopup.visibility = View.GONE
                }
            }
            true
        }
    }

    private suspend fun refresh() {
        if (!isAdded) return
        val ctx = context?.applicationContext ?: return
        val (rows, newSectionPos) = withContext(Dispatchers.IO) {
            val chars = AppDatabase.get(ctx).getAllCharacters()
            val listRows = mutableListOf<Row>()
            val secMap = mutableMapOf<String, Int>()
            listRows.add(Row.StaticEntry(R.drawable.ic_contact_new_friend, "添加好友"))
            val grouped = chars.groupBy { firstLetter(it.name) }
            val sortedKeys = grouped.keys.sortedWith(compareBy<String> { it == "#" }.thenBy { it })
            for (k in sortedKeys) {
                secMap[k] = listRows.size
                listRows.add(Row.Section(k))
                val list = grouped[k]!!.sortedBy { it.name.lowercase() }
                list.forEachIndexed { idx, ch ->
                    listRows.add(Row.CharRow(ch, idx < list.lastIndex))
                }
            }
            listRows.add(Row.Footer("${chars.size} 位角色"))
            listRows to secMap
        }
        if (!isAdded) return
        sectionPos.clear()
        sectionPos.putAll(newSectionPos)
        adapter.submitList(rows)
    }

    private fun firstLetter(name: String): String {
        val c = name.trim().firstOrNull() ?: return "#"
        if (c in 'A'..'Z') return c.toString()
        if (c in 'a'..'z') return c.uppercaseChar().toString()
        return chineseInitial(c)
    }

    private fun chineseInitial(c: Char): String {
        return try {
            val bytes = c.toString().toByteArray(charset("GBK"))
            if (bytes.size < 2) return "#"
            val code = ((bytes[0].toInt() and 0xFF) shl 8) + (bytes[1].toInt() and 0xFF)
            val bounds = intArrayOf(
                0xB0A1, 0xB0C5, 0xB2C1, 0xB4EE, 0xB6EA, 0xB7A2, 0xB8C1, 0xB9FE,
                0xBBF7, 0xBFA6, 0xC0AC, 0xC2E8, 0xC4C3, 0xC5B6, 0xC5BE, 0xC6DA,
                0xC8BB, 0xC8F6, 0xCBFA, 0xCDDA, 0xCEF4, 0xD1B9, 0xD4D1
            )
            val initials = "ABCDEFGHJKLMNOPQRSTWXYZ"
            if (code < bounds[0] || code > 0xD7FA) return "#"
            for (i in bounds.indices.reversed()) {
                if (code >= bounds[i]) return initials[i].toString()
            }
            "#"
        } catch (_: Exception) {
            "#"
        }
    }

    private inner class Adapter : ListAdapter<Row, RecyclerView.ViewHolder>(ROW_DIFF) {

        override fun getItemViewType(pos: Int) = when (getItem(pos)) {
            is Row.StaticEntry -> 0
            is Row.Section -> 1
            is Row.CharRow -> 2
            is Row.Footer -> 3
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return when (viewType) {
                0, 2 -> EntryVH(inf.inflate(R.layout.item_contact_entry, parent, false))
                1 -> SecVH(inf.inflate(R.layout.item_contact_section, parent, false))
                else -> FootVH(inf.inflate(R.layout.item_contact_footer, parent, false))
            }
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
            when (val r = getItem(pos)) {
                is Row.StaticEntry -> {
                    val vh = h as EntryVH
                    vh.avatar.setImageResource(r.iconRes)
                    vh.name.text = r.title
                    vh.divider.visibility = View.VISIBLE
                    vh.itemView.setOnClickListener {
                        startActivity(Intent(requireContext(), CharacterEditActivity::class.java))
                    }
                }
                is Row.Section -> {
                    (h as SecVH).title.text = r.letter
                }
                is Row.CharRow -> {
                    val vh = h as EntryVH
                    AvatarHelper.load(vh.avatar, r.ch.id, r.ch.name, r.ch.avatarPath)
                    vh.name.text = r.ch.name
                    vh.divider.visibility = if (r.showDivider) View.VISIBLE else View.GONE
                    vh.itemView.setOnClickListener {
                        startActivity(
                            Intent(requireContext(), CharacterProfileActivity::class.java)
                                .putExtra("characterId", r.ch.id)
                        )
                    }
                }
                is Row.Footer -> {
                    (h as FootVH).text.text = r.text
                }
            }
        }
    }

    private class EntryVH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: ImageView = v.findViewById(R.id.avatar)
        val name: TextView = v.findViewById(R.id.name)
        val divider: View = v.findViewById(R.id.divider)
    }

    private class SecVH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.sectionTitle)
    }

    private class FootVH(v: View) : RecyclerView.ViewHolder(v) {
        val text: TextView = v.findViewById(R.id.footerText)
    }

    companion object {
        private val ROW_DIFF = object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean = when {
                oldItem is Row.StaticEntry && newItem is Row.StaticEntry -> oldItem.title == newItem.title
                oldItem is Row.Section && newItem is Row.Section -> oldItem.letter == newItem.letter
                oldItem is Row.CharRow && newItem is Row.CharRow -> oldItem.ch.id == newItem.ch.id
                oldItem is Row.Footer && newItem is Row.Footer -> true
                else -> false
            }

            override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean = oldItem == newItem
        }
    }
}
