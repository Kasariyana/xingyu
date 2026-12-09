package com.aichat.local.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.CompoundButtonCompat
import com.aichat.local.R
import com.aichat.local.data.Prefs
import org.json.JSONArray
import org.json.JSONObject

data class ThemePalette(
    val key: String,
    val name: String,
    val accent: Int,
    val accentSoft: Int,
    val bubbleSelfLight: Int
)

/**
 * 全局主题颜色管理器：
 * - 提供 8 套精心调校的现代主题色，整个 App 统一配色
 * - 通过 ActivityLifecycleCallbacks 自动统一着色所有主按钮、Switch 开关、SeekBar 滑块与高亮控件
 */
object ThemeManager {

    val PALETTES = listOf(
        ThemePalette("emerald", "翡翠绿", Color.parseColor("#07C160"), Color.parseColor("#2207C160"), Color.parseColor("#95EC69")),
        ThemePalette("indigo", "星夜靛蓝", Color.parseColor("#4F46E5"), Color.parseColor("#224F46E5"), Color.parseColor("#C7D2FE")),
        ThemePalette("ocean", "晴空海蓝", Color.parseColor("#0EA5E9"), Color.parseColor("#220EA5E9"), Color.parseColor("#BAE6FD")),
        ThemePalette("sakura", "樱花粉霞", Color.parseColor("#EC4899"), Color.parseColor("#22EC4899"), Color.parseColor("#FBCFE8")),
        ThemePalette("violet", "暮光紫罗兰", Color.parseColor("#8B5CF6"), Color.parseColor("#228B5CF6"), Color.parseColor("#DDD6FE")),
        ThemePalette("amber", "暖阳琥珀", Color.parseColor("#F59E0B"), Color.parseColor("#22F59E0B"), Color.parseColor("#FDE68A")),
        ThemePalette("teal", "薄荷青瓷", Color.parseColor("#14B8A6"), Color.parseColor("#2214B8A6"), Color.parseColor("#99F6E4")),
        ThemePalette("coral", "珊瑚绯红", Color.parseColor("#EF4444"), Color.parseColor("#22EF4444"), Color.parseColor("#FECACA"))
    )

    fun customPalettes(): List<ThemePalette> {
        val out = mutableListOf<ThemePalette>()
        try {
            val arr = JSONArray(Prefs.customPalettesJson())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val key = o.optString("key").trim()
                val name = o.optString("name").trim()
                val hex = o.optString("accentHex").trim()
                if (key.isEmpty() || name.isEmpty() || hex.isEmpty()) continue
                val accent = try { Color.parseColor(hex) } catch (_: Exception) { continue }
                out.add(buildPalette(key, name, accent))
            }
        } catch (_: Exception) {}
        return out
    }

    fun allPalettes(): List<ThemePalette> = PALETTES + customPalettes()

    fun addCustomPalette(name: String, accent: Int): ThemePalette {
        val key = "custom_${System.currentTimeMillis()}"
        val hex = String.format("#%06X", 0xFFFFFF and accent)
        val arr = try { JSONArray(Prefs.customPalettesJson()) } catch (_: Exception) { JSONArray() }
        arr.put(JSONObject().put("key", key).put("name", name.trim()).put("accentHex", hex))
        Prefs.setCustomPalettesJson(arr.toString())
        return buildPalette(key, name.trim(), accent)
    }

    fun deleteCustomPalette(key: String) {
        val arr = try { JSONArray(Prefs.customPalettesJson()) } catch (_: Exception) { return }
        val next = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("key") != key) next.put(o)
        }
        Prefs.setCustomPalettesJson(next.toString())
        if (Prefs.accentColorKey() == key) Prefs.setAccentColorKey("indigo")
    }

    private fun buildPalette(key: String, name: String, accent: Int): ThemePalette {
        val r = Color.red(accent)
        val g = Color.green(accent)
        val b = Color.blue(accent)
        val soft = Color.argb(0x22, r, g, b)
        val bubble = Color.rgb(
            (r + (255 - r) * 0.72f).toInt().coerceIn(0, 255),
            (g + (255 - g) * 0.72f).toInt().coerceIn(0, 255),
            (b + (255 - b) * 0.72f).toInt().coerceIn(0, 255)
        )
        return ThemePalette(key, name, accent, soft, bubble)
    }

    fun current(): ThemePalette {
        val k = Prefs.accentColorKey()
        return allPalettes().firstOrNull { it.key == k } ?: PALETTES.first { it.key == "indigo" }
    }

    fun accent(): Int = current().accent
    fun accentSoft(): Int = current().accentSoft

    fun pillDrawable(color: Int, radiusDp: Float, density: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(color)
        }

    fun applyPrimaryButton(v: View, radiusDp: Float = 8f) {
        val d = v.resources.displayMetrics.density
        v.background = pillDrawable(accent(), radiusDp, d)
    }

    fun applySwitch(sw: SwitchCompat) {
        val c = accent()
        val isNight = (sw.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val offTrack = if (isNight) Color.parseColor("#525660") else Color.parseColor("#CCCCCC")
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
        sw.trackTintList = ColorStateList(states, intArrayOf(c, offTrack))
    }

    fun applyNativeSwitch(sw: Switch) {
        val c = accent()
        val isNight = (sw.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val offTrack = if (isNight) Color.parseColor("#525660") else Color.parseColor("#CCCCCC")
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
        sw.trackTintList = ColorStateList(states, intArrayOf(c, offTrack))
    }

    fun applySeekBar(sb: SeekBar) {
        val c = accent()
        val softBg = Color.argb(64, Color.red(c), Color.green(c), Color.blue(c))
        sb.progressTintList = ColorStateList.valueOf(c)
        sb.secondaryProgressTintList = ColorStateList.valueOf(c)
        sb.progressBackgroundTintList = ColorStateList.valueOf(softBg)
        sb.thumbTintList = ColorStateList.valueOf(c)
        sb.splitTrack = false
    }

    fun applyCheckable(btn: android.widget.CompoundButton) {
        val c = accent()
        val isNight = (btn.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val off = if (isNight) Color.parseColor("#7A808D") else Color.parseColor("#888888")
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        CompoundButtonCompat.setButtonTintList(btn, ColorStateList(states, intArrayOf(c, off)))
    }

    private val PRIMARY_BTN_IDS = setOf(
        R.id.btnSave, R.id.btnSend, R.id.btnSendPreview, R.id.btnSendEdit, R.id.btnConfirmAvatar,
        R.id.btnAddMem, R.id.btnAdd, R.id.btnSummarizeNow, R.id.btnAiCreator, R.id.btnGenerate,
        R.id.btnEmptyAdd
    )

    private val ACCENT_TEXT_IDS = setOf(
        R.id.btnTest, R.id.btnFetchModels, R.id.btnPickDate, R.id.btnPickVoice,
        R.id.btnImportTavern, R.id.tvAssistantModel, R.id.tvStatVec,
        R.id.btnTestSearch, R.id.tvEngine, R.id.callStatus
    )

    /**
     * 自动遍历 Activity 视图树，将所有 Switch、SeekBar、CheckBox、主按钮与强调色文字统一到当前主题色。
     */
    fun applyToActivity(activity: Activity) {
        val root = activity.window?.decorView ?: return
        applyRecursive(root)
    }

    fun applyToView(view: View) {
        applyRecursive(view)
    }

    private fun applyRecursive(v: View) {
        when (v) {
            is SwitchCompat -> applySwitch(v)
            is Switch -> applyNativeSwitch(v)
            is SeekBar -> applySeekBar(v)
            is CheckBox -> applyCheckable(v)
            is RadioButton -> applyCheckable(v)
        }
        if (v is TextView && v.id in PRIMARY_BTN_IDS) {
            applyPrimaryButton(v, 6f)
        } else if (v is TextView && v.id in ACCENT_TEXT_IDS) {
            v.setTextColor(accent())
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                applyRecursive(v.getChildAt(i))
            }
        }
    }
}
