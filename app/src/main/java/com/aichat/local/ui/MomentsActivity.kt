package com.aichat.local.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.ai.MomentsEngine
import com.aichat.local.ai.PadEngine
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.MomentComment
import com.aichat.local.model.MomentPost
import com.aichat.local.util.AvatarHelper
import com.aichat.local.util.TimeUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 微信风格朋友圈：
 * - 顶部沉浸封面 + 右下角用户头像与昵称
 * - 角色主动配图发文 + 用户发朋友圈（角色自动点赞/评论）
 * - 点击 ·· 弹出微信深色浮窗（赞 / 评论），评论角色动态后角色异步回复并写入记忆
 */
class MomentsActivity : AppCompatActivity() {

    private lateinit var db: AppDatabase
    private lateinit var recycler: RecyclerView
    private lateinit var commentInputBar: View
    private lateinit var etComment: EditText
    private val adapter = FeedAdapter()

    private var activeCommentMomentId: Long = -1L
    private var activeReplyToCharId: String? = null
    private var activeReplyToName: String? = null

    private var pendingPostImagePath: String? = null
    private var composePreviewIv: ImageView? = null

    private val editPostImage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val out = res.data?.getStringExtra(ImageEditActivity.EXTRA_OUT_PATH)
            if (!out.isNullOrBlank()) {
                pendingPostImagePath = out
                composePreviewIv?.let { iv ->
                    iv.visibility = View.VISIBLE
                    Glide.with(iv).load(File(out)).transform(RoundedCorners(12)).into(iv)
                }
            }
        }
    }

    private val pickPostImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            editPostImage.launch(
                Intent(this, ImageEditActivity::class.java)
                    .putExtra(ImageEditActivity.EXTRA_URI, uri.toString())
                    .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_CHAT)
            )
        }
    }

    private val editCoverImage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val out = res.data?.getStringExtra(ImageEditActivity.EXTRA_OUT_PATH)
            if (!out.isNullOrBlank()) {
                Prefs.setMomentsCoverPath(out)
                reload()
                Toast.makeText(this, "已更换星圈封面", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickCoverImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            editCoverImage.launch(
                Intent(this, ImageEditActivity::class.java)
                    .putExtra(ImageEditActivity.EXTRA_URI, uri.toString())
                    .putExtra(ImageEditActivity.EXTRA_MODE, ImageEditActivity.MODE_AVATAR)
            )
        }
    }

    private fun showCoverMenu() {
        val hasCustom = !Prefs.momentsCoverPath().isNullOrBlank()
        val items = if (hasCustom) arrayOf("从相册更换封面", "恢复默认封面") else arrayOf("从相册更换封面")
        ModernSheet.showActionMenu(this, title = "更换相册封面", items = items) { which ->
            if (which == 0) {
                pickCoverImage.launch("image/*")
            } else {
                Prefs.setMomentsCoverPath(null)
                reload()
                Toast.makeText(this, "已恢复默认封面", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        setContentView(R.layout.activity_moments)
        db = AppDatabase.get(this)
        lifecycleScope.launch(Dispatchers.IO) { db.cleanupOrphanMoments() }
        Prefs.setMomentsUnread(false)

        recycler = findViewById(R.id.recycler)
        commentInputBar = findViewById(R.id.commentInputBar)
        etComment = findViewById(R.id.etComment)
        val topBar = findViewById<View>(R.id.momentsTopBar)
        val tvTitle = findViewById<TextView>(R.id.tvMomentsTitle)
        val topDivider = findViewById<View>(R.id.momentsTopDivider)
        val btnBack = findViewById<ImageView>(R.id.btnBack)
        val btnCamera = findViewById<ImageView>(R.id.btnCameraPost)

        btnBack.setColorFilter(Color.WHITE)
        btnCamera.setColorFilter(Color.WHITE)

        ViewCompat.setOnApplyWindowInsetsListener(topBar) { v, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            v.setPadding(0, top, 0, 0)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(commentInputBar) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.ime() or WindowInsetsCompat.Type.navigationBars()).bottom
            val d = resources.displayMetrics.density
            v.setPadding((10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt() + bottom)
            insets
        }

        btnBack.setOnClickListener { finish() }
        btnCamera.setOnClickListener { showComposeMomentDialog() }
        findViewById<View>(R.id.btnSend).setOnClickListener { submitComment() }

        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter
        val coverFadeDistance = 210f * resources.displayMetrics.density
        val bgColor = resources.getColor(R.color.wx_bg, theme)
        val iconTint = resources.getColor(R.color.wx_icon_tint, theme)
        val isNight = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        var scrollY = 0
        recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                scrollY = (scrollY + dy).coerceAtLeast(0)
                val ratio = (scrollY / coverFadeDistance).coerceIn(0f, 1f)
                val alpha = (ratio * 255).toInt()
                topBar.setBackgroundColor(Color.argb(alpha, Color.red(bgColor), Color.green(bgColor), Color.blue(bgColor)))
                tvTitle.alpha = ratio
                topDivider.alpha = ratio
                if (ratio > 0.55f) {
                    btnBack.setColorFilter(iconTint)
                    btnCamera.setColorFilter(iconTint)
                    WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !isNight
                } else {
                    btnBack.setColorFilter(Color.WHITE)
                    btnCamera.setColorFilter(Color.WHITE)
                    WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
                }
            }
        })
        recycler.setOnTouchListener { _, _ ->
            if (commentInputBar.visibility == View.VISIBLE) hideCommentBar()
            false
        }

        lifecycleScope.launch {
            db.version.collectLatest { reload() }
        }
    }

    override fun onResume() {
        super.onResume()
        Prefs.setMomentsUnread(false)
        reload()
    }

    private fun reload() {
        lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) {
                val posts = db.getMoments(100)
                val charAvatarMap = db.getAllCharacters().associate { it.id to it.avatarPath }
                val myName = Prefs.myName()
                val myBio = Prefs.myBio()
                val myAvatar = Prefs.myAvatar()
                val coverPath = Prefs.momentsCoverPath()
                val accent = ThemeManager.accent()
                buildList(posts.size + 1) {
                    add(FeedRow.Header(myName, myBio, myAvatar, coverPath, accent))
                    for (post in posts) {
                        val resolvedAvatar = if (post.authorId == "me") {
                            myAvatar
                        } else {
                            charAvatarMap[post.authorId] ?: post.authorAvatar
                        }
                        val comments = db.getMomentComments(post.id)
                        val validImgs = post.imagePaths().filter { File(it).exists() }
                        add(FeedRow.PostItem(post, resolvedAvatar, comments, validImgs))
                    }
                }
            }
            if (!isFinishing && !isDestroyed) {
                adapter.submitList(rows)
            }
        }
    }

    private fun openCommentBar(moment: MomentPost, replyToCharId: String?, replyToName: String?) {
        activeCommentMomentId = moment.id
        activeReplyToCharId = replyToCharId
        activeReplyToName = replyToName
        etComment.hint = if (!replyToName.isNullOrBlank()) "回复 $replyToName：" else "评论"
        etComment.setText("")
        commentInputBar.visibility = View.VISIBLE
        etComment.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(etComment, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideCommentBar() {
        commentInputBar.visibility = View.GONE
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etComment.windowToken, 0)
    }

    private fun submitComment() {
        val txt = etComment.text.toString().trim()
        val mid = activeCommentMomentId
        if (txt.isEmpty() || mid <= 0L) return
        val replyToCharId = activeReplyToCharId
        val replyToName = activeReplyToName
        hideCommentBar()

        lifecycleScope.launch(Dispatchers.IO) {
            val moment = db.getMoment(mid) ?: return@launch
            db.insertMomentComment(
                MomentComment(
                    momentId = mid,
                    authorId = "me",
                    authorName = Prefs.myName(),
                    replyToName = replyToName,
                    text = txt
                )
            )
            // 若评论的是角色发的朋友圈，或回复某位角色的评论，异步触发该角色在评论区自然回复
            val targetCharId = replyToCharId?.takeIf { it != "me" }
                ?: moment.authorId.takeIf { it != "me" }
            if (targetCharId != null) {
                MomentsEngine.replyToCommentAsync(this@MomentsActivity, mid, targetCharId, txt)
            }
        }
    }

    private fun showComposeMomentDialog() {
        pendingPostImagePath = null
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (16 * d).toInt(), (20 * d).toInt(), (8 * d).toInt())
        }
        val et = EditText(this).apply {
            hint = "这一刻的想法..."
            minLines = 3
            gravity = Gravity.TOP
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
        }
        val iv = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams((110 * d).toInt(), (110 * d).toInt()).apply { topMargin = (10 * d).toInt() }
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        composePreviewIv = iv
        val btnPick = TextView(this).apply {
            text = "+ 添加图片"
            textSize = 13f
            setTextColor(ThemeManager.accent())
            setPadding(0, (10 * d).toInt(), 0, (4 * d).toInt())
            setOnClickListener { pickPostImage.launch("image/*") }
        }
        box.addView(et)
        box.addView(iv)
        box.addView(btnPick)

        ModernSheet.showCustomView(
            this,
            title = "发表星圈",
            contentView = box,
            positiveText = "发表"
        ) {
            val text = et.text.toString().trim()
            val img = pendingPostImagePath
            if (text.isEmpty() && img == null) return@showCustomView
            lifecycleScope.launch(Dispatchers.IO) {
                val post = db.insertMoment(
                    MomentPost(
                        authorId = "me",
                        authorName = Prefs.myName(),
                        authorAvatar = Prefs.myAvatar(),
                        text = text,
                        imagePath = img
                    )
                )
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MomentsActivity, "已发表", Toast.LENGTH_SHORT).show()
                }
                MomentsEngine.reactToUserMomentAsync(this@MomentsActivity, post.id)
            }
        }
    }

    private fun showWeChatActionPopup(anchor: View, post: MomentPost) {
        val myName = Prefs.myName()
        val liked = post.likes.contains(myName)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.bg_wx_popup)
            setPadding(24, 14, 24, 14)
        }
        val pw = PopupWindow(row, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = 8f
        }
        val tvLike = TextView(this).apply {
            text = if (liked) "♡ 取消" else "♡ 赞"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(20, 6, 24, 6)
            setOnClickListener {
                pw.dismiss()
                lifecycleScope.launch(Dispatchers.IO) {
                    val added = db.toggleMomentLike(post.id, myName)
                    if (added && post.authorId != "me") {
                        db.getCharacter(post.authorId)?.let { ch ->
                            if (ch.padEnabled) {
                                val cur = PadEngine.currentPad(ch)
                                db.updatePadState(ch.id, cur.p + 0.04f, cur.a + 0.02f, cur.d)
                            }
                        }
                    }
                }
            }
        }
        val div = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, 36).apply { gravity = Gravity.CENTER_VERTICAL }
            setBackgroundColor(Color.parseColor("#33FFFFFF"))
        }
        val tvComment = TextView(this).apply {
            text = "评论"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(24, 6, 20, 6)
            setOnClickListener {
                pw.dismiss()
                openCommentBar(post, null, null)
            }
        }
        row.addView(tvLike)
        row.addView(div)
        row.addView(tvComment)
        row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        val x = (loc[0] - row.measuredWidth - 12).coerceAtLeast(16)
        val y = loc[1] + anchor.height / 2 - row.measuredHeight / 2
        pw.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y)
    }

    private fun formatMomentTime(ts: Long): String {
        val diffMin = ((System.currentTimeMillis() - ts) / 60_000L).coerceAtLeast(0L)
        return when {
            diffMin < 1 -> "刚刚"
            diffMin < 60 -> "${diffMin}分钟前"
            diffMin < 24 * 60 -> "${diffMin / 60}小时前"
            else -> TimeUtil.formatListTime(ts)
        }
    }

    private sealed class FeedRow {
        data class Header(
            val name: String,
            val bio: String,
            val avatarPath: String?,
            val coverPath: String?,
            val accent: Int
        ) : FeedRow()

        data class PostItem(
            val post: MomentPost,
            val resolvedAvatar: String?,
            val comments: List<MomentComment>,
            val validImages: List<String>
        ) : FeedRow()
    }

    private inner class FeedAdapter : ListAdapter<FeedRow, RecyclerView.ViewHolder>(FEED_DIFF) {

        override fun getItemViewType(pos: Int) = when (getItem(pos)) {
            is FeedRow.Header -> 0
            is FeedRow.PostItem -> 1
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            if (viewType == 0) return HeaderVH(buildHeaderView(parent))
            return PostVH(LayoutInflater.from(parent.context).inflate(R.layout.item_moment, parent, false))
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, pos: Int) {
            when (val row = getItem(pos)) {
                is FeedRow.Header -> {
                    val h = holder as HeaderVH
                    h.tvName.text = row.name
                    h.tvBio.visibility = if (row.bio.isNotBlank()) View.VISIBLE else View.GONE
                    h.tvBio.text = row.bio
                    h.tvBio.setOnClickListener {
                        startActivity(Intent(this@MomentsActivity, MyProfileActivity::class.java))
                    }
                    AvatarHelper.load(h.ivAvatar, "me", row.name, row.avatarPath, 8)
                    h.ivAvatar.setOnClickListener {
                        startActivity(Intent(this@MomentsActivity, MyProfileActivity::class.java))
                    }
                    val coverPath = row.coverPath
                    if (!coverPath.isNullOrBlank() && File(coverPath).exists()) {
                        h.cover.background = null
                        Glide.with(h.cover).load(File(coverPath)).centerCrop().into(h.cover)
                    } else {
                        h.cover.setImageDrawable(null)
                        val accent = row.accent
                        val darkAccent = Color.rgb(
                            (Color.red(accent) * 0.45f).toInt(),
                            (Color.green(accent) * 0.45f).toInt(),
                            (Color.blue(accent) * 0.45f).toInt()
                        )
                        h.cover.background = GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            intArrayOf(darkAccent, Color.parseColor("#1A1F2C"))
                        )
                    }
                    h.cover.setOnClickListener { showCoverMenu() }
                }
                is FeedRow.PostItem -> {
                    val post = row.post
                    val vh = holder as PostVH
                    AvatarHelper.load(vh.avatar, post.authorId, post.authorName, row.resolvedAvatar, 6)
                    vh.avatar.setOnClickListener {
                        if (post.authorId != "me") {
                            startActivity(Intent(this@MomentsActivity, CharacterProfileActivity::class.java).putExtra("characterId", post.authorId))
                        } else {
                            startActivity(Intent(this@MomentsActivity, MyProfileActivity::class.java))
                        }
                    }
                    vh.author.text = post.authorName
                    vh.text.visibility = if (post.text.isNotBlank()) View.VISIBLE else View.GONE
                    vh.text.text = post.text

                    val validImgs = row.validImages
                    if (validImgs.size == 1) {
                        val img = validImgs[0]
                        vh.photo.visibility = View.VISIBLE
                        vh.photoGrid.visibility = View.GONE
                        Glide.with(vh.photo).load(File(img)).transform(RoundedCorners(12)).into(vh.photo)
                        vh.photo.setOnClickListener {
                            startActivity(Intent(this@MomentsActivity, ImageViewerActivity::class.java).putExtra("path", img))
                        }
                    } else if (validImgs.size >= 2) {
                        vh.photo.visibility = View.GONE
                        vh.photoGrid.visibility = View.VISIBLE
                        vh.photoGrid.removeAllViews()
                        val cols = if (validImgs.size == 4) 2 else 3
                        vh.photoGrid.columnCount = cols
                        val d = resources.displayMetrics.density
                        val tilePx = (if (cols == 2) 108 * d else 86 * d).toInt()
                        val gapPx = (5 * d).toInt()
                        validImgs.take(9).forEach { path ->
                            val iv = ImageView(this@MomentsActivity).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                layoutParams = android.widget.GridLayout.LayoutParams().apply {
                                    width = tilePx
                                    height = tilePx
                                    rightMargin = gapPx
                                    bottomMargin = gapPx
                                }
                                setOnClickListener {
                                    startActivity(Intent(this@MomentsActivity, ImageViewerActivity::class.java).putExtra("path", path))
                                }
                            }
                            Glide.with(iv).load(File(path)).transform(CenterCrop(), RoundedCorners((6 * d).toInt())).into(iv)
                            vh.photoGrid.addView(iv)
                        }
                    } else {
                        vh.photo.visibility = View.GONE
                        vh.photoGrid.visibility = View.GONE
                    }

                    vh.time.text = formatMomentTime(post.createdAt)
                    vh.btnDelete.visibility = if (post.authorId == "me") View.VISIBLE else View.GONE
                    vh.btnDelete.setOnClickListener {
                        ModernSheet.showConfirm(
                            this@MomentsActivity,
                            title = "删除动态",
                            message = "删除这条星圈动态？",
                            positiveText = "删除",
                            destructive = true
                        ) {
                            lifecycleScope.launch(Dispatchers.IO) { db.deleteMoment(post.id) }
                        }
                    }
                    vh.btnAction.setOnClickListener { showWeChatActionPopup(it, post) }

                    val comments = row.comments
                    val hasLikes = post.likes.isNotEmpty()
                    val hasComments = comments.isNotEmpty()
                    vh.interactBox.visibility = if (hasLikes || hasComments) View.VISIBLE else View.GONE

                    if (hasLikes) {
                        vh.tvLikes.visibility = View.VISIBLE
                        vh.tvLikes.text = "♡  ${post.likes.joinToString(", ")}"
                    } else {
                        vh.tvLikes.visibility = View.GONE
                    }
                    vh.divider.visibility = if (hasLikes && hasComments) View.VISIBLE else View.GONE

                    vh.commentsContainer.removeAllViews()
                    val blue = Color.parseColor("#576B95")
                    for (c in comments) {
                        val sb = SpannableStringBuilder()
                        val start1 = 0
                        sb.append(c.authorName)
                        sb.setSpan(ForegroundColorSpan(blue), start1, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        if (!c.replyToName.isNullOrBlank()) {
                            sb.append(" 回复 ")
                            val start2 = sb.length
                            sb.append(c.replyToName)
                            sb.setSpan(ForegroundColorSpan(blue), start2, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        sb.append("：").append(c.text)
                        val tv = TextView(this@MomentsActivity).apply {
                            text = sb
                            textSize = 13.5f
                            setPadding(0, 3, 0, 3)
                            setTextColor(resources.getColor(R.color.wx_text_primary, theme))
                            setOnClickListener {
                                if (c.authorId != "me") {
                                    openCommentBar(post, c.authorId, c.authorName)
                                } else {
                                    openCommentBar(post, null, null)
                                }
                            }
                        }
                        vh.commentsContainer.addView(tv)
                    }
                }
            }
        }

        private fun buildHeaderView(parent: ViewGroup): View {
            val d = parent.resources.displayMetrics.density
            val root = FrameLayout(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (336 * d).toInt())
            }
            val cover = ImageView(parent.context).apply {
                id = View.generateViewId()
                tag = "cover"
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (282 * d).toInt())
            }
            val avatar = ImageView(parent.context).apply {
                tag = "avatar"
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams((64 * d).toInt(), (64 * d).toInt()).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    marginEnd = (16 * d).toInt()
                    bottomMargin = (32 * d).toInt()
                }
            }
            val name = TextView(parent.context).apply {
                tag = "name"
                textSize = 17f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    marginEnd = (92 * d).toInt()
                    bottomMargin = (64 * d).toInt()
                }
            }
            val bio = TextView(parent.context).apply {
                tag = "bio"
                textSize = 12.5f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(parent.resources.getColor(R.color.wx_text_secondary, parent.context.theme))
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    marginStart = (48 * d).toInt()
                    marginEnd = (16 * d).toInt()
                    bottomMargin = (8 * d).toInt()
                }
            }
            root.addView(cover)
            root.addView(avatar)
            root.addView(name)
            root.addView(bio)
            return root
        }
    }

    private class HeaderVH(v: View) : RecyclerView.ViewHolder(v) {
        val cover: ImageView = v.findViewWithTag("cover")
        val ivAvatar: ImageView = v.findViewWithTag("avatar")
        val tvName: TextView = v.findViewWithTag("name")
        val tvBio: TextView = v.findViewWithTag("bio")
    }

    private class PostVH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: ImageView = v.findViewById(R.id.ivAvatar)
        val author: TextView = v.findViewById(R.id.tvAuthor)
        val text: TextView = v.findViewById(R.id.tvText)
        val photo: ImageView = v.findViewById(R.id.ivPhoto)
        val photoGrid: android.widget.GridLayout = v.findViewById(R.id.photoGrid)
        val time: TextView = v.findViewById(R.id.tvTime)
        val btnDelete: View = v.findViewById(R.id.btnDeletePost)
        val btnAction: View = v.findViewById(R.id.btnActionDots)
        val interactBox: View = v.findViewById(R.id.interactBox)
        val tvLikes: TextView = v.findViewById(R.id.tvLikes)
        val divider: View = v.findViewById(R.id.likeCommentDivider)
        val commentsContainer: LinearLayout = v.findViewById(R.id.commentsContainer)
    }

    companion object {
        private val FEED_DIFF = object : DiffUtil.ItemCallback<FeedRow>() {
            override fun areItemsTheSame(oldItem: FeedRow, newItem: FeedRow): Boolean = when {
                oldItem is FeedRow.Header && newItem is FeedRow.Header -> true
                oldItem is FeedRow.PostItem && newItem is FeedRow.PostItem -> oldItem.post.id == newItem.post.id
                else -> false
            }

            override fun areContentsTheSame(oldItem: FeedRow, newItem: FeedRow): Boolean = oldItem == newItem
        }
    }
}
