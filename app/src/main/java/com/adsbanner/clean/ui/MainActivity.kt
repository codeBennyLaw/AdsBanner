package com.adsbanner.clean.ui

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.adsbanner.clean.BuildConfig
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import com.adsbanner.clean.R
import com.adsbanner.clean.core.AccessibilityHelper
import com.adsbanner.clean.core.Prefs
import com.adsbanner.clean.core.ProtectionStore
import com.adsbanner.clean.core.StatsStore
import com.adsbanner.clean.service.InterceptNotifier
import com.adsbanner.clean.service.KeepAliveService
import com.adsbanner.clean.service.UpdateDownloadService
import com.adsbanner.clean.update.ReleaseCatalog
import com.adsbanner.clean.update.ApkInstaller
import com.adsbanner.clean.update.ReleaseUpdates
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var statusDot: View
    private lateinit var tvServiceState: TextView
    private lateinit var tvServiceHint: TextView
    private lateinit var tvTodayCount: TextView
    private lateinit var tvTotalCount: TextView
    private lateinit var tvStatsMeta: TextView
    private lateinit var tvTargetHint: TextView
    private lateinit var tvBatteryHint: TextView
    private lateinit var tvNotifyHint: TextView
    private lateinit var tvVersion: TextView
    private lateinit var btnCheckUpdate: TextView
    private lateinit var linkRepo: View
    private lateinit var content: PageLayout
    private lateinit var switchSplash: MaterialSwitch
    private lateinit var switchJump: MaterialSwitch
    private lateinit var switchKeepAlive: MaterialSwitch
    private lateinit var switchNotify: MaterialSwitch
    private lateinit var switchInAppAd: MaterialSwitch

    private var binding = false
    private var openingPage = false
    private var releaseNotesDialog: Dialog? = null
    private var installPermissionDialog: Dialog? = null
    private var pendingInstallToken: String? = null
    private val updateWorker = UiWorker()
    private val protectionChanged: () -> Unit = { if (!isFinishing && !isDestroyed) refresh() }
    private val updateChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refreshUpdateButton() }
    private val statsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }
    private val installPermissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val token = pendingInstallToken
        pendingInstallToken = null
        if (ApkInstaller.hasInstallPermission(this)) ApkInstaller.pendingForToken(this, token)?.let(::installApk)
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) KeepAliveService.start(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingInstallToken = savedInstanceState?.getString(STATE_INSTALL_TOKEN)
        TabletEmbedding.register(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        Motion.prepareHome(this)
        applySystemBarAppearance()

        bindViews()
        applyInsets()
        if (savedInstanceState == null) Motion.enter(content)
        setupClicks()
        setupSwitches()
        requestNotificationPermissionIfNeeded()
        handleInstallIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        openingPage = false
        UpdateDownloadService.clearStaleUpdate(this)
        ApkInstaller.pendingPreferences(this).registerOnSharedPreferenceChangeListener(updateChanged)
        refreshUpdateButton()
        ProtectionStore.addPolicyListener(protectionChanged)
        StatsStore.addChangeListener(statsChanged)
        refresh()
        restoreLandscapeLayout()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) restoreLandscapeLayout()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBarAppearance()
        ViewCompat.requestApplyInsets(findViewById(R.id.root))
    }

    private fun restoreLandscapeLayout() {
        if (!TabletEmbedding.willSplit(this)) return
        val root = findViewById<View>(R.id.root) ?: return
        val viewportWidth = window.decorView.width
        if (viewportWidth <= 0 || root.width == viewportWidth) return
        window.decorView.post {
            root.requestLayout()
            root.invalidate()
        }
    }

    override fun onPause() {
        StatsStore.removeChangeListener(statsChanged)
        ProtectionStore.removePolicyListener(protectionChanged)
        ApkInstaller.pendingPreferences(this).unregisterOnSharedPreferenceChangeListener(updateChanged)
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInstallIntent(intent)
    }

    private fun bindViews() {
        statusDot = findViewById(R.id.statusDot)
        tvServiceState = findViewById(R.id.tvServiceState)
        tvServiceHint = findViewById(R.id.tvServiceHint)
        tvTodayCount = findViewById(R.id.tvTodayCount)
        tvTotalCount = findViewById(R.id.tvTotalCount)
        tvStatsMeta = findViewById(R.id.tvStatsMeta)
        tvTargetHint = findViewById(R.id.tvTargetHint)
        tvBatteryHint = findViewById(R.id.tvBatteryHint)
        tvNotifyHint = findViewById(R.id.tvNotifyHint)
        tvVersion = findViewById(R.id.tvVersion)
        linkRepo = findViewById(R.id.linkRepo)
        content = findViewById(R.id.content)
        switchSplash = findViewById(R.id.switchSplash)
        switchJump = findViewById(R.id.switchJump)
        switchKeepAlive = findViewById(R.id.switchKeepAlive)
        switchNotify = findViewById(R.id.switchNotify)
        switchInAppAd = findViewById(R.id.switchInAppAd)

        val versionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.0.1"
        tvVersion.text = "版本 $versionName"
        linkRepo.setOnClickListener { openRepository() }

        btnCheckUpdate = findViewById(R.id.btnCheckUpdate)
        btnCheckUpdate.setOnClickListener { checkForUpdates() }
        if (BuildConfig.DEBUG) {
            btnCheckUpdate.isEnabled = false
            btnCheckUpdate.text = "调试版不支持应用内更新"
        }
        findViewById<View>(R.id.btnReleaseNotes).setOnClickListener {
            if (releaseNotesDialog?.isShowing != true) releaseNotesDialog = ReleaseNotesDialog.show(this)
        }
    }

    override fun onDestroy() {
        updateWorker.close()
        releaseNotesDialog?.dismiss()
        releaseNotesDialog = null
        installPermissionDialog?.dismiss()
        installPermissionDialog = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_INSTALL_TOKEN, pendingInstallToken)
        super.onSaveInstanceState(outState)
    }

    // ------------------------------------------------------------------ 检查更新

    private fun checkForUpdates() {
        if (BuildConfig.DEBUG) return
        if (UpdateDownloadService.isDownloading) { toast("正在下载更新，进度见通知栏"); return }
        ApkInstaller.pending(this)?.let { installApk(it); return }
        if (!btnCheckUpdate.isEnabled) return
        btnCheckUpdate.isEnabled = false
        btnCheckUpdate.text = "检查中…"

        updateWorker.submit({ ReleaseUpdates.check(applicationContext, BuildConfig.VERSION_NAME) }) { outcome ->
            btnCheckUpdate.isEnabled = true
            refreshUpdateButton()
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@submit
            outcome.onSuccess { result ->
                if (UpdateDownloadService.isDownloading) { toast("正在下载更新，进度见通知栏"); return@onSuccess }
                when (result) {
                    is ReleaseCatalog.Result.New -> showUpdateDialog(result)
                    ReleaseCatalog.Result.Current -> toast("当前已是最新版本")
                    is ReleaseCatalog.Result.Failed -> toast("检查失败：${result.reason}")
                }
            }.onFailure { toast("检查失败：${it.message}") }
        }
    }

    private fun showUpdateDialog(info: ReleaseCatalog.Result.New) {
        val view = layoutInflater.inflate(R.layout.dialog_update, null)
        view.findViewById<TextView>(R.id.tvUpdateVersion).text = "版本 ${info.version}"
        val body = view.findViewById<TextView>(R.id.tvUpdateBody)
        ReleaseUpdates.renderMarkdown(this, body, info.notes)

        // 更新说明可能很长，超过半屏就固定高度并可滚动
        val scroll = view.findViewById<ScrollView>(R.id.updateScroll)
        scroll.post {
            val maxHeight = (resources.displayMetrics.heightPixels * 0.5f).toInt()
            if (body.height > maxHeight) {
                scroll.layoutParams = scroll.layoutParams.apply { height = maxHeight }
                scroll.requestLayout()
            }
        }

        OriginDialog.Builder(this, btnCheckUpdate)
            .setTitle("发现新版本")
            .setView(view)
            .setNegativeButton("稍后", null)
            .setPositiveButton("下载更新") { _, _ -> startDownload(info) }
            .show()
    }

    // ------------------------------------------------------------------ 应用内下载更新

    private fun startDownload(info: ReleaseCatalog.Result.New) {
        if (UpdateDownloadService.isDownloading) { toast("正在下载更新，进度见通知栏"); return }
        ApkInstaller.pending(this)?.let { installApk(it); return }
        // 交给前台服务，切出应用也能继续下载
        if (UpdateDownloadService.start(this, info)) toast("已开始下载")
        else toast("无法启动下载，请重新检查更新")
    }

    private fun refreshUpdateButton() {
        if (btnCheckUpdate.isEnabled) {
            btnCheckUpdate.text = if (ApkInstaller.pending(this) != null) "安装更新" else "检查更新"
        }
    }

    private fun handleInstallIntent(intent: Intent?) {
        if (intent?.action != UpdateDownloadService.ACTION_INSTALL_UPDATE) return
        val token = intent.data?.takeIf { it.scheme == UpdateDownloadService.INSTALL_UPDATE_SCHEME }?.schemeSpecificPart
        intent.action = null
        intent.data = null
        if (BuildConfig.DEBUG) return
        ApkInstaller.pendingForToken(this, token)?.let(::installApk)
        UpdateDownloadService.clearStaleUpdate(this)
    }

    private fun installApk(file: File) {
        // Android 8 起安装未知来源应用需要单独授权
        if (!ApkInstaller.hasInstallPermission(this)) {
            if (pendingInstallToken != null || installPermissionDialog?.isShowing == true) return
            val token = ApkInstaller.tokenForPending(this, file) ?: return
            installPermissionDialog = OriginDialog.Builder(this, null)
                .setTitle("需要安装权限")
                .setMessage("系统还没有允许 AdsBanner 安装应用。开启后回到应用即可继续安装。")
                .setNegativeButton("取消", null)
                .setPositiveButton("去设置") { _, _ ->
                    pendingInstallToken = token
                    runCatching { installPermissionLauncher.launch(ApkInstaller.permissionIntent(this)) }
                        .onFailure {
                            pendingInstallToken = null
                            toast("无法打开设置页")
                        }
                }
                .show()
            return
        }

        when (ApkInstaller.launch(this, file)) {
            ApkInstaller.LaunchResult.STARTED -> Unit
            ApkInstaller.LaunchResult.INVALID_PACKAGE -> {
                UpdateDownloadService.clearStaleUpdate(this)
                toast("安装包无效，请重新检查更新")
            }
            ApkInstaller.LaunchResult.UNAVAILABLE -> toast("无法启动安装器")
        }
    }

    private fun openRepository() {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)))
        }.onFailure { toast("没有可用的浏览器") }
    }

    /**
     * 视口铺满窗口，系统栏避让放在滚动内容末尾，避免底部出现固定裁切带。
     * 使用稳定的系统栏尺寸，返回预览临时隐藏导航栏时不重新排版。
     */
    private fun applyInsets() {
        val root = findViewById<View>(R.id.root)
        val topPadding = content.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sidePadding = resources.getDimensionPixelSize(R.dimen.page_gutter)
            val bars = insets.getInsetsIgnoringVisibility(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            content.setPagePadding(
                sidePadding + bars.left,
                topPadding + bars.top,
                sidePadding + bars.right,
                resources.getDimensionPixelSize(R.dimen.page_inset_bottom) + bars.bottom
            )
            insets
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun setupClicks() {
        findViewById<View>(R.id.btnService).setOnClickListener {
            if (ProtectionStore.paused && AccessibilityHelper.isServiceEnabled(this)) ProtectionStore.resume()
            else AccessibilityHelper.openAccessibilitySettings(this)
        }
        findViewById<MaterialCardView>(R.id.cardStats).setOnClickListener { card ->
            if (!TabletEmbedding.willSplit(this)) {
                if (openingPage) return@setOnClickListener
                openingPage = true
            }
            Motion.openPage(this, card, StatsActivity::class.java)
        }
        findViewById<MaterialCardView>(R.id.cardTargets).setOnClickListener { card ->
            if (!TabletEmbedding.willSplit(this)) {
                if (openingPage) return@setOnClickListener
                openingPage = true
            }
            Motion.openPage(this, card, TargetListActivity::class.java)
        }
        findViewById<View>(R.id.cardProtection).setOnClickListener { card ->
            if (!TabletEmbedding.willSplit(this)) {
                if (openingPage) return@setOnClickListener
                openingPage = true
            }
            Motion.openPage(this, card, ProtectionActivity::class.java)
        }
        findViewById<View>(R.id.rowBattery).setOnClickListener { requestIgnoreBatteryOptimization() }
        findViewById<View>(R.id.rowRom).setOnClickListener { showRomGuide() }
        bindNotifyDiagnostics()
    }

    private fun setupSwitches() {
        switchSplash.setOnCheckedChangeListener { _, checked ->
            if (binding) return@setOnCheckedChangeListener
            Prefs.skipSplash = checked
        }
        switchJump.setOnCheckedChangeListener { _, checked ->
            if (binding) return@setOnCheckedChangeListener
            Prefs.jumpGuard = checked
        }
        switchKeepAlive.setOnCheckedChangeListener { _, checked ->
            if (binding) return@setOnCheckedChangeListener
            Prefs.keepAlive = checked
            if (checked) {
                if (hasNotificationPermission()) {
                    KeepAliveService.start(this)
                } else {
                    requestNotificationPermissionIfNeeded(force = true)
                }
            } else {
                KeepAliveService.stop(this)
            }
        }
        switchNotify.setOnCheckedChangeListener { _, checked ->
            if (binding) return@setOnCheckedChangeListener
            Prefs.interceptNotify = checked
            if (checked) {
                requestNotificationPermissionIfNeeded(force = true)
                guidePromotionIfNeeded()
            }
        }
        switchInAppAd.setOnCheckedChangeListener { _, checked ->
            if (binding) return@setOnCheckedChangeListener
            Prefs.inAppAdGuard = checked
        }
    }

    /** 系统支持实时通知但未授权时，引导用户去系统设置里打开 */
    private fun guidePromotionIfNeeded() {
        if (!InterceptNotifier.canOpenPromotionSettings(this)) return
        if (InterceptNotifier.canPostPromoted(this)) return
        OriginDialog.Builder(this, switchNotify)
            .setTitle("开启实时通知")
            .setMessage(
                "本机支持实时通知（状态栏胶囊 / 灵动岛），但系统还没有对本应用开放。\n\n" +
                    "在接下来的设置页里打开「允许实时通知」，拦截时才能在岛上显示。" +
                    "不开启也能正常拦截，只是提示会退回普通通知。"
            )
            .setNegativeButton("暂不", null)
            .setPositiveButton("去设置") { _, _ ->
                InterceptNotifier.openPromotionSettings(this)
            }
            .show()
    }

    private fun refresh() {
        val enabled = AccessibilityHelper.isServiceEnabled(this)
        val paused = ProtectionStore.paused
        findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardService).setCardBackgroundColor(
            getColor(if (enabled && !paused) R.color.service_surface else R.color.attention_surface))
        statusDot.setBackgroundResource(if (enabled && !paused) R.drawable.dot_on else R.drawable.dot_off)
        tvServiceState.text = if (!enabled) "服务未开启" else if (paused) "保护已暂停" else "服务已开启"
        tvServiceState.setTextColor(
            ContextCompat.getColor(this, if (enabled) R.color.text_primary else R.color.danger)
        )
        tvServiceHint.text =
            if (!enabled) "请开启无障碍服务" else if (paused) "到期自动恢复，也可提前恢复" else "按照下方开关执行拦截"
        findViewById<TextView>(R.id.btnService).text = if (!enabled) "开启" else if (paused) "恢复" else "设置"
        val rules = ProtectionStore.rules.count { it.enabled }
        findViewById<TextView>(R.id.tvProtectionSummary).text = if (paused) "临时暂停中 · 点击管理" else if (rules == 0)
            "无需手动配置，例外 ${ProtectionStore.exclusions.size} 个应用" else
            "例外 ${ProtectionStore.exclusions.size} 个应用，补充规则 $rules 条"

        val snapshot = StatsStore.snapshot()
        tvTodayCount.text = snapshot.todayTotal.toString()
        tvTotalCount.text = snapshot.total.toString()

        val age = StatsStore.lastInterceptAgeMs()
        tvStatsMeta.text = when {
            age < 0 -> "暂无拦截记录"
            age < 60_000 -> "最近一次拦截：刚刚"
            age < 3_600_000 -> "最近一次拦截：${age / 60_000} 分钟前"
            else -> "最近一次拦截：${age / 3_600_000} 小时前"
        }

        binding = true
        switchSplash.isChecked = Prefs.skipSplash
        switchJump.isChecked = Prefs.jumpGuard
        switchKeepAlive.isChecked = Prefs.keepAlive
        switchNotify.isChecked = Prefs.interceptNotify
        switchInAppAd.isChecked = Prefs.inAppAdGuard
        binding = false

        tvTargetHint.text = "已设置 ${Prefs.jumpTargets.size} 个拦截目标"

        // 实时通知状态直接显示出来，不用猜卡在哪一步
        when {
            !Prefs.interceptNotify -> {
                tvNotifyHint.text = "已关闭，拦截时不再提示"
                tvNotifyHint.setTextColor(ContextCompat.getColor(this, R.color.text_tertiary))
            }
            !InterceptNotifier.supportsLiveUpdates() || InterceptNotifier.usesStandardNotifications() -> {
                tvNotifyHint.text = "当前系统使用普通拦截通知"
                tvNotifyHint.setTextColor(ContextCompat.getColor(this, R.color.text_tertiary))
            }
            InterceptNotifier.canPostPromoted(this) -> {
                tvNotifyHint.text = "拦截时显示实时通知，展示方式由系统决定"
                tvNotifyHint.setTextColor(ContextCompat.getColor(this, R.color.success))
            }
            else -> {
                tvNotifyHint.text = "允许实时通知以显示拦截进度"
                tvNotifyHint.setTextColor(ContextCompat.getColor(this, R.color.warning))
            }
        }

        val powerManager = getSystemService(PowerManager::class.java)
        val ignoring = powerManager?.isIgnoringBatteryOptimizations(packageName) == true
        tvBatteryHint.text =
            if (ignoring) "已在白名单中" else "避免系统休眠时断开服务"
        tvBatteryHint.setTextColor(
            ContextCompat.getColor(this, if (ignoring) R.color.success else R.color.text_tertiary)
        )
    }

    private fun requestIgnoreBatteryOptimization() {
        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager?.isIgnoringBatteryOptimizations(packageName) == true) {
            toast("已在电池优化白名单中")
            return
        }
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        val ok = runCatching { startActivity(direct) }.isSuccess ||
            runCatching { startActivity(fallback) }.isSuccess
        if (!ok) toast("当前系统不支持该设置，请在系统设置中手动关闭电池优化")
    }

    private fun showRomGuide() {
        val message = """
            国内 ROM 会主动清理后台，需要手动放行一次：

            小米 / Redmi
            设置 → 应用设置 → 应用管理 → AdsBanner → 省电策略选"无限制"，并打开"自启动"

            华为 / 荣耀
            设置 → 应用启动管理 → AdsBanner → 关闭"自动管理"，勾选三项允许

            OPPO / 一加 / realme
            设置 → 电池 → 应用耗电管理 → AdsBanner → 允许后台运行、允许自启动

            vivo / iQOO
            设置 → 电池 → 后台耗电管理 → AdsBanner → 允许后台高耗电；i管家 → 自启动管理

            · 最近任务里下拉/长按"AdsBanner"卡片加锁，可避免一键清理时被杀
            · 无障碍服务本身由系统守护，即使进程被杀，系统通常会自动重新绑定
        """.trimIndent()

        OriginDialog.Builder(this, findViewById(R.id.rowRom))
            .setTitle("后台保活设置指引")
            .setMessage(message)
            .setPositiveButton("知道了", null)
            .show()
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermissionIfNeeded(force: Boolean = false) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (hasNotificationPermission()) return
        if (!force && !Prefs.keepAlive) return
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val STATE_INSTALL_TOKEN = "pending_install_token"
        const val REPO_URL = "https://github.com/codeBennyLaw/AdsBanner"
    }
}
