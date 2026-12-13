package com.aichat.local.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.aichat.local.R
import com.aichat.local.data.ConfigBackup
import com.aichat.local.data.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GeneralSettingsActivity : AppCompatActivity() {

    private val themeNames = arrayOf("跟随系统", "浅色模式", "深色模式")
    private var exportIncludeChars = true
    private var exportIncludeApiKeys = false

    private val ringtoneLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val pickedUri: android.net.Uri? = res.data?.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (pickedUri == null) {
                Prefs.setNotifyRingtoneUri("")
                Prefs.setNotifyRingtoneName("静音")
                Prefs.setNotifySoundOn(false)
                findViewById<SwitchCompat>(R.id.swNotifySound).isChecked = false
            } else {
                Prefs.setNotifyRingtoneUri(pickedUri.toString())
                val title = try {
                    android.media.RingtoneManager.getRingtone(this, pickedUri)?.getTitle(this).orEmpty()
                } catch (_: Exception) { "" }
                Prefs.setNotifyRingtoneName(title.ifBlank { "自定义提示音" })
                Prefs.setNotifySoundOn(true)
                findViewById<SwitchCompat>(R.id.swNotifySound).isChecked = true
            }
            com.aichat.local.App.ensureNotificationChannel(this, Prefs.notifySoundOn(), Prefs.notifyVibrateOn(), Prefs.notifyRingtoneUri())
            findViewById<TextView>(R.id.tvNotifyRingtone).text = Prefs.notifyRingtoneName()
            Toast.makeText(this, "已更新通知提示音：${Prefs.notifyRingtoneName()}", Toast.LENGTH_SHORT).show()
        }
    }

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val json = ConfigBackup.exportJson(this, exportIncludeChars, exportIncludeApiKeys)
            contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            Toast.makeText(this, "配置文件已导出", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "导出失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return@registerForActivityResult
            ConfigBackup.importJson(this, raw).onSuccess { msg ->
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                findViewById<TextView>(R.id.tvTheme).text = themeNames[Prefs.themeMode()]
                findViewById<SwitchCompat>(R.id.swNotify).isChecked = Prefs.notifyOn()
                findViewById<SwitchCompat>(R.id.swNotifySound).isChecked = Prefs.notifySoundOn()
                findViewById<SwitchCompat>(R.id.swNotifyVibrate).isChecked = Prefs.notifyVibrateOn()
            }.onFailure { err ->
                Toast.makeText(this, err.message ?: "导入失败", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "读取文件失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_general_settings)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        val tvTheme = findViewById<TextView>(R.id.tvTheme)
        tvTheme.text = themeNames[Prefs.themeMode()]
        findViewById<View>(R.id.rowTheme).setOnClickListener {
            ModernSheet.showSingleChoice(this, "深色模式", themeNames, Prefs.themeMode()) { w ->
                Prefs.setThemeMode(w)
                tvTheme.text = themeNames[w]
            }
        }

        val swNotify = findViewById<SwitchCompat>(R.id.swNotify)
        swNotify.isChecked = Prefs.notifyOn()
        swNotify.setOnCheckedChangeListener { _, checked -> Prefs.setNotifyOn(checked) }
        findViewById<View>(R.id.rowNotify).setOnClickListener { swNotify.toggle() }

        val swNotifySound = findViewById<SwitchCompat>(R.id.swNotifySound)
        swNotifySound.isChecked = Prefs.notifySoundOn()
        swNotifySound.setOnCheckedChangeListener { _, checked ->
            Prefs.setNotifySoundOn(checked)
            com.aichat.local.App.ensureNotificationChannel(this, checked, Prefs.notifyVibrateOn(), Prefs.notifyRingtoneUri())
        }
        findViewById<View>(R.id.rowNotifySound).setOnClickListener { swNotifySound.toggle() }

        val swNotifyVibrate = findViewById<SwitchCompat>(R.id.swNotifyVibrate)
        swNotifyVibrate.isChecked = Prefs.notifyVibrateOn()
        swNotifyVibrate.setOnCheckedChangeListener { _, checked ->
            Prefs.setNotifyVibrateOn(checked)
            com.aichat.local.App.ensureNotificationChannel(this, Prefs.notifySoundOn(), checked, Prefs.notifyRingtoneUri())
        }
        findViewById<View>(R.id.rowNotifyVibrate).setOnClickListener { swNotifyVibrate.toggle() }

        findViewById<TextView>(R.id.tvNotifyRingtone).text = Prefs.notifyRingtoneName()
        findViewById<View>(R.id.rowNotifyRingtone).setOnClickListener {
            val curStr = Prefs.notifyRingtoneUri()
            val curUri = if (curStr.isNotBlank()) android.net.Uri.parse(curStr)
            else android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
            val intent = android.content.Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_NOTIFICATION)
                putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "选择新消息提示音")
                putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, curUri)
            }
            try {
                ringtoneLauncher.launch(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "当前设备不支持系统铃声选择器", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<View>(R.id.rowSystemNotifChannel).setOnClickListener {
            val chId = com.aichat.local.App.ensureNotificationChannel(this, Prefs.notifySoundOn(), Prefs.notifyVibrateOn(), Prefs.notifyRingtoneUri())
            val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                android.content.Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                    putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, chId)
                }
            } else {
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.parse("package:$packageName")
                }
            }
            try { startActivity(intent) } catch (_: Exception) {
                Toast.makeText(this, "请前往系统设置 → 应用管理 → 星语 → 通知管理", Toast.LENGTH_LONG).show()
            }
        }

        val swKeepAlive = findViewById<SwitchCompat>(R.id.swKeepAlive)
        swKeepAlive.isChecked = Prefs.keepAliveEnabled()
        swKeepAlive.setOnCheckedChangeListener { _, checked ->
            Prefs.setKeepAliveEnabled(checked)
            com.aichat.local.worker.KeepAliveService.syncState(this)
            Toast.makeText(this, if (checked) "已开启后台常驻保活服务" else "已关闭后台常驻保活服务", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.rowKeepAlive).setOnClickListener { swKeepAlive.toggle() }

        findViewById<View>(R.id.rowBatteryWhitelist).setOnClickListener {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                val pm = getSystemService(android.os.PowerManager::class.java)
                if (pm.isIgnoringBatteryOptimizations(packageName)) {
                    Toast.makeText(this, "已加入系统电池优化白名单", Toast.LENGTH_SHORT).show()
                } else {
                    try {
                        startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = android.net.Uri.parse("package:$packageName")
                            }
                        )
                    } catch (_: Exception) {
                        try {
                            startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        } catch (_: Exception) {
                            Toast.makeText(this, "请手动前往系统电池设置将星语设为「无限制」", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        refreshBatteryStatus()

        refreshAccentPreview()
        findViewById<View>(R.id.rowAccentColor).setOnClickListener { showAccentPicker() }

        findViewById<View>(R.id.rowExportConfig).setOnClickListener {
            val dateStr = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
            ModernSheet.showActionMenu(
                this,
                "导出配置文件",
                arrayOf(
                    "安全分享（隐藏 API Key，含供应商与策略）",
                    "完整备份（含 API Key + 策略 + 角色卡，仅限自用）",
                    "完整备份（含 API Key + 策略，不含角色卡）"
                )
            ) { w ->
                when (w) {
                    0 -> { exportIncludeChars = false; exportIncludeApiKeys = false }
                    1 -> { exportIncludeChars = true; exportIncludeApiKeys = true }
                    else -> { exportIncludeChars = false; exportIncludeApiKeys = true }
                }
                val suffix = if (exportIncludeApiKeys) "full" else "safe"
                exportLauncher.launch("xingyu_config_${suffix}_$dateStr.json")
            }
        }
        findViewById<View>(R.id.rowImportConfig).setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "*/*"))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshBatteryStatus()
    }

    private fun refreshBatteryStatus() {
        val tv = findViewById<TextView>(R.id.tvBatteryStatus) ?: return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            val pm = getSystemService(android.os.PowerManager::class.java)
            val ignored = try { pm.isIgnoringBatteryOptimizations(packageName) } catch (_: Exception) { false }
            tv.text = if (ignored) "已开启（推荐）" else "未开启 · 点击授权"
            tv.setTextColor(if (ignored) ThemeManager.accent() else resources.getColor(R.color.wx_text_secondary, theme))
        } else {
            tv.text = "无需设置"
        }
    }

    private fun refreshAccentPreview() {
        val p = ThemeManager.current()
        findViewById<TextView>(R.id.tvAccentName).text = p.name
        findViewById<View>(R.id.viewAccentDot).background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(p.accent)
        }
    }

    private fun showAccentPicker() {
        val d = resources.displayMetrics.density
        val sv = ScrollView(this)
        val grid = GridLayout(this).apply {
            columnCount = 4
            setPadding((16 * d).toInt(), (18 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
        }
        var dlg: AlertDialog? = null
        val curKey = Prefs.accentColorKey()
        for (p in ThemeManager.allPalettes()) {
            val isCustom = p.key.startsWith("custom_")
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding((6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt())
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                }
            }
            val dot = View(this).apply {
                val sz = (40 * d).toInt()
                layoutParams = LinearLayout.LayoutParams(sz, sz)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(p.accent)
                    if (p.key == curKey) setStroke((3 * d).toInt(), Color.WHITE)
                }
            }
            val label = TextView(this).apply {
                text = p.name.take(5)
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(0, (6 * d).toInt(), 0, 0)
                setTextColor(if (p.key == curKey) p.accent else resources.getColor(R.color.wx_text_secondary, theme))
            }
            item.addView(dot)
            item.addView(label)
            item.setOnClickListener {
                Prefs.setAccentColorKey(p.key)
                refreshAccentPreview()
                ThemeManager.applyToActivity(this)
                Toast.makeText(this, "已切换主题色：${p.name}", Toast.LENGTH_SHORT).show()
                dlg?.dismiss()
            }
            if (isCustom) {
                item.setOnLongClickListener {
                    AlertDialog.Builder(this)
                        .setTitle("删除自定义主题「${p.name}」？")
                        .setPositiveButton("删除") { _, _ ->
                            ThemeManager.deleteCustomPalette(p.key)
                            refreshAccentPreview()
                            ThemeManager.applyToActivity(this)
                            dlg?.dismiss()
                            showAccentPicker()
                        }
                        .setNegativeButton("取消", null)
                        .show()
                    true
                }
            }
            grid.addView(item)
        }
        sv.addView(grid)
        dlg = AlertDialog.Builder(this)
            .setTitle("选择全局主题颜色（长按自定义色可删除）")
            .setView(sv)
            .setPositiveButton("+ 自定义颜色") { _, _ -> showCustomColorPaletteDialog() }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun showCustomColorPaletteDialog() {
        val d = resources.displayMetrics.density
        var pickedColor = ThemeManager.accent()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((18 * d).toInt(), (12 * d).toInt(), (18 * d).toInt(), (8 * d).toInt())
        }
        val paletteView = ColorPaletteView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (240 * d).toInt())
            setColor(pickedColor)
        }
        val previewRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * d).toInt(), (10 * d).toInt(), (8 * d).toInt(), (10 * d).toInt())
        }
        val previewDot = View(this).apply {
            val sz = (28 * d).toInt()
            layoutParams = LinearLayout.LayoutParams(sz, sz)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pickedColor)
            }
        }
        val tvHex = TextView(this).apply {
            text = String.format("#%06X", 0xFFFFFF and pickedColor)
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(resources.getColor(R.color.wx_text_primary, theme))
            setPadding((12 * d).toInt(), 0, 0, 0)
        }
        previewRow.addView(previewDot)
        previewRow.addView(tvHex)

        val etName = EditText(this).apply {
            hint = "给这个主题颜色起个名字（如：海盐蓝）"
            isSingleLine = true
            setBackgroundResource(R.drawable.bg_input_box)
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
        }

        paletteView.onColorChanged = { c ->
            pickedColor = c
            previewDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
            }
            tvHex.text = String.format("#%06X", 0xFFFFFF and c)
        }

        box.addView(paletteView)
        box.addView(previewRow)
        box.addView(etName)

        AlertDialog.Builder(this)
            .setTitle("自定义主题颜色")
            .setView(box)
            .setPositiveButton("保存并应用") { _, _ ->
                val name = etName.text.toString().trim().ifEmpty {
                    String.format("#%06X", 0xFFFFFF and pickedColor)
                }
                val saved = ThemeManager.addCustomPalette(name, pickedColor)
                Prefs.setAccentColorKey(saved.key)
                refreshAccentPreview()
                ThemeManager.applyToActivity(this)
                Toast.makeText(this, "已保存并应用主题：${saved.name}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
