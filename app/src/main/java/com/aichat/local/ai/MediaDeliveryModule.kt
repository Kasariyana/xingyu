package com.aichat.local.ai

import android.content.Context
import com.aichat.local.App
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.model.MsgKind
import com.aichat.local.model.ProviderConfig
import com.aichat.local.util.AppLogger
import com.aichat.local.util.DownloadedFile
import com.aichat.local.util.DownloadedKind
import com.aichat.local.util.FileDownloadManager
import org.json.JSONObject

/**
 * 独立的富媒体与文件交付模块（从 ChatEngine 解耦）：
 * - 统一解析模型回复中的音乐卡片、网络图片、视频、远程文件、本地生成文本文件与生图标签
 * - 网络图片与视频一律先通过 FileDownloadManager 下载到应用本地沙箱后再以标准消息发出
 * - 音乐保持音乐卡片（MsgKind.MUSIC）展示，其余文件以文件卡片（MsgKind.FILE）展示
 */
object MediaDeliveryModule {

    private const val TAG = "MediaDelivery"

    data class ExtractedMedia(
        val cleanText: String,
        val musicCards: List<RichMediaParser.MusicCardData>,
        val mdImageUrls: List<String>,
        val videoRefs: List<RichMediaParser.RemoteFileRef>,
        val fileRefs: List<RichMediaParser.RemoteFileRef>,
        val textFiles: List<RichMediaParser.LocalTextFileRef>,
        val imagePrompts: List<String>
    ) {
        fun hasAny(): Boolean =
            musicCards.isNotEmpty() || mdImageUrls.isNotEmpty() || videoRefs.isNotEmpty() ||
                fileRefs.isNotEmpty() || textFiles.isNotEmpty() || imagePrompts.isNotEmpty()
    }

    fun extractAll(rawText: String, ch: Character): ExtractedMedia {
        val (t1, musicCards) = RichMediaParser.extractMusicTags(rawText)
        val (t2, videoRefs) = RichMediaParser.extractVideoTags(t1)
        val (t3, textFiles) = RichMediaParser.extractTextFileTags(t2)
        val (t4, fileRefs) = RichMediaParser.extractFileTags(t3)
        val (t5, mdImageUrls) = RichMediaParser.extractMarkdownImageUrls(t4)
        val (t6, imagePrompts) = RichMediaParser.extractImageTags(
            t5.replace(RichMediaParser.SEARCH_TAG_REGEX, "").trim(),
            ch.appearance
        )
        return ExtractedMedia(
            cleanText = t6,
            musicCards = musicCards,
            mdImageUrls = mdImageUrls,
            videoRefs = videoRefs,
            fileRefs = fileRefs,
            textFiles = textFiles,
            imagePrompts = imagePrompts
        )
    }

    fun deliverAll(
        ctx: Context,
        db: AppDatabase,
        ch: Character,
        media: ExtractedMedia,
        imgProvider: ProviderConfig?,
        onNotify: (String) -> Unit
    ) {
        if (!media.hasAny()) return
        val isActive = App.activeChatCharacterId == ch.id && App.isForeground()

        // 1. 网络图片（Markdown 图片）：先下载到本地沙箱再发标准图片气泡
        for (url in media.mdImageUrls.take(4)) {
            val res = FileDownloadManager.download(ctx, url, expectKind = DownloadedKind.IMAGE)
            res.onSuccess { dl ->
                insertDownloaded(db, ch, dl, isActive, onNotify)
            }.onFailure { err ->
                AppLogger.w(TAG, "Skip undownloadable image ($url): ${err.message}")
            }
        }

        // 2. 网络视频：下载到本地沙箱后发可播放视频气泡
        for (ref in media.videoRefs.take(2)) {
            val res = FileDownloadManager.download(
                ctx,
                ref.url,
                preferredName = ref.preferredName.ifBlank { null },
                expectKind = DownloadedKind.VIDEO
            )
            res.onSuccess { dl ->
                insertDownloaded(db, ch, dl, isActive, onNotify)
            }.onFailure { err ->
                AppLogger.w(TAG, "Video download failed (${ref.url}): ${err.message}")
            }
        }

        // 3. 远程通用文件：下载后按真实 MIME/后缀自动分流（图片->图片气泡、视频->视频气泡、其他->文件卡片）
        for (ref in media.fileRefs.take(3)) {
            val res = FileDownloadManager.download(
                ctx,
                ref.url,
                preferredName = ref.preferredName.ifBlank { null },
                expectKind = null
            )
            res.onSuccess { dl ->
                insertDownloaded(db, ch, dl, isActive, onNotify)
            }.onFailure { err ->
                AppLogger.w(TAG, "File download failed (${ref.url}): ${err.message}")
            }
        }

        // 4. 角色直接生成的本地文本/代码/Markdown 文件
        for (tf in media.textFiles.take(3)) {
            FileDownloadManager.createLocalTextFile(ctx, tf.fileName, tf.content).onSuccess { dl ->
                insertDownloaded(db, ch, dl, isActive, onNotify)
            }
        }

        // 5. 音乐卡片（保持音乐卡片样式展示，可点击播放）
        for (card in media.musicCards.take(3)) {
            val meta = JSONObject()
                .put("title", card.title)
                .put("artist", card.artist)
                .put("url", card.url)
                .put("cover", card.cover)
                .toString()
            db.insertMessage(
                ChatMsg(
                    characterId = ch.id,
                    fromBot = true,
                    kind = MsgKind.MUSIC,
                    text = meta,
                    mediaPath = card.url
                ),
                incrementUnread = !isActive
            )
            if (!isActive && Prefs.notifyOn() && !ch.muted) {
                onNotify("[音乐] ${card.title}")
            }
        }

        // 6. AI 生图
        if (imgProvider != null && media.imagePrompts.isNotEmpty()) {
            for (p in media.imagePrompts.take(2)) {
                ImageGenClient.generate(ctx, imgProvider, p).onSuccess { imgFile ->
                    db.insertMessage(
                        ChatMsg(
                            characterId = ch.id,
                            fromBot = true,
                            kind = MsgKind.IMAGE,
                            text = "[图片]",
                            mediaPath = imgFile.absolutePath
                        ),
                        incrementUnread = !isActive
                    )
                    if (!isActive && Prefs.notifyOn() && !ch.muted) {
                        onNotify("[图片]")
                    }
                }
            }
        }
    }

    private fun insertDownloaded(
        db: AppDatabase,
        ch: Character,
        dl: DownloadedFile,
        isActive: Boolean,
        onNotify: (String) -> Unit
    ) {
        val (kind, text, preview) = when (dl.kind) {
            DownloadedKind.IMAGE -> Triple(MsgKind.IMAGE, "[图片]", "[图片]")
            DownloadedKind.VIDEO -> Triple(MsgKind.VIDEO, dl.displayName, "[视频]")
            DownloadedKind.FILE -> Triple(MsgKind.FILE, dl.displayName, "[文件] ${dl.displayName}")
        }
        db.insertMessage(
            ChatMsg(
                characterId = ch.id,
                fromBot = true,
                kind = kind,
                text = text,
                mediaPath = dl.file.absolutePath,
                durationSec = dl.durationSec,
                fileSize = dl.sizeBytes
            ),
            incrementUnread = !isActive
        )
        if (!isActive && Prefs.notifyOn() && !ch.muted) {
            onNotify(preview)
        }
    }
}
