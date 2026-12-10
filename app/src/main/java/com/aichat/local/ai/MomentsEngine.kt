package com.aichat.local.ai

import android.content.Context
import android.util.Log
import com.aichat.local.data.AppDatabase
import com.aichat.local.data.Prefs
import com.aichat.local.model.Character
import com.aichat.local.model.MemoryItem
import com.aichat.local.model.MomentComment
import com.aichat.local.model.MomentPost
import com.aichat.local.model.ProviderKind
import com.aichat.local.model.ScheduleAvailability
import com.aichat.local.util.TimeUtil
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.random.Random

/**
 * 朋友圈智能引擎：
 * - 角色根据人设、日程、PAD 情绪、记忆主动写文案 & 生成配图发朋友圈
 * - 发圈与互动自动写入角色长期记忆（含向量化），让角色在私聊中也记得自己发过什么朋友圈
 * - 支持用户评论角色朋友圈触发回复、用户发朋友圈触发角色主动点赞/评论
 */
object MomentsEngine {
    private const val TAG = "MomentsEngine"
    private val exec = Executors.newCachedThreadPool()
    private val generatingChars = ConcurrentHashMap.newKeySet<String>()

    fun tickCharacters(ctx: Context) {
        val now = System.currentTimeMillis()
        if (ProactiveEngine.isInDnd(now)) return
        val db = AppDatabase.get(ctx)
        val today = ScheduleEngine.todayStr(now)
        for (ch in db.getAllCharacters()) {
            if (!ch.momentsEnabled) continue
            val slot = if (ch.scheduleEnabled) ScheduleEngine.getCurrentSlot(ctx, ch, now) else null
            if (slot?.availability == ScheduleAvailability.SLEEPING) continue

            val sentToday = if (ch.momentsSentDate == today) ch.momentsSentToday else 0
            if (sentToday >= ch.momentsDailyLimit.coerceAtLeast(1)) continue

            val cooldownMs = ch.momentsCooldownMin.coerceAtLeast(30) * 60_000L
            if (ch.lastMomentAt > 0L && (now - ch.lastMomentAt) < cooldownMs) continue

            if (Random.nextFloat() > 0.40f) continue
            generateCharacterMomentBlocking(ctx, ch, force = false)
        }
    }

    fun generateCharacterMomentBlocking(ctx: Context, ch: Character, force: Boolean): Result<MomentPost> {
        if (!generatingChars.add(ch.id)) {
            return Result.failure(IllegalStateException("该角色正在生成星圈动态，请稍候"))
        }
        try {
            return generateCharacterMomentInner(ctx, ch, force)
        } finally {
            generatingChars.remove(ch.id)
        }
    }

    private fun generateCharacterMomentInner(ctx: Context, ch: Character, force: Boolean): Result<MomentPost> {
        val db = AppDatabase.get(ctx)
        val fresh = db.getCharacter(ch.id) ?: return Result.failure(IllegalStateException("角色不存在"))
        if (!force) {
            val now = System.currentTimeMillis()
            val today = ScheduleEngine.todayStr(now)
            val sentToday = if (fresh.momentsSentDate == today) fresh.momentsSentToday else 0
            if (sentToday >= fresh.momentsDailyLimit.coerceAtLeast(1)) {
                return Result.failure(IllegalStateException("今日发圈已达上限"))
            }
            val cooldownMs = fresh.momentsCooldownMin.coerceAtLeast(30) * 60_000L
            if (fresh.lastMomentAt > 0L && (now - fresh.lastMomentAt) < cooldownMs) {
                return Result.failure(IllegalStateException("距离上次发圈未满冷却间隔"))
            }
        }
        val llm = ScheduleEngine.resolveLifeLlm(db, fresh)
            ?: return Result.failure(IllegalStateException("请先配置至少一个 LLM 供应商"))

        val slot = if (fresh.scheduleEnabled) {
            ScheduleEngine.ensureTodaySchedule(ctx, fresh, forceRegen = false)
            ScheduleEngine.getCurrentSlot(ctx, fresh)
        } else null

        val padStr = if (fresh.padEnabled) PadEngine.formatBrief(fresh) else "平和自然"
        val myName = Prefs.myName()
        // 仅挑选不涉及与用户私聊互动的个人日常记忆，避免把私聊内容发到公开朋友圈
        val personalMems = db.getMemories(fresh.id)
            .filter { m ->
                val c = m.content
                !c.contains("私聊") && !c.contains("评论") && (myName.length <= 1 || !c.contains(myName))
            }
            .take(4)
            .joinToString("\n") { "- ${it.content}" }
        val imgMode = Prefs.momentsImageMode(fresh.id, fresh.momentsWithImage)
        val maxImgCount = Prefs.momentsImageCount(fresh.id).coerceIn(1, 9)
        val imgProvider = if (imgMode != 0) db.getDefaultProvider(ProviderKind.IMAGE) else null
        val imageInstruction = when {
            imgProvider == null || imgMode == 0 -> "3. 本次无需配图，need_image 设为 false，images 为空数组 []。"
            imgMode == 1 -> "3. 本次需要配图（need_image 设为 true），请根据分享内容自然决定配 1~${maxImgCount} 张照片放入 images 数组（每张含 type 与 prompt，prompt 必须使用自然流畅的英文短语描述真实手机随手拍画面；自拍/本人出镜用 type=\"SELF\"，风景/美食/静物等一律用 type=\"SCENE\"）。"
            else -> "3. 本次为随机配图模式：你可以根据文案场景自由决定不配图（need_image=false, images=[]）或配 1~${maxImgCount} 张照片（need_image=true，每张含 type=\"SELF\" 或 \"SCENE\" 与英文自然语言描述 prompt）。"
        }

        val sysPrompt = """
你是「${fresh.name}」，现在准备在自己的星圈发一条公开动态。
请完全以真人的日常习惯，结合你的身份设定、当前时间、此刻正在做的事情和当下情绪，随手发一条自然的动态（12~85字，口语化、真实克制，不要像作文，不要用营销号或AI腔）。

【严格红线（必须遵守）】
1. 星圈是角色自己面向所有好友的公开生活记录，只分享你自己的日常碎片、所见所闻、心情随感、美食/风景/工作/爱好/天气等。
2. 严禁提及你和「$myName」的任何聊天内容、互动过程、约定或关系细节，严禁对某个人隔空喊话或汇报行程，避免任何尴尬感。
$imageInstruction
${if (!force) "4. 如果你觉得此刻没有特别想分享的内容，可以返回 {\"skip\": true}。" else ""}

严格只输出单个 JSON 对象，不要任何 markdown 代码块或额外解释：
{
  "skip": false,
  "text": "自然的动态文案",
  "need_image": true,
  "images": [
    {"type": "SELF|SCENE", "prompt": "natural English phrase describing the candid phone photo"}
  ]
}
        """.trimIndent()

        val userPrompt = buildString {
            append("【当前时间】${TimeUtil.formatFullTime(System.currentTimeMillis())}\n")
            append("【身份设定】${fresh.systemPrompt.ifBlank { "热爱生活的年轻人" }.take(400)}\n")
            if (slot != null) append("【当前正在做】${slot.activity}（${ScheduleEngine.availabilityLabel(slot.availability)}）\n")
            append("【当前情绪】$padStr\n")
            if (personalMems.isNotBlank()) append("【个人近期背景】\n$personalMems\n")
            append("\n请输出只属于你自己的朋友圈 JSON：")
        }

        val res = LlmClient.chat(
            llm,
            listOf(LlmMessage("system", sysPrompt), LlmMessage("user", userPrompt)),
            temperatureOverride = 0.85f,
            maxTokensOverride = 600
        )
        if (res.isFailure) return Result.failure(res.exceptionOrNull() ?: RuntimeException("生成朋友圈失败"))

        val raw = res.getOrNull().orEmpty()
        val s = raw.indexOf('{')
        val e = raw.lastIndexOf('}')
        if (s < 0 || e <= s) return Result.failure(RuntimeException("模型未返回有效朋友圈 JSON"))

        val obj = try {
            JSONObject(raw.substring(s, e + 1))
        } catch (ex: Exception) {
            return Result.failure(RuntimeException("解析朋友圈 JSON 失败"))
        }

        if (!force && obj.optBoolean("skip", false)) {
            return Result.failure(RuntimeException("角色此刻选择暂不发朋友圈"))
        }
        val text = obj.optString("text", "").trim()
        if (text.isEmpty()) return Result.failure(RuntimeException("朋友圈文案为空"))

        val generatedPaths = mutableListOf<String>()
        val needImg = obj.optBoolean("need_image", imgMode == 1)
        val allowImgNow = imgProvider != null && (imgMode == 1 || (imgMode == 2 && needImg))
        if (allowImgNow && imgProvider != null) {
            val specs = mutableListOf<Pair<String, String>>()
            val imgArr = obj.optJSONArray("images")
            if (imgArr != null) {
                for (i in 0 until minOf(imgArr.length(), maxImgCount)) {
                    val o = imgArr.optJSONObject(i) ?: continue
                    val t = o.optString("type", "SCENE").trim().uppercase()
                    val p = o.optString("prompt", "").trim()
                    if (p.isNotEmpty()) specs.add(t to p)
                }
            }
            if (specs.isEmpty()) {
                val fallbackPrompt = obj.optString("image_prompt", "").trim()
                val fallbackType = obj.optString("image_type", "SCENE").trim().uppercase()
                if (fallbackPrompt.isNotEmpty()) specs.add(fallbackType to fallbackPrompt)
            }
            for ((imgType, rawPrompt) in specs.take(maxImgCount)) {
                val finalPrompt = ImageGenClient.buildRealisticPhotoPrompt(
                    isSelfie = (imgType == "SELF"),
                    appearance = fresh.appearance,
                    desc = rawPrompt
                )
                ImageGenClient.generate(ctx, imgProvider, finalPrompt).getOrNull()?.absolutePath?.let {
                    generatedPaths.add(it)
                }
            }
        }
        val encodedImages = MomentPost.encodeImagePaths(generatedPaths)

        val post = db.insertMoment(
            MomentPost(
                authorId = fresh.id,
                authorName = fresh.name,
                authorAvatar = fresh.avatarPath,
                text = text,
                imagePath = encodedImages
            )
        )
        db.recordMomentSent(fresh.id, ScheduleEngine.todayStr())
        Prefs.setMomentsUnread(true)

        // 将发星圈的行为和内容写入角色长期记忆（含向量化），让角色自己知道
        val dateTag = ScheduleEngine.todayStr()
        val memContent = "${dateTag} 我发了一条星圈动态：「$text」" +
            if (generatedPaths.isNotEmpty()) "（并配了${generatedPaths.size}张照片）" else ""
        writeMomentMemory(ctx, fresh.id, memContent, "发朋友圈动态,${fresh.name}的朋友圈分享,${text.take(12)}", 6)

        Log.i(TAG, "[${fresh.name}] 发布了新朋友圈：${text.take(30)}")
        return Result.success(post)
    }

    /**
     * 用户评论或回复角色的朋友圈后，角色异步在评论区自然回复并写入记忆。
     */
    fun replyToCommentAsync(
        ctx: Context,
        momentId: Long,
        characterId: String,
        userCommentText: String
    ) {
        val appCtx = ctx.applicationContext
        exec.execute {
            try {
                val db = AppDatabase.get(appCtx)
                val ch = db.getCharacter(characterId) ?: return@execute
                val moment = db.getMoment(momentId) ?: return@execute
                val llm = ChatEngine.resolveLlm(db, ch) ?: return@execute

                // 自然停顿 1.5~3 秒再回复评论
                try { Thread.sleep(Random.nextLong(1500L, 3000L)) } catch (_: Exception) {}

                val comments = db.getMomentComments(momentId)
                val thread = comments.takeLast(8).joinToString("\n") { c ->
                    if (!c.replyToName.isNullOrBlank()) "${c.authorName} 回复 ${c.replyToName}：${c.text}"
                    else "${c.authorName}：${c.text}"
                }

                val sys = buildString {
                    append("你是「${ch.name}」。\n")
                    if (ch.systemPrompt.isNotBlank()) append("【身份设定】${ch.systemPrompt.take(400)}\n")
                    if (ch.padEnabled) append("【当前情绪】${PadEngine.formatBrief(ch)}\n")
                    append("请以微信朋友圈评论区的口吻，自然简短地回复${Prefs.myName()}的评论（5~45字，口语化，不要加引号或前缀）。")
                }
                val userPrompt = buildString {
                    append("【朋友圈原动态（作者：${moment.authorName}）】\n${moment.text}\n\n")
                    append("【评论区记录】\n$thread\n\n")
                    append("请回复 ${Prefs.myName()} 的最新评论「$userCommentText」：")
                }

                val reply = LlmClient.chat(
                    llm,
                    listOf(LlmMessage("system", sys), LlmMessage("user", userPrompt)),
                    temperatureOverride = 0.8f,
                    maxTokensOverride = 180
                ).getOrNull()?.trim()?.take(120) ?: return@execute

                if (reply.isNotEmpty()) {
                    db.insertMomentComment(
                        MomentComment(
                            momentId = momentId,
                            authorId = ch.id,
                            authorName = ch.name,
                            replyToName = Prefs.myName(),
                            text = reply
                        )
                    )
                    val dateTag = ScheduleEngine.todayStr()
                    writeMomentMemory(
                        appCtx, ch.id,
                        "$dateTag ${Prefs.myName()}在朋友圈「${moment.text.take(24)}」下评论「$userCommentText」，我回复了「$reply」",
                        "朋友圈互动,${Prefs.myName()}评论朋友圈,${userCommentText.take(10)}",
                        5
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "replyToCommentAsync failed", e)
            }
        }
    }

    /**
     * 用户发布朋友圈后，开启朋友圈功能的角色异步浏览并决定点赞/评论。
     */
    fun reactToUserMomentAsync(ctx: Context, momentId: Long) {
        val appCtx = ctx.applicationContext
        exec.execute {
            try {
                val db = AppDatabase.get(appCtx)
                val moment = db.getMoment(momentId) ?: return@execute
                val activeChars = db.getAllCharacters().filter { it.momentsEnabled }.take(3)
                for (ch in activeChars) {
                    val llm = ChatEngine.resolveLlm(db, ch) ?: continue
                    try { Thread.sleep(Random.nextLong(2000L, 4500L)) } catch (_: Exception) {}

                    val sys = """
你是「${ch.name}」。你的好友「${Prefs.myName()}」刚发了一条朋友圈。
【身份设定】${ch.systemPrompt.take(350)}
【当前情绪】${if (ch.padEnabled) PadEngine.formatBrief(ch) else "平和自然"}
请决定是否点赞，以及是否留一条简短自然的评论（5~40字）。只输出 JSON：
{"like": true, "comment": "自然简短的评论，不想评论则填空字符串"}
                    """.trimIndent()
                    val firstImg = moment.imagePaths().firstOrNull()
                    val user = "好友「${Prefs.myName()}」的星圈文案：${moment.text}" +
                        if (!firstImg.isNullOrBlank()) "\n（附带了照片）" else ""

                    val raw = LlmClient.chat(
                        llm,
                        listOf(LlmMessage("system", sys), LlmMessage("user", user, firstImg)),
                        temperatureOverride = 0.8f,
                        maxTokensOverride = 200
                    ).getOrNull().orEmpty()

                    val s = raw.indexOf('{')
                    val e = raw.lastIndexOf('}')
                    if (s >= 0 && e > s) {
                        val o = JSONObject(raw.substring(s, e + 1))
                        val liked = o.optBoolean("like", true)
                        val comment = o.optString("comment", "").trim()
                        if (liked) db.addMomentLike(momentId, ch.name)
                        if (comment.isNotEmpty()) {
                            db.insertMomentComment(
                                MomentComment(
                                    momentId = momentId,
                                    authorId = ch.id,
                                    authorName = ch.name,
                                    replyToName = null,
                                    text = comment
                                )
                            )
                        }
                        if (liked || comment.isNotEmpty()) {
                            val dateTag = ScheduleEngine.todayStr()
                            val act = if (comment.isNotEmpty()) "点了赞并评论「$comment」" else "点了赞"
                            writeMomentMemory(
                                appCtx, ch.id,
                                "$dateTag 看到${Prefs.myName()}发了朋友圈「${moment.text.take(30)}」，我$act",
                                "看${Prefs.myName()}朋友圈,朋友圈互动,${moment.text.take(10)}",
                                5
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "reactToUserMomentAsync failed", e)
            }
        }
    }

    private fun writeMomentMemory(ctx: Context, charId: String, content: String, keywords: String, importance: Int) {
        val db = AppDatabase.get(ctx)
        val ch = db.getCharacter(charId) ?: return
        if (!Prefs.memoryGlobalEnabled() || !ch.memoryEnabled) return
        val now = System.currentTimeMillis()
        val embProvider = db.getDefaultProvider(ProviderKind.EMBEDDING)
        val vec = if (embProvider != null && embProvider.baseUrl.isNotBlank()) {
            EmbeddingClient.embed(embProvider, MemoryEngine.buildEmbeddingText(content, keywords, now)).getOrNull()
        } else null
        db.insertMemory(
            MemoryItem(
                characterId = charId,
                content = content,
                keywords = keywords,
                category = "朋友圈",
                importance = importance,
                pinned = false,
                embedding = vec,
                createdAt = now,
                updatedAt = now,
                lastRecalledAt = now
            )
        )
    }
}
