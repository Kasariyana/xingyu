package com.aichat.local.ui.chat

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.aichat.local.R
import com.aichat.local.ai.ChatEngine
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.ui.CharacterProfileActivity
import com.aichat.local.ui.ImageViewerActivity
import com.aichat.local.ui.MyProfileActivity
import com.aichat.local.ui.ThemeManager
import com.aichat.local.ui.ThemedDialogs
import com.aichat.local.ui.VideoPlayerActivity
import com.aichat.local.ui.VoiceCallActivity
import com.aichat.local.util.AvatarHelper
import com.aichat.local.util.TimeUtil
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import io.noties.markwon.Markwon
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

sealed class ChatItem {
    data class TimeHeader(val label: String, val anchorTs: Long) : ChatItem()
    data class Msg(val m: ChatMsg) : ChatItem()
}

/**
 * 聊天消息列表适配器（支持 DiffUtil 增量刷新、单条语音/音乐局部刷新、Markdown 外置图片与超长文本折叠）。
 */
class ChatMsgAdapter(
    private val activity: AppCompatActivity,
    private val charId: String,
    private val markwon: Markwon,
    private val getCharacter: () -> Character?,
    private val getPlayingMsgId: () -> Long,
    private val getMusicBufferingMsgId: () -> Long,
    private val isVoiceExpanded: (Long) -> Boolean,
    private val onBotPoke: () -> Unit,
    private val onBubbleLongClick: (View, ChatMsg) -> Unit,
    private val onVoiceClick: (ChatMsg) -> Unit,
    private val onMusicClick: (ChatMsg) -> Unit
) : ListAdapter<ChatItem, RecyclerView.ViewHolder>(CHAT_ITEM_DIFF) {

    private val imageDimCache = HashMap<String, Pair<Int, Int>>()
    private var lastBotAvatarTap = 0L

    fun notifyMsgChanged(msgId: Long) {
        val idx = currentList.indexOfFirst { it is ChatItem.Msg && it.m.id == msgId }
        if (idx >= 0) notifyItemChanged(idx)
    }

    override fun getItemViewType(pos: Int): Int = when (val it = getItem(pos)) {
        is ChatItem.TimeHeader -> 0
        is ChatItem.Msg -> when {
            it.m.kind == MsgKind.SYSTEM -> 0
            it.m.fromBot -> 1
            else -> 2
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return when (viewType) {
            0 -> SysVH(inf.inflate(R.layout.item_msg_system, parent, false))
            1 -> BubbleVH(inf.inflate(R.layout.item_msg_other, parent, false))
            else -> BubbleVH(inf.inflate(R.layout.item_msg_self, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, pos: Int) {
        when (val it = getItem(pos)) {
            is ChatItem.TimeHeader -> (holder as SysVH).tv.text = it.label
            is ChatItem.Msg -> {
                val m = it.m
                if (m.kind == MsgKind.SYSTEM) {
                    (holder as SysVH).tv.text = m.text
                    return
                }
                val vh = holder as BubbleVH
                val ch = getCharacter()
                if (m.fromBot) {
                    AvatarHelper.load(vh.avatar, charId, ch?.name ?: "AI", ch?.avatarPath)
                    vh.avatar.setOnClickListener {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastBotAvatarTap < 360L) {
                            lastBotAvatarTap = 0L
                            onBotPoke()
                        } else {
                            lastBotAvatarTap = now
                            vh.avatar.postDelayed({
                                if (lastBotAvatarTap == now) {
                                    activity.startActivity(
                                        Intent(activity, CharacterProfileActivity::class.java)
                                            .putExtra("characterId", charId)
                                    )
                                }
                            }, 370L)
                        }
                    }
                } else {
                    AvatarHelper.load(vh.avatar, "me", Prefs.myName(), Prefs.myAvatar())
                    vh.avatar.setOnClickListener {
                        activity.startActivity(Intent(activity, MyProfileActivity::class.java))
                    }
                }

                vh.msgText.visibility = View.GONE
                vh.msgText.maxLines = Int.MAX_VALUE
                vh.msgText.ellipsize = null
                vh.ivExpandLongText.visibility = View.GONE
                vh.ivExpandLongText.setOnClickListener(null)
                vh.bubble.visibility = View.VISIBLE
                vh.msgImage.visibility = View.GONE
                vh.mdExternalImage.visibility = View.GONE
                vh.mdExternalImage.setOnClickListener(null)
                vh.videoContainer.visibility = View.GONE
                vh.videoContainer.setOnClickListener(null)
                vh.fileCard.visibility = View.GONE
                vh.musicCard.visibility = View.GONE
                vh.voiceTranscript.visibility = View.GONE
                vh.voiceTranscript.setTextColor(ContextCompat.getColor(activity, R.color.wx_text_secondary))
                vh.voiceTranscript.setOnClickListener(null)
                vh.msgText.setCompoundDrawablesWithIntrinsicBounds(0, 0, 0, 0)
                vh.msgText.minWidth = 0
                vh.bubble.setBackgroundResource(if (m.fromBot) R.drawable.bg_bubble_other else R.drawable.bg_bubble_self)
                vh.bubbleTail.visibility = View.VISIBLE

                val longClick = View.OnLongClickListener {
                    onBubbleLongClick(vh.bubble, m)
                    true
                }
                vh.bubble.setOnLongClickListener(longClick)
                vh.msgText.setOnLongClickListener(longClick)
                vh.msgImage.setOnLongClickListener(longClick)
                vh.fileCard.setOnLongClickListener(longClick)
                vh.musicCard.setOnLongClickListener(longClick)
                vh.bubble.setOnClickListener(null)
                vh.msgText.setOnClickListener(null)

                val density = activity.resources.displayMetrics.density
                when (m.kind) {
                    MsgKind.IMAGE -> {
                        vh.bubble.visibility = View.GONE
                        vh.bubbleTail.visibility = View.GONE
                        val p = m.mediaPath
                        if (!p.isNullOrBlank()) {
                            val isRemote = p.startsWith("http://") || p.startsWith("https://")
                            val radiusPx = (10 * density).toInt()
                            if (isRemote) {
                                vh.mdExternalImage.visibility = View.VISIBLE
                                Glide.with(vh.mdExternalImage)
                                    .load(p)
                                    .transform(RoundedCorners(radiusPx))
                                    .into(vh.mdExternalImage)
                                vh.mdExternalImage.setOnClickListener { openImageViewer(p, m.id) }
                                vh.mdExternalImage.setOnLongClickListener(longClick)
                            } else {
                                vh.bubble.visibility = View.VISIBLE
                                vh.bubble.setBackgroundColor(Color.TRANSPARENT)
                                vh.msgImage.visibility = View.VISIBLE
                                val (wPx, hPx) = computeChatImageSizePx(p)
                                val lp = vh.msgImage.layoutParams
                                if (lp.width != wPx || lp.height != hPx) {
                                    lp.width = wPx
                                    lp.height = hPx
                                    vh.msgImage.layoutParams = lp
                                }
                                Glide.with(vh.msgImage)
                                    .load(File(p))
                                    .override(wPx, hPx)
                                    .transform(CenterCrop(), RoundedCorners(radiusPx))
                                    .into(vh.msgImage)
                                vh.msgImage.setOnClickListener { openImageViewer(p, m.id) }
                            }
                        }
                    }
                    MsgKind.VOICE -> {
                        vh.msgText.visibility = View.VISIBLE
                        val sec = m.durationSec.coerceIn(1, 60)
                        val widthPx = ((72 + sec * 3.5f).coerceAtMost(220f) * density).toInt()
                        vh.msgText.minWidth = widthPx
                        val playing = getPlayingMsgId() == m.id
                        vh.msgText.text = if (playing) "${sec}'' 播放中" else "${sec}''"
                        if (m.fromBot) {
                            vh.msgText.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_voice_wave, 0, 0, 0)
                        } else {
                            vh.msgText.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ic_voice_wave, 0)
                        }
                        vh.msgText.compoundDrawablePadding = (8 * density).toInt()
                        vh.bubble.setOnClickListener { onVoiceClick(m) }
                        vh.msgText.setOnClickListener { onVoiceClick(m) }
                        if (isVoiceExpanded(m.id) && m.text.isNotBlank()) {
                            vh.voiceTranscript.visibility = View.VISIBLE
                            vh.voiceTranscript.text = m.text
                        }
                    }
                    MsgKind.FILE -> {
                        vh.fileCard.visibility = View.VISIBLE
                        vh.fileName.text = m.text
                        vh.fileSize.text = TimeUtil.formatSize(m.fileSize)
                        val openFile = View.OnClickListener {
                            FileCardHandler.onFileCardClick(activity, m, ch, markwon)
                        }
                        vh.bubble.setOnClickListener(openFile)
                        vh.fileCard.setOnClickListener(openFile)
                    }
                    MsgKind.VIDEO -> {
                        vh.bubble.visibility = View.GONE
                        vh.bubbleTail.visibility = View.GONE
                        val p = m.mediaPath
                        if (!p.isNullOrBlank()) {
                            vh.videoContainer.visibility = View.VISIBLE
                            val radiusPx = (10 * density).toInt()
                            Glide.with(vh.videoThumb)
                                .load(File(p))
                                .transform(CenterCrop(), RoundedCorners(radiusPx))
                                .into(vh.videoThumb)
                            val sec = m.durationSec.coerceAtLeast(0)
                            if (sec > 0) {
                                vh.videoDuration.visibility = View.VISIBLE
                                vh.videoDuration.text = String.format(java.util.Locale.US, "%d:%02d", sec / 60, sec % 60)
                            } else {
                                vh.videoDuration.visibility = View.GONE
                            }
                            vh.videoContainer.setOnClickListener {
                                activity.startActivity(
                                    Intent(activity, VideoPlayerActivity::class.java)
                                        .putExtra("path", p)
                                        .putExtra("name", m.text)
                                )
                            }
                            vh.videoContainer.setOnLongClickListener(longClick)
                        }
                    }
                    MsgKind.MUSIC -> {
                        vh.bubble.setBackgroundResource(R.drawable.bg_bubble_other)
                        vh.musicCard.visibility = View.VISIBLE
                        val meta = try { JSONObject(m.text) } catch (_: Exception) { JSONObject() }
                        vh.musicTitle.text = meta.optString("title", "未命名歌曲")
                        vh.musicArtist.text = meta.optString("artist", "未知歌手")
                        val cover = meta.optString("cover", "").trim()
                        val isPlaying = getPlayingMsgId() == m.id
                        val isBuffering = getMusicBufferingMsgId() == m.id
                        vh.musicStatus.text = when {
                            isBuffering -> "正在缓冲..."
                            isPlaying -> "正在播放 · 点击暂停"
                            else -> "点击播放"
                        }
                        vh.musicStatus.setTextColor(
                            if (isPlaying || isBuffering) ThemeManager.accent()
                            else ContextCompat.getColor(activity, R.color.wx_text_hint)
                        )
                        vh.musicPlayIcon.setImageResource(if (isPlaying) R.drawable.ic_music_pause else R.drawable.ic_music_play)
                        val radiusPx = (8 * density).toInt()
                        if (cover.isNotEmpty()) {
                            Glide.with(vh.musicCover)
                                .load(cover)
                                .placeholder(R.drawable.ic_music_note)
                                .error(R.drawable.ic_music_note)
                                .transform(CenterCrop(), RoundedCorners(radiusPx))
                                .into(vh.musicCover)
                        } else {
                            vh.musicCover.setImageResource(R.drawable.ic_music_note)
                            vh.musicCover.setBackgroundResource(R.drawable.bg_quote_box)
                        }
                        val playClick = View.OnClickListener { onMusicClick(m) }
                        vh.bubble.setOnClickListener(playClick)
                        vh.musicCard.setOnClickListener(playClick)
                    }
                    MsgKind.CALL -> {
                        vh.msgText.visibility = View.VISIBLE
                        vh.msgText.text = m.text.ifBlank { "语音通话" }
                        vh.msgText.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_call, 0, 0, 0)
                        vh.msgText.compoundDrawablePadding = (8 * density).toInt()
                        val openCall = View.OnClickListener {
                            activity.startActivity(
                                Intent(activity, VoiceCallActivity::class.java).putExtra("characterId", charId)
                            )
                        }
                        vh.bubble.setOnClickListener(openCall)
                        vh.msgText.setOnClickListener(openCall)
                    }
                    else -> {
                        val mdImgMatches = ChatEngine.MD_IMAGE_REGEX.findAll(m.text).toList()
                        val firstMdImgUrl = mdImgMatches.firstOrNull()?.groupValues?.getOrNull(1)?.trim()
                        val cleanDisplayText = if (mdImgMatches.isNotEmpty()) {
                            ChatEngine.MD_IMAGE_REGEX.replace(m.text, "").replace(Regex("\\n{3,}"), "\n\n").trim()
                        } else m.text

                        if (!firstMdImgUrl.isNullOrBlank()) {
                            val radiusPx = (10 * density).toInt()
                            vh.mdExternalImage.visibility = View.VISIBLE
                            Glide.with(vh.mdExternalImage)
                                .load(firstMdImgUrl)
                                .transform(RoundedCorners(radiusPx))
                                .into(vh.mdExternalImage)
                            vh.mdExternalImage.setOnClickListener { openImageViewer(firstMdImgUrl, m.id) }
                            vh.mdExternalImage.setOnLongClickListener(longClick)
                        }

                        if (cleanDisplayText.isEmpty() && !firstMdImgUrl.isNullOrBlank()) {
                            vh.bubble.visibility = View.GONE
                            vh.bubbleTail.visibility = View.GONE
                        } else {
                            vh.msgText.visibility = View.VISIBLE
                            val foldThreshold = Prefs.splitNoSplitThreshold().takeIf { it > 0 } ?: 350
                            if (cleanDisplayText.length > foldThreshold) {
                                val preview = cleanDisplayText.take(100).trim() + "…"
                                vh.msgText.text = preview
                                vh.ivExpandLongText.visibility = View.VISIBLE
                                val openReader = View.OnClickListener {
                                    ThemedDialogs.showLongTextReaderDialog(activity, cleanDisplayText, ch, markwon)
                                }
                                vh.bubble.setOnClickListener(openReader)
                                vh.msgText.setOnClickListener(openReader)
                                vh.ivExpandLongText.setOnClickListener(openReader)
                            } else {
                                markwon.setMarkdown(vh.msgText, cleanDisplayText)
                                if (ChatEngine.containsRichMarkdown(cleanDisplayText)) {
                                    val openReader = View.OnClickListener {
                                        ThemedDialogs.showLongTextReaderDialog(activity, cleanDisplayText, ch, markwon)
                                    }
                                    vh.bubble.setOnClickListener(openReader)
                                    vh.msgText.setOnClickListener(openReader)
                                }
                            }
                        }
                    }
                }

                if (!m.quoteText.isNullOrBlank()) {
                    vh.quoteChip.visibility = View.VISIBLE
                    vh.quoteChip.text = m.quoteText
                } else {
                    vh.quoteChip.visibility = View.GONE
                }
            }
        }
    }

    private fun openImageViewer(path: String, msgId: Long) {
        activity.startActivity(
            Intent(activity, ImageViewerActivity::class.java)
                .putExtra("path", path)
                .putExtra("characterId", charId)
                .putExtra("msgId", msgId)
        )
    }

    private fun computeChatImageSizePx(path: String): Pair<Int, Int> {
        imageDimCache[path]?.let { return it }
        val d = activity.resources.displayMetrics.density
        val defaultSq = (180 * d).toInt()
        val maxW = 210f * d
        val maxH = 240f * d
        val minSide = 64f * d
        val f = File(path)
        if (!f.exists()) return defaultSq to defaultSq

        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        var rawW = opts.outWidth
        var rawH = opts.outHeight
        if (rawW <= 0 || rawH <= 0) return defaultSq to defaultSq

        try {
            val ori = ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            if (ori == ExifInterface.ORIENTATION_ROTATE_90 ||
                ori == ExifInterface.ORIENTATION_ROTATE_270 ||
                ori == ExifInterface.ORIENTATION_TRANSPOSE ||
                ori == ExifInterface.ORIENTATION_TRANSVERSE
            ) {
                val tmp = rawW
                rawW = rawH
                rawH = tmp
            }
        } catch (_: Exception) {}

        val ratio = rawW.toFloat() / rawH.toFloat()
        val outW: Float
        val outH: Float
        if (abs(ratio - 1f) < 0.08f) {
            outW = defaultSq.toFloat()
            outH = defaultSq.toFloat()
        } else if (ratio > 1f) {
            outW = maxW
            outH = (maxW / ratio).coerceIn(minSide, maxH)
        } else {
            outH = maxH
            outW = (maxH * ratio).coerceIn(minSide, maxW)
        }
        return (outW.toInt() to outH.toInt()).also { imageDimCache[path] = it }
    }

    private class SysVH(v: View) : RecyclerView.ViewHolder(v) {
        val tv: TextView = v.findViewById(R.id.tvCenter)
    }

    private class BubbleVH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: ImageView = v.findViewById(R.id.avatar)
        val bubble: View = v.findViewById(R.id.bubble)
        val bubbleTail: View = v.findViewById(R.id.bubbleTail)
        val msgText: TextView = v.findViewById(R.id.msgText)
        val ivExpandLongText: ImageView = v.findViewById(R.id.ivExpandLongText)
        val msgImage: ImageView = v.findViewById(R.id.msgImage)
        val mdExternalImage: ImageView = v.findViewById(R.id.mdExternalImage)
        val videoContainer: View = v.findViewById(R.id.videoContainer)
        val videoThumb: ImageView = v.findViewById(R.id.videoThumb)
        val videoDuration: TextView = v.findViewById(R.id.videoDuration)
        val fileCard: View = v.findViewById(R.id.fileCard)
        val fileName: TextView = v.findViewById(R.id.fileName)
        val fileSize: TextView = v.findViewById(R.id.fileSize)
        val musicCard: View = v.findViewById(R.id.musicCard)
        val musicTitle: TextView = v.findViewById(R.id.musicTitle)
        val musicArtist: TextView = v.findViewById(R.id.musicArtist)
        val musicStatus: TextView = v.findViewById(R.id.musicStatus)
        val musicCover: ImageView = v.findViewById(R.id.musicCover)
        val musicPlayIcon: ImageView = v.findViewById(R.id.musicPlayIcon)
        val voiceTranscript: TextView = v.findViewById(R.id.voiceTranscript)
        val quoteChip: TextView = v.findViewById(R.id.quoteChip)
    }

    companion object {
        private val CHAT_ITEM_DIFF = object : DiffUtil.ItemCallback<ChatItem>() {
            override fun areItemsTheSame(oldItem: ChatItem, newItem: ChatItem): Boolean = when {
                oldItem is ChatItem.TimeHeader && newItem is ChatItem.TimeHeader -> oldItem.anchorTs == newItem.anchorTs
                oldItem is ChatItem.Msg && newItem is ChatItem.Msg -> oldItem.m.id == newItem.m.id
                else -> false
            }

            override fun areContentsTheSame(oldItem: ChatItem, newItem: ChatItem): Boolean = oldItem == newItem
        }
    }
}
