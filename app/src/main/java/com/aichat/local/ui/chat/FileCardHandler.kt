package com.aichat.local.ui.chat

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aichat.local.model.Character
import com.aichat.local.model.ChatMsg
import com.aichat.local.ui.ModernSheet
import com.aichat.local.ui.ThemedDialogs
import com.aichat.local.util.FileDownloadManager
import io.noties.markwon.Markwon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 聊天文件卡片交互处理器（可被聊天页与聊天记录搜索页复用）：
 * - 文本/Markdown/代码类文件直接用内置阅读器打开查看
 * - 其他任意格式弹出统一主题菜单：本机应用打开 / 保存到「下载/XingYu」 / 分享
 */
object FileCardHandler {

    fun onFileCardClick(
        activity: AppCompatActivity,
        msg: ChatMsg,
        character: Character?,
        markwon: Markwon
    ) {
        val path = msg.mediaPath
        val displayName = msg.text.ifBlank { "未命名文件" }
        if (path.isNullOrBlank()) {
            Toast.makeText(activity, "文件路径为空", Toast.LENGTH_SHORT).show()
            return
        }
        val file = File(path)
        if (!file.exists()) {
            Toast.makeText(activity, "本地文件不存在或已被清理", Toast.LENGTH_SHORT).show()
            return
        }

        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        if (FileDownloadManager.isTextPreviewable(displayName) && file.length() <= 2L * 1024 * 1024) {
            items.add("直接预览内容")
            actions.add {
                activity.lifecycleScope.launch {
                    val content = withContext(Dispatchers.IO) {
                        try { file.readText(Charsets.UTF_8) } catch (_: Exception) { "" }
                    }
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        if (content.isBlank()) {
                            Toast.makeText(activity, "文件内容为空或无法读取", Toast.LENGTH_SHORT).show()
                        } else {
                            ThemedDialogs.showLongTextReaderDialog(activity, content, character, markwon)
                        }
                    }
                }
            }
        }

        items.add("用本机应用打开")
        actions.add {
            val ok = FileDownloadManager.openWithExternalApp(activity, file)
            if (!ok) {
                Toast.makeText(activity, "未找到可打开此类型文件的应用", Toast.LENGTH_SHORT).show()
            }
        }

        items.add("保存到手机「下载/XingYu」")
        actions.add {
            activity.lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) {
                    FileDownloadManager.saveToPublicDownloads(activity, file, displayName)
                }
                if (!activity.isFinishing && !activity.isDestroyed) {
                    res.onSuccess { dest ->
                        Toast.makeText(activity, "已保存到 $dest", Toast.LENGTH_LONG).show()
                    }.onFailure { err ->
                        Toast.makeText(activity, "保存失败：${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        items.add("分享给其他应用")
        actions.add {
            if (!FileDownloadManager.shareFile(activity, file, displayName)) {
                Toast.makeText(activity, "分享失败", Toast.LENGTH_SHORT).show()
            }
        }

        ModernSheet.showActionMenu(
            activity,
            title = displayName,
            items = items.toTypedArray()
        ) { which ->
            actions.getOrNull(which)?.invoke()
        }
    }
}
