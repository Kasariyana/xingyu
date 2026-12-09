package com.aichat.local.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.aichat.local.R
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.ProviderKind
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var fChats: Fragment
    private lateinit var fContacts: Fragment
    private lateinit var fDiscover: Fragment
    private lateinit var fMe: Fragment
    private var currentTab = 0

    private lateinit var topBar: View
    private lateinit var topTitle: TextView
    private lateinit var badgeChats: TextView
    private lateinit var dotDiscover: View
    private lateinit var iconChats: ImageView
    private lateinit var iconContacts: ImageView
    private lateinit var iconDiscover: ImageView
    private lateinit var iconMe: ImageView
    private lateinit var labelChats: TextView
    private lateinit var labelContacts: TextView
    private lateinit var labelDiscover: TextView
    private lateinit var labelMe: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        topBar = findViewById(R.id.topBar)
        topTitle = findViewById(R.id.topTitle)
        badgeChats = findViewById(R.id.badgeChats)
        dotDiscover = findViewById(R.id.dotDiscover)
        iconChats = findViewById(R.id.iconChats)
        iconContacts = findViewById(R.id.iconContacts)
        iconDiscover = findViewById(R.id.iconDiscover)
        iconMe = findViewById(R.id.iconMe)
        labelChats = findViewById(R.id.labelChats)
        labelContacts = findViewById(R.id.labelContacts)
        labelDiscover = findViewById(R.id.labelDiscover)
        labelMe = findViewById(R.id.labelMe)

        findViewById<View>(R.id.tabChats).setOnClickListener { switchTab(0) }
        findViewById<View>(R.id.tabContacts).setOnClickListener { switchTab(1) }
        findViewById<View>(R.id.tabDiscover).setOnClickListener { switchTab(2) }
        findViewById<View>(R.id.tabMe).setOnClickListener { switchTab(3) }

        findViewById<View>(R.id.btnSearch).setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java))
        }
        findViewById<View>(R.id.btnAdd).setOnClickListener { anchor ->
            val pm = PopupMenu(this, anchor)
            pm.menu.add(0, 1, 0, "新建角色卡")
            pm.setOnMenuItemClickListener { item ->
                if (item.itemId == 1) {
                    startActivity(Intent(this, CharacterEditActivity::class.java))
                }
                true
            }
            pm.show()
        }

        val fm = supportFragmentManager
        fChats = fm.findFragmentByTag("tab_chats") ?: ChatsFragment()
        fContacts = fm.findFragmentByTag("tab_contacts") ?: ContactsFragment()
        fDiscover = fm.findFragmentByTag("tab_discover") ?: DiscoverFragment()
        fMe = fm.findFragmentByTag("tab_me") ?: MeFragment()

        val tx = fm.beginTransaction()
        if (!fMe.isAdded) tx.add(R.id.fragmentContainer, fMe, "tab_me")
        if (!fDiscover.isAdded) tx.add(R.id.fragmentContainer, fDiscover, "tab_discover")
        if (!fContacts.isAdded) tx.add(R.id.fragmentContainer, fContacts, "tab_contacts")
        if (!fChats.isAdded) tx.add(R.id.fragmentContainer, fChats, "tab_chats")
        tx.commitNowAllowingStateLoss()

        currentTab = savedInstanceState?.getInt("current_tab", 0) ?: 0
        switchTab(currentTab)

        val db = AppDatabase.get(this)
        if (!Prefs.onboardingDone() && db.getProviders(ProviderKind.LLM).isEmpty()) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
        lifecycleScope.launch {
            db.version.collectLatest {
                val totalUnread = db.getAllCharacters().sumOf { if (it.muted) 0 else it.unread }
                if (totalUnread > 0) {
                    badgeChats.visibility = View.VISIBLE
                    badgeChats.text = if (totalUnread > 99) "99+" else totalUnread.toString()
                } else {
                    badgeChats.visibility = View.GONE
                }
                if (currentTab == 0) {
                    topTitle.text = if (totalUnread > 0) "对话($totalUnread)" else "对话"
                }
                dotDiscover.visibility = if (Prefs.momentsUnread()) View.VISIBLE else View.GONE
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("current_tab", currentTab)
    }

    override fun onResume() {
        super.onResume()
        dotDiscover.visibility = if (Prefs.momentsUnread()) View.VISIBLE else View.GONE
        switchTab(currentTab)
    }

    private fun switchTab(idx: Int) {
        currentTab = idx
        val target: Fragment = when (idx) {
            0 -> fChats
            1 -> fContacts
            2 -> fDiscover
            else -> fMe
        }
        val tx = supportFragmentManager.beginTransaction()
        listOf(fChats, fContacts, fDiscover, fMe).forEach { f ->
            if (f == target) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()

        topBar.visibility = if (idx == 3) View.GONE else View.VISIBLE
        when (idx) {
            0 -> {
                val totalUnread = AppDatabase.get(this).getAllCharacters().sumOf { if (it.muted) 0 else it.unread }
                topTitle.text = if (totalUnread > 0) "对话($totalUnread)" else "对话"
            }
            1 -> topTitle.text = "好友"
            2 -> topTitle.text = "探索"
        }

        val active = ThemeManager.accent()
        val inactive = ContextCompat.getColor(this, R.color.wx_nav_inactive)
        iconChats.setImageResource(if (idx == 0) R.drawable.ic_tab_chat_filled else R.drawable.ic_tab_chat_outline)
        iconContacts.setImageResource(if (idx == 1) R.drawable.ic_tab_contacts_filled else R.drawable.ic_tab_contacts_outline)
        iconDiscover.setImageResource(if (idx == 2) R.drawable.ic_tab_discover_filled else R.drawable.ic_tab_discover_outline)
        iconMe.setImageResource(if (idx == 3) R.drawable.ic_tab_me_filled else R.drawable.ic_tab_me_outline)
        iconChats.setColorFilter(if (idx == 0) active else inactive)
        iconContacts.setColorFilter(if (idx == 1) active else inactive)
        iconDiscover.setColorFilter(if (idx == 2) active else inactive)
        iconMe.setColorFilter(if (idx == 3) active else inactive)
        labelChats.setTextColor(if (idx == 0) active else inactive)
        labelContacts.setTextColor(if (idx == 1) active else inactive)
        labelDiscover.setTextColor(if (idx == 2) active else inactive)
        labelMe.setTextColor(if (idx == 3) active else inactive)
    }
}
