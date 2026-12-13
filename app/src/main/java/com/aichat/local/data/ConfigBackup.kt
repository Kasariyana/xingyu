package com.aichat.local.data

import android.content.Context
import com.aichat.local.model.Character
import com.aichat.local.model.ProviderConfig
import com.aichat.local.model.ProviderKind
import org.json.JSONArray
import org.json.JSONObject

/**
 * 配置文件导出与导入（JSON）：包含全部供应商（LLM/TTS/ASR/Embedding/Rerank）、全局策略与角色卡配置。
 */
object ConfigBackup {

    fun exportJson(
        ctx: Context,
        includeCharacters: Boolean = true,
        includeApiKeys: Boolean = false
    ): String {
        val db = AppDatabase.get(ctx)
        val root = JSONObject()
        root.put("app", "xingyu_local_ai_chat")
        root.put("version", 2)
        root.put("keys_masked", !includeApiKeys)
        root.put("exported_at", System.currentTimeMillis())

        val provArr = JSONArray()
        val kinds = listOf(ProviderKind.LLM, ProviderKind.TTS, ProviderKind.ASR, ProviderKind.IMAGE, ProviderKind.EMBEDDING, ProviderKind.RERANK)
        for (k in kinds) {
            for (p in db.getProviders(k)) {
                provArr.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("kind", p.kind)
                        .put("name", p.name)
                        .put("presetKey", p.presetKey)
                        .put("protocol", p.protocol)
                        .put("baseUrl", p.baseUrl)
                        .put("apiKey", if (includeApiKeys) p.apiKey else "")
                        .put("model", p.model)
                        .put("defaultVoice", p.defaultVoice)
                        .put("temperature", p.temperature.toDouble())
                        .put("maxTokens", p.maxTokens)
                        .put("supportVision", p.supportVision)
                        .put("isDefault", p.isDefault)
                        .put("modelsJson", p.modelsJson)
                )
            }
        }
        root.put("providers", provArr)

        val prefsObj = JSONObject()
            .put("myName", Prefs.myName())
            .put("themeMode", Prefs.themeMode())
            .put("accentColorKey", Prefs.accentColorKey())
            .put("customPalettesJson", Prefs.customPalettesJson())
            .put("notifyOn", Prefs.notifyOn())
            .put("notifySoundOn", Prefs.notifySoundOn())
            .put("notifyVibrateOn", Prefs.notifyVibrateOn())
            .put("splitParagraphBubbles", Prefs.splitParagraphBubbles())
            .put("splitRule", Prefs.splitRule())
            .put("streamSegmentEnabled", Prefs.streamSegmentEnabled())
            .put("creatorAssistantProviderId", Prefs.creatorAssistantProviderId())
            .put("searchEngine", Prefs.searchEngine())
            .put("searxngUrl", Prefs.searxngUrl())
            .put("searxngApiKey", if (includeApiKeys) Prefs.searxngApiKey() else "")
            .put("tavilyBaseUrl", Prefs.tavilyBaseUrl())
            .put("tavilyApiKey", if (includeApiKeys) Prefs.tavilyApiKey() else "")
            .put("searchMaxResults", Prefs.searchMaxResults())
            .put("searchSummaryProviderId", Prefs.searchSummaryProviderId())
            .put("dndEnabled", Prefs.dndEnabled())
            .put("dndStartHour", Prefs.dndStartHour())
            .put("dndEndHour", Prefs.dndEndHour())
            .put("padDecayHours", Prefs.padDecayHours().toDouble())
            .put("padMaxStep", Prefs.padMaxStep().toDouble())
            .put("lifeEngineProviderId", Prefs.lifeEngineProviderId())
            .put("scheduleProviderId", Prefs.scheduleProviderId())
            .put("proactiveProviderId", Prefs.proactiveProviderId())
            .put("asrMode", Prefs.asrMode())
            .put("asrModelUrl", Prefs.asrModelUrl())
            .put("bargeInThreshold", Prefs.bargeInThreshold())
            .put("memoryGlobalEnabled", Prefs.memoryGlobalEnabled())
            .put("rerankEnabled", Prefs.rerankEnabled())
            .put("memorySummaryProviderId", Prefs.memorySummaryProviderId())
            .put("memorySummaryPrompt", Prefs.memorySummaryPrompt())
            .put("memoryTriggerTurns", Prefs.memoryTriggerTurns())
            .put("memoryKeywordCount", Prefs.memoryKeywordCount())
            .put("weightVector", Prefs.weightVector().toDouble())
            .put("weightKeyword", Prefs.weightKeyword().toDouble())
            .put("weightImportance", Prefs.weightImportance().toDouble())
            .put("weightRecency", Prefs.weightRecency().toDouble())
            .put("forgettingEnabled", Prefs.forgettingEnabled())
            .put("forgetHalfLifeDays", Prefs.forgetHalfLifeDays().toDouble())
            .put("forgetMinRetention", Prefs.forgetMinRetention().toDouble())
            .put("forgetGraceDays", Prefs.forgetGraceDays())
            .put("maxMemoriesPerCharacter", Prefs.maxMemoriesPerCharacter())
            .put("overwriteEnabled", Prefs.overwriteEnabled())
            .put("overwriteSimThreshold", Prefs.overwriteSimThreshold().toDouble())
            .put("skillRemindEnabled", Prefs.skillRemindEnabled())
            .put("skillWeatherEnabled", Prefs.skillWeatherEnabled())
            .put("skillDefaultCity", Prefs.skillDefaultCity())
            .put("skillFetchUrlEnabled", Prefs.skillFetchUrlEnabled())
            .put("skillTodoEnabled", Prefs.skillTodoEnabled())
        root.put("prefs", prefsObj)

        val skillsArr = JSONArray()
        for (s in db.getSkills()) {
            skillsArr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("kind", s.kind)
                    .put("description", s.description)
                    .put("triggers", s.triggers)
                    .put("content", s.content)
                    .put("httpMethod", s.httpMethod)
                    .put("httpUrl", s.httpUrl)
                    .put("httpHeaders", s.httpHeaders)
                    .put("enabled", s.enabled)
            )
        }
        root.put("skills", skillsArr)

        if (includeCharacters) {
            val charArr = JSONArray()
            for (c in db.getAllCharacters()) {
                charArr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("name", c.name)
                        .put("appearance", c.appearance)
                        .put("systemPrompt", c.systemPrompt)
                        .put("replyRules", c.replyRules)
                        .put("exampleDialogue", c.exampleDialogue)
                        .put("worldInfo", c.worldInfo)
                        .put("greeting", c.greeting)
                        .put("userRelation", c.userRelation)
                        .put("llmProviderId", c.llmProviderId)
                        .put("ttsProviderId", c.ttsProviderId)
                        .put("ttsVoice", c.ttsVoice)
                        .put("ttsStyle", c.ttsStyle)
                        .put("ttsAutoVoiceMode", c.ttsAutoVoiceMode)
                    .put("ttsAutoFreq", c.ttsAutoFreq)
                        .put("splitBubbles", c.splitBubbles)
                        .put("splitRule", c.splitRule)
                        .put("streamSegment", c.streamSegment)
                        .put("imageGenEnabled", c.imageGenEnabled)
                        .put("imageGenFreq", c.imageGenFreq)
                        .put("webSearchEnabled", c.webSearchEnabled)
                        .put("padEnabled", c.padEnabled)
                        .put("padBaseP", c.padBaseP.toDouble())
                        .put("padBaseA", c.padBaseA.toDouble())
                        .put("padBaseD", c.padBaseD.toDouble())
                        .put("scheduleEnabled", c.scheduleEnabled)
                        .put("delayReplyEnabled", c.delayReplyEnabled)
                        .put("busyDelayMinSec", c.busyDelayMinSec)
                        .put("busyDelayMaxSec", c.busyDelayMaxSec)
                        .put("wakeUpOnPoke", c.wakeUpOnPoke)
                        .put("proactiveEnabled", c.proactiveEnabled)
                        .put("proactiveLevel", c.proactiveLevel)
                        .put("proactiveCooldownMin", c.proactiveCooldownMin)
                        .put("proactiveDailyLimit", c.proactiveDailyLimit)
                        .put("momentsEnabled", c.momentsEnabled)
                        .put("momentsWithImage", c.momentsWithImage)
                        .put("momentsCooldownMin", c.momentsCooldownMin)
                        .put("momentsDailyLimit", c.momentsDailyLimit)
                        .put("contextTurns", c.contextTurns)
                        .put("memoryEnabled", c.memoryEnabled)
                        .put("memoryInjectCount", c.memoryInjectCount)
                )
            }
            root.put("characters", charArr)
        }
        return root.toString(2)
    }

    fun importJson(ctx: Context, raw: String): Result<String> {
        return try {
            val root = JSONObject(raw)
            val db = AppDatabase.get(ctx)
            var provCount = 0
            var charCount = 0

            val provArr = root.optJSONArray("providers")
            if (provArr != null) {
                for (i in 0 until provArr.length()) {
                    val o = provArr.optJSONObject(i) ?: continue
                    val pid = o.optString("id").ifBlank { ProviderConfig.newId() }
                    val importedKey = o.optString("apiKey", "")
                    val effectiveKey = if (importedKey.isNotBlank()) importedKey else (db.getProvider(pid)?.apiKey ?: "")
                    val p = ProviderConfig(
                        id = pid,
                        kind = o.optString("kind", ProviderKind.LLM),
                        name = o.optString("name", "导入配置"),
                        presetKey = o.optString("presetKey", "custom"),
                        protocol = o.optString("protocol", ""),
                        baseUrl = o.optString("baseUrl", ""),
                        apiKey = effectiveKey,
                        model = o.optString("model", ""),
                        defaultVoice = o.optString("defaultVoice", ""),
                        temperature = o.optDouble("temperature", 0.7).toFloat(),
                        maxTokens = o.optInt("maxTokens", 2048),
                        supportVision = o.optBoolean("supportVision", false),
                        isDefault = o.optBoolean("isDefault", false),
                        modelsJson = o.optString("modelsJson", "")
                    )
                    db.upsertProvider(p)
                    provCount++
                }
            }

            root.optJSONObject("prefs")?.let { o ->
                if (o.has("myName")) Prefs.setMyName(o.optString("myName", "我"))
                if (o.has("themeMode")) Prefs.setThemeMode(o.optInt("themeMode", 0))
                if (o.has("accentColorKey")) Prefs.setAccentColorKey(o.optString("accentColorKey", "indigo"))
                if (o.has("customPalettesJson")) Prefs.setCustomPalettesJson(o.optString("customPalettesJson", "[]"))
                if (o.has("notifyOn")) Prefs.setNotifyOn(o.optBoolean("notifyOn", true))
                if (o.has("notifySoundOn")) Prefs.setNotifySoundOn(o.optBoolean("notifySoundOn", true))
                if (o.has("notifyVibrateOn")) Prefs.setNotifyVibrateOn(o.optBoolean("notifyVibrateOn", true))
                if (o.has("splitParagraphBubbles")) Prefs.setSplitParagraphBubbles(o.optBoolean("splitParagraphBubbles", false))
                if (o.has("splitRule")) Prefs.setSplitRule(o.optString("splitRule", "blank_line"))
                if (o.has("streamSegmentEnabled")) Prefs.setStreamSegmentEnabled(o.optBoolean("streamSegmentEnabled", false))
                if (o.has("creatorAssistantProviderId")) Prefs.setCreatorAssistantProviderId(o.optString("creatorAssistantProviderId", ""))
                if (o.has("searchEngine")) Prefs.setSearchEngine(o.optString("searchEngine", "tavily"))
                if (o.has("searxngUrl")) Prefs.setSearxngUrl(o.optString("searxngUrl", ""))
                if (o.has("searxngApiKey")) {
                    val k = o.optString("searxngApiKey", "")
                    if (k.isNotBlank()) Prefs.setSearxngApiKey(k)
                }
                if (o.has("tavilyBaseUrl")) Prefs.setTavilyBaseUrl(o.optString("tavilyBaseUrl", "https://api.tavily.com/search"))
                if (o.has("tavilyApiKey")) {
                    val k = o.optString("tavilyApiKey", "")
                    if (k.isNotBlank()) Prefs.setTavilyApiKey(k)
                }
                if (o.has("searchMaxResults")) Prefs.setSearchMaxResults(o.optInt("searchMaxResults", 5))
                if (o.has("searchSummaryProviderId")) Prefs.setSearchSummaryProviderId(o.optString("searchSummaryProviderId", ""))
                if (o.has("dndEnabled")) Prefs.setDndEnabled(o.optBoolean("dndEnabled", true))
                if (o.has("dndStartHour")) Prefs.setDndStartHour(o.optInt("dndStartHour", 23))
                if (o.has("dndEndHour")) Prefs.setDndEndHour(o.optInt("dndEndHour", 8))
                if (o.has("padDecayHours")) Prefs.setPadDecayHours(o.optDouble("padDecayHours", 6.0).toFloat())
                if (o.has("padMaxStep")) Prefs.setPadMaxStep(o.optDouble("padMaxStep", 0.25).toFloat())
                if (o.has("lifeEngineProviderId")) Prefs.setLifeEngineProviderId(o.optString("lifeEngineProviderId", ""))
                if (o.has("scheduleProviderId")) Prefs.setScheduleProviderId(o.optString("scheduleProviderId", ""))
                if (o.has("proactiveProviderId")) Prefs.setProactiveProviderId(o.optString("proactiveProviderId", ""))
                if (o.has("asrMode")) Prefs.setAsrMode(o.optInt("asrMode", 0))
                if (o.has("asrModelUrl")) Prefs.setAsrModelUrl(o.optString("asrModelUrl", Prefs.asrModelUrl()))
                if (o.has("bargeInThreshold")) Prefs.setBargeInThreshold(o.optInt("bargeInThreshold", 1650))
                if (o.has("memoryGlobalEnabled")) Prefs.setMemoryGlobalEnabled(o.optBoolean("memoryGlobalEnabled", true))
                if (o.has("rerankEnabled")) Prefs.setRerankEnabled(o.optBoolean("rerankEnabled", true))
                if (o.has("memorySummaryProviderId")) Prefs.setMemorySummaryProviderId(o.optString("memorySummaryProviderId", ""))
                if (o.has("memorySummaryPrompt")) Prefs.setMemorySummaryPrompt(o.optString("memorySummaryPrompt", Prefs.DEFAULT_SUMMARY_PROMPT))
                if (o.has("memoryTriggerTurns")) Prefs.setMemoryTriggerTurns(o.optInt("memoryTriggerTurns", 6))
                if (o.has("memoryKeywordCount")) Prefs.setMemoryKeywordCount(o.optInt("memoryKeywordCount", 5))
                if (o.has("weightVector")) Prefs.setWeightVector(o.optDouble("weightVector", 0.5).toFloat())
                if (o.has("weightKeyword")) Prefs.setWeightKeyword(o.optDouble("weightKeyword", 0.15).toFloat())
                if (o.has("weightImportance")) Prefs.setWeightImportance(o.optDouble("weightImportance", 0.2).toFloat())
                if (o.has("weightRecency")) Prefs.setWeightRecency(o.optDouble("weightRecency", 0.15).toFloat())
                if (o.has("forgettingEnabled")) Prefs.setForgettingEnabled(o.optBoolean("forgettingEnabled", true))
                if (o.has("forgetHalfLifeDays")) Prefs.setForgetHalfLifeDays(o.optDouble("forgetHalfLifeDays", 14.0).toFloat())
                if (o.has("forgetMinRetention")) Prefs.setForgetMinRetention(o.optDouble("forgetMinRetention", 0.18).toFloat())
                if (o.has("forgetGraceDays")) Prefs.setForgetGraceDays(o.optInt("forgetGraceDays", 7))
                if (o.has("maxMemoriesPerCharacter")) Prefs.setMaxMemoriesPerCharacter(o.optInt("maxMemoriesPerCharacter", 500))
                if (o.has("overwriteEnabled")) Prefs.setOverwriteEnabled(o.optBoolean("overwriteEnabled", true))
                if (o.has("overwriteSimThreshold")) Prefs.setOverwriteSimThreshold(o.optDouble("overwriteSimThreshold", 0.88).toFloat())
                if (o.has("skillRemindEnabled")) Prefs.setSkillRemindEnabled(o.optBoolean("skillRemindEnabled", true))
                if (o.has("skillWeatherEnabled")) Prefs.setSkillWeatherEnabled(o.optBoolean("skillWeatherEnabled", true))
                if (o.has("skillDefaultCity")) Prefs.setSkillDefaultCity(o.optString("skillDefaultCity", ""))
                if (o.has("skillFetchUrlEnabled")) Prefs.setSkillFetchUrlEnabled(o.optBoolean("skillFetchUrlEnabled", true))
                if (o.has("skillTodoEnabled")) Prefs.setSkillTodoEnabled(o.optBoolean("skillTodoEnabled", true))
            }

            val skillsArr = root.optJSONArray("skills")
            if (skillsArr != null) {
                for (i in 0 until skillsArr.length()) {
                    val o = skillsArr.optJSONObject(i) ?: continue
                    db.upsertSkill(
                        com.aichat.local.model.SkillItem(
                            id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            name = o.optString("name", "未命名技能"),
                            kind = o.optString("kind", com.aichat.local.model.SkillKind.PROMPT),
                            description = o.optString("description", ""),
                            triggers = o.optString("triggers", ""),
                            content = o.optString("content", ""),
                            httpMethod = o.optString("httpMethod", "GET"),
                            httpUrl = o.optString("httpUrl", ""),
                            httpHeaders = o.optString("httpHeaders", ""),
                            enabled = o.optBoolean("enabled", true)
                        )
                    )
                }
            }

            val charArr = root.optJSONArray("characters")
            if (charArr != null) {
                for (i in 0 until charArr.length()) {
                    val o = charArr.optJSONObject(i) ?: continue
                    val id = o.optString("id").ifBlank { Character.newId() }
                    val existing = db.getCharacter(id)
                    val ch = (existing ?: Character(id = id, name = o.optString("name", "角色"))).copy(
                        name = o.optString("name", existing?.name ?: "角色"),
                        appearance = o.optString("appearance", existing?.appearance ?: ""),
                        systemPrompt = o.optString("systemPrompt", ""),
                        replyRules = o.optString("replyRules", ""),
                        exampleDialogue = o.optString("exampleDialogue", ""),
                        worldInfo = o.optString("worldInfo", ""),
                        greeting = o.optString("greeting", ""),
                        userRelation = o.optString("userRelation", ""),
                        llmProviderId = o.optString("llmProviderId", ""),
                        ttsProviderId = o.optString("ttsProviderId", ""),
                        ttsVoice = o.optString("ttsVoice", ""),
                        ttsStyle = o.optString("ttsStyle", ""),
                        ttsAutoVoiceMode = if (o.has("ttsAutoVoiceMode")) {
                            o.optInt("ttsAutoVoiceMode", 2).coerceIn(0, 2)
                        } else {
                            if (o.optBoolean("ttsAutoVoice", false)) 1 else 2
                        },
                        ttsAutoFreq = o.optInt("ttsAutoFreq", 1).coerceIn(0, 2),
                        splitBubbles = o.optInt("splitBubbles", 0),
                        splitRule = o.optString("splitRule", ""),
                        streamSegment = o.optInt("streamSegment", 0),
                        imageGenEnabled = o.optBoolean("imageGenEnabled", false),
                        imageGenFreq = o.optInt("imageGenFreq", 1),
                        webSearchEnabled = o.optBoolean("webSearchEnabled", false),
                        padEnabled = o.optBoolean("padEnabled", true),
                        padBaseP = o.optDouble("padBaseP", 0.2).toFloat(),
                        padBaseA = o.optDouble("padBaseA", 0.0).toFloat(),
                        padBaseD = o.optDouble("padBaseD", 0.0).toFloat(),
                        scheduleEnabled = o.optBoolean("scheduleEnabled", true),
                        delayReplyEnabled = o.optBoolean("delayReplyEnabled", true),
                        busyDelayMinSec = o.optInt("busyDelayMinSec", 30),
                        busyDelayMaxSec = o.optInt("busyDelayMaxSec", 600),
                        wakeUpOnPoke = o.optBoolean("wakeUpOnPoke", true),
                        proactiveEnabled = o.optBoolean("proactiveEnabled", true),
                        proactiveLevel = o.optInt("proactiveLevel", 1),
                        proactiveCooldownMin = o.optInt("proactiveCooldownMin", 180),
                        proactiveDailyLimit = o.optInt("proactiveDailyLimit", 3),
                        momentsEnabled = o.optBoolean("momentsEnabled", true),
                        momentsWithImage = o.optBoolean("momentsWithImage", false),
                        momentsCooldownMin = o.optInt("momentsCooldownMin", 240),
                        momentsDailyLimit = o.optInt("momentsDailyLimit", 1),
                        contextTurns = o.optInt("contextTurns", 15),
                        memoryEnabled = o.optBoolean("memoryEnabled", true),
                        memoryInjectCount = o.optInt("memoryInjectCount", 5)
                    )
                    db.upsertCharacter(ch)
                    charCount++
                }
            }
            Result.success("导入成功：$provCount 个供应商配置，$charCount 张角色卡，全局策略已同步")
        } catch (e: Exception) {
            Result.failure(RuntimeException("配置文件格式错误：${e.message}"))
        }
    }
}
