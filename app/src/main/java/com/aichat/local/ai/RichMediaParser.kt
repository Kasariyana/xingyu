package com.aichat.local.ai

import org.json.JSONObject

/**
 * 纯逻辑富媒体与标签解析模块（无 Android 上下文依赖，便于单元测试）：
 * - 提取 [MUSIC:...] 音乐卡片（支持竖线与 JSON 两种格式）
 * - 提取 Markdown 图片 ![alt](url)
 * - 提取 [IMAGE:SELF|SCENE:...] 并构造真实手机拍摄画质英文提示词
 * - 剥离括号动作旁白
 */
object RichMediaParser {

    val SEARCH_TAG_REGEX = Regex("\\[SEARCH:([^\\]]+)\\]")
    val IMAGE_TAG_REGEX = Regex("\\[IMAGE:([\\s\\S]*?)\\]")
    val MUSIC_TAG_REGEX = Regex("\\[MUSIC:([\\s\\S]*?)\\]")
    val VIDEO_TAG_REGEX = Regex("\\[VIDEO:([^\\]]+)\\]")
    val FILE_TAG_REGEX = Regex("\\[FILE:([^\\]]+)\\]")
    val FILE_TEXT_TAG_REGEX = Regex("\\[FILE_TEXT:([^|\\]\\n]+)\\|([\\s\\S]*?)\\]")
    val MD_IMAGE_REGEX = Regex("!\\[[^\\]]*\\]\\(<?(https?://[^\\s)\">]+)>?(?:\\s+\"[^\"]*\")?\\)")

    data class MusicCardData(val title: String, val artist: String, val url: String, val cover: String)
    data class RemoteFileRef(val url: String, val preferredName: String = "")
    data class LocalTextFileRef(val fileName: String, val content: String)

    fun extractMusicTags(text: String): Pair<String, List<MusicCardData>> {
        val list = mutableListOf<MusicCardData>()
        val cleaned = MUSIC_TAG_REGEX.replace(text) { m ->
            val raw = m.groupValues[1].trim()
            if (raw.startsWith("{")) {
                try {
                    val o = JSONObject(raw)
                    val title = o.optString("title").ifBlank { o.optString("name", "未命名歌曲") }.trim()
                    val artist = o.optString("artist").ifBlank { o.optString("singer", "未知歌手") }.trim()
                    val url = o.optString("url").ifBlank { o.optString("audio_url") }.trim()
                    val cover = o.optString("cover").ifBlank { o.optString("pic") }.trim()
                    if (url.isNotEmpty()) list.add(MusicCardData(title, artist, url, cover))
                } catch (_: Exception) {}
            } else {
                val parts = raw.split("|").map { it.trim() }
                if (parts.size >= 3) {
                    val title = parts[0].ifBlank { "未命名歌曲" }
                    val artist = parts[1].ifBlank { "未知歌手" }
                    val url = parts[2]
                    val cover = parts.getOrNull(3).orEmpty()
                    if (url.isNotEmpty()) list.add(MusicCardData(title, artist, url, cover))
                }
            }
            ""
        }.trim()
        return cleaned to list
    }

    fun extractMarkdownImageUrls(text: String): Pair<String, List<String>> {
        val urls = mutableListOf<String>()
        val cleaned = MD_IMAGE_REGEX.replace(text) { m ->
            val u = m.groupValues[1].trim()
            if (u.isNotEmpty()) urls.add(u)
            ""
        }.replace(Regex("\\n{3,}"), "\n\n").trim()
        return cleaned to urls
    }

    fun extractVideoTags(text: String): Pair<String, List<RemoteFileRef>> {
        val list = mutableListOf<RemoteFileRef>()
        val cleaned = VIDEO_TAG_REGEX.replace(text) { m ->
            val raw = m.groupValues[1].trim()
            val parts = raw.split('|', limit = 2).map { it.trim() }
            val url = parts[0]
            val name = parts.getOrNull(1).orEmpty()
            if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                list.add(RemoteFileRef(url, name))
            }
            ""
        }.replace(Regex("\\n{3,}"), "\n\n").trim()
        return cleaned to list
    }

    fun extractFileTags(text: String): Pair<String, List<RemoteFileRef>> {
        val list = mutableListOf<RemoteFileRef>()
        val cleaned = FILE_TAG_REGEX.replace(text) { m ->
            val raw = m.groupValues[1].trim()
            val parts = raw.split('|', limit = 2).map { it.trim() }
            val url = parts[0]
            val name = parts.getOrNull(1).orEmpty()
            if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                list.add(RemoteFileRef(url, name))
            }
            ""
        }.replace(Regex("\\n{3,}"), "\n\n").trim()
        return cleaned to list
    }

    fun extractTextFileTags(text: String): Pair<String, List<LocalTextFileRef>> {
        val list = mutableListOf<LocalTextFileRef>()
        val cleaned = FILE_TEXT_TAG_REGEX.replace(text) { m ->
            val name = m.groupValues[1].trim()
            val body = m.groupValues[2].trim()
            if (name.isNotEmpty() && body.isNotEmpty()) {
                list.add(LocalTextFileRef(name, body))
            }
            ""
        }.replace(Regex("\\n{3,}"), "\n\n").trim()
        return cleaned to list
    }

    fun extractImageTags(text: String, appearance: String): Pair<String, List<String>> {
        val prompts = mutableListOf<String>()
        val cleaned = IMAGE_TAG_REGEX.replace(text) { m ->
            val raw = m.groupValues[1].trim()
            if (raw.isNotEmpty()) {
                val finalPrompt = when {
                    raw.startsWith("SELF:", true) -> {
                        val desc = raw.substring(5).trim()
                        ImageGenClient.buildRealisticPhotoPrompt(isSelfie = true, appearance = appearance, desc = desc)
                    }
                    raw.startsWith("SCENE:", true) -> {
                        val desc = raw.substring(6).trim()
                        ImageGenClient.buildRealisticPhotoPrompt(isSelfie = false, appearance = "", desc = desc)
                    }
                    else -> {
                        ImageGenClient.buildRealisticPhotoPrompt(isSelfie = false, appearance = "", desc = raw)
                    }
                }
                if (finalPrompt.isNotEmpty()) prompts.add(finalPrompt)
            }
            ""
        }.trim()
        return cleaned to prompts
    }

    /**
     * 剥离 AI 角色扮演习惯输出的括号动作/神态/心理旁白（如（轻轻一笑）、*叹气*），保留正常口语。
     */
    fun stripActionBrackets(text: String): String {
        return text
            .replace(Regex("（[^（）\\n]{1,60}）"), "")
            .replace(Regex("\\([^()\\n]{1,60}\\)"), "")
            .replace(Regex("\\*[^*\\n]{1,40}\\*"), "")
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}
