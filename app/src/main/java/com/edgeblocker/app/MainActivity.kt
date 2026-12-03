package com.edgeblocker.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * 单页控制面：
 *  - 三个权限卡片（悬浮窗 / 无障碍 / 使用情况访问）
 *  - 总开关
 *  - 遮罩宽度调节（默认 40dp）
 *  - 目标包名列表（默认只有小红书，可自行增删）
 *  - 离开延迟 & UsageStats 复核开关
 *  - 手动贴/摘（调试用）
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tvOverlay: TextView
    private lateinit var tvAccessibility: TextView
    private lateinit var tvUsage: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvWidth: TextView
    private lateinit var tvPackages: TextView
    private lateinit var tvDelay: TextView
    private lateinit var swEnabled: Switch
    private lateinit var swUsage: Switch
    private lateinit var btnManual: Button

    private var prefs = UserPrefs()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(24))
        }
        root.addView(box)

        box.addView(title("右滑屏蔽"))
        box.addView(sub("只在目标应用内拦截屏幕左右边缘的滑动，退出后自动撤销"))

        btnManual = Button(this).apply { text = "刷新状态" }
        box.addView(btnManual)

        box.addView(section("权限"))
        tvOverlay = statusLine(); box.addView(tvOverlay)
        tvAccessibility = statusLine(); box.addView(tvAccessibility)
        tvUsage = statusLine(); box.addView(tvUsage)

        box.addView(section("开关"))
        swEnabled = Switch(this).apply { text = "总开关" }
        box.addView(swEnabled)
        tvStatus = statusLine(); box.addView(tvStatus)

        box.addView(section("遮罩宽度"))
        tvWidth = statusLine(); box.addView(tvWidth)
        val seek = SeekBar(this).apply {
            max = 84          // 12..96
            progress = (Prefs.DEFAULT_WIDTH_DP - 12)
        }
        box.addView(seek)

        box.addView(section("目标应用"))
        tvPackages = statusLine(); box.addView(tvPackages)
        val btnAddPkg = Button(this).apply { text = "添加包名" }
        val btnResetPkg = Button(this).apply { text = "恢复默认（小红书）" }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnAddPkg, LinearLayout.LayoutParams(0, -2, 1f))
            addView(btnResetPkg, LinearLayout.LayoutParams(0, -2, 1f))
        }
        box.addView(row)

        box.addView(section("离开判定"))
        swUsage = Switch(this).apply {
            text = "用使用情况统计复核（推荐）"
        }
        box.addView(swUsage)
        tvDelay = statusLine(); box.addView(tvDelay)
        val seekDelay = SeekBar(this).apply {
            max = 20           // 0..2000ms，步长 100
            progress = (Prefs.DEFAULT_LEAVE_DELAY_MS / 100).toInt()
        }
        box.addView(seekDelay)

        box.addView(section("其他"))
        val btnBattery = Button(this).apply { text = "去电池设置（国产 ROM 必做）" }
        val btnManualAttach = Button(this).apply { text = "强制贴上遮罩（调试）" }
        val btnManualDetach = Button(this).apply { text = "强制摘掉遮罩（调试）" }
        box.addView(btnBattery)
        box.addView(btnManualAttach)
        box.addView(btnManualDetach)

        setContentView(root)

        // ---------- 事件 ----------
        btnManual.setOnClickListener { refresh() }

        btnBattery.setOnClickListener { PermissionGate.openBatteryUnrestricted(this) }

        btnManualAttach.setOnClickListener {
            if (PermissionGate.snapshot(this).overlay) {
                startEdgeService(); EdgeBlockService.attach(this)
                toast("已强制贴上")
            } else toast("先开悬浮窗权限")
        }
        btnManualDetach.setOnClickListener {
            EdgeBlockService.detach(this); toast("已强制摘掉")
        }

        swEnabled.setOnCheckedChangeListener { _, v ->
            lifecycleScope.launch {
                Prefs.setEnabled(this@MainActivity, v)
                EdgeBlockService.reload(this@MainActivity)
                XhsWatchService.instance?.applyPrefs(prefs.copy(enabled = v))
                if (v) {
                    startEdgeService()
                    toast("已开启，等目标应用启动")
                } else {
                    EdgeBlockService.detach(this@MainActivity)
                    toast("已关闭")
                }
                refresh()
            }
        }

        swUsage.setOnCheckedChangeListener { _, v ->
            lifecycleScope.launch {
                Prefs.setUseUsageStats(this@MainActivity, v)
                XhsWatchService.instance?.applyPrefs(prefs.copy(useUsageStats = v))
                refresh()
            }
        }

        seek.setOnSeekBarChangeListener(simpleSeek { p ->
            val dp = 12 + p
            lifecycleScope.launch {
                Prefs.setWidthDp(this@MainActivity, dp)
                EdgeBlockService.reload(this@MainActivity)
                tvWidth.text = "宽度：${dp}dp" + if (dp == Prefs.DEFAULT_WIDTH_DP) "（默认）" else ""
            }
        })

        seekDelay.setOnSeekBarChangeListener(simpleSeek { p ->
            val ms = p * 100L
            lifecycleScope.launch {
                Prefs.setLeaveDelay(this@MainActivity, ms)
                XhsWatchService.instance?.applyPrefs(prefs.copy(leaveDelayMs = ms))
                tvDelay.text = "离开延迟：${ms}ms"
            }
        })

        btnAddPkg.setOnClickListener { showAddPackageDialog() }
        btnResetPkg.setOnClickListener {
            lifecycleScope.launch {
                Prefs.setPackages(this@MainActivity, Prefs.DEFAULT_PACKAGES)
                EdgeBlockService.reload(this@MainActivity)
                XhsWatchService.instance?.applyPrefs(prefs.copy(packages = Prefs.DEFAULT_PACKAGES))
                refresh()
            }
        }

        requestNotifyPermission()
        loadPrefsIntoUi()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ---------- 数据 ----------

    private fun loadPrefsIntoUi() {
        lifecycleScope.launch {
            prefs = Prefs.readPrefs(this@MainActivity)
            swEnabled.isChecked = prefs.enabled
            swUsage.isChecked = prefs.useUsageStats
            tvWidth.text = "宽度：${prefs.widthDp}dp" +
                if (prefs.widthDp == Prefs.DEFAULT_WIDTH_DP) "（默认）" else ""
            tvDelay.text = "离开延迟：${prefs.leaveDelayMs}ms"
            tvPackages.text = "已盯 " + prefs.packages.joinToString("、")
            refresh()
        }
    }

    private fun refresh() {
        val s = PermissionGate.snapshot(this)
        tvOverlay.text = "悬浮窗权限　" + mark(s.overlay) + hint(s.overlay, "点我去开", "")
        tvAccessibility.text = "无障碍服务　" + mark(s.accessibility) +
                hint(s.accessibility, "点我去开", "")
        tvUsage.text = "使用情况访问　" + mark(s.usageStats) +
                hint(s.usageStats, "点我去开（可选）", "未开：离开判定会偏保守")

        tvStatus.text = when {
            !prefs.enabled -> "状态：总开关已关闭"
            !s.coreReady -> "状态：权限不完整，不会生效"
            EdgeBlockService.instance?.isAttached() == true -> "状态：● 遮罩已贴上，右滑被拦"
            else -> "状态：待命中，进入目标应用自动生效"
        }

        tvOverlay.setOnClickListener { if (!s.overlay) PermissionGate.openOverlaySettings(this) }
        tvAccessibility.setOnClickListener { if (!s.accessibility) PermissionGate.openAccessibilitySettings(this) }
        tvUsage.setOnClickListener { if (!s.usageStats) PermissionGate.openUsageStatsSettings(this) }
    }

    // ---------- 添加包名 ----------

    private fun showAddPackageDialog() {
        val input = EditText(this).apply {
            hint = "com.xingin.xhs"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("添加目标包名")
            .setMessage("多个应用用英文逗号分隔。不确定包名可在应用信息页或用包名查看器查。")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val pkgs = input.text.toString()
                    .split(",", "，", "\n")
                    .map { it.trim() }
                    .filter { it.contains(".") }
                    .toSet()
                if (pkgs.isEmpty()) { toast("没识别到有效包名"); return@setPositiveButton }
                lifecycleScope.launch {
                    val merged = prefs.packages + pkgs
                    Prefs.setPackages(this@MainActivity, merged)
                    EdgeBlockService.reload(this@MainActivity)
                    XhsWatchService.instance?.applyPrefs(prefs.copy(packages = merged))
                    prefs = prefs.copy(packages = merged)
                    tvPackages.text = "已盯 " + merged.joinToString("、")
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    // ---------- 工具 ----------

    private fun startEdgeService() {
        if (!PermissionGate.snapshot(this).overlay) return
        val i = Intent(this, EdgeBlockService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i)
            else startService(i)
        }
    }

    private fun requestNotifyPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 42
                )
            }
        }
    }

    private fun mark(ok: Boolean) = if (ok) "✅ 已开" else "❌ 未开"

    private fun hint(ok: Boolean, ifNot: String, ifYes: String) =
        if (ok) ifYes else "　→ $ifNot"

    private fun section(t: String) = TextView(this).apply {
        text = t
        textSize = 15f
        setTypeface(null, android.graphics.Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(6))
    }

    private fun title(t: String) = TextView(this).apply {
        text = t
        textSize = 24f
        setTypeface(null, android.graphics.Typeface.BOLD)
    }

    private fun sub(t: String) = TextView(this).apply {
        text = t
        textSize = 12f
        setTextColor(0xFF888888.toInt())
        setPadding(0, dp(4), 0, dp(8))
    }

    private fun statusLine() = TextView(this).apply {
        textSize = 14f
        setPadding(0, dp(6), 0, dp(6))
    }

    private fun simpleSeek(onStop: (Int) -> Unit) =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) { onStop(sb!!.progress) }
        }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
