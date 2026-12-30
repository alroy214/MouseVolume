package dev.mousevolume

import android.app.Activity
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONException

/** Settings hub for the combined MouseVolume flavor: manage shortcuts, install standalone add-ons, and install signed GitHub updates. */
class MainActivity : Activity() {
    private enum class UpdatePhase {
        IDLE,
        CHECKING,
        UP_TO_DATE,
        AVAILABLE,
        DOWNLOADING,
        VERIFYING,
        READY,
        RATE_LIMITED,
        CHECK_FAILED,
        DOWNLOAD_FAILED,
        SIGNATURE_MISMATCH
    }

    private enum class AddonPhase {
        IDLE,
        FETCHING,
        DOWNLOADING,
        VERIFYING
    }

    private data class Palette(
        val background: Int,
        val cardBackground: Int,
        val cardBorder: Int,
        val divider: Int,
        val primaryText: Int,
        val secondaryText: Int,
        val accent: Int,
        val accentText: Int,
        val secondaryButtonBg: Int,
        val secondaryButtonText: Int,
        val successBg: Int,
        val successText: Int,
        val errorText: Int
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val downloadCancelled = AtomicBoolean(false)

    private lateinit var store: AppUpdateStore
    private lateinit var palette: Palette
    private lateinit var installedVersionName: String
    private var installedVersion: StableReleaseVersion? = null

    private lateinit var subtitleView: TextView
    private lateinit var updateStatusView: TextView
    private lateinit var updateNotesView: TextView
    private lateinit var updateProgressBar: ProgressBar
    private lateinit var primaryUpdateButton: Button
    private lateinit var updateAllAddonsButton: Button
    private lateinit var secondaryCheckButton: Button
    private lateinit var cancelDownloadButton: Button

    private val switchByMode = linkedMapOf<ShortcutMode, Switch>()
    private val addonButtonByMode = linkedMapOf<ShortcutMode, TextView>()
    private val bindKeyButtonByMode = linkedMapOf<ShortcutMode, TextView>()
    private var suppressSwitchCallbacks = false

    private var activeBindMode: ShortcutMode? = null
    private var lastBindNonce: Long = 0L
    private var bindClosedReceiverRegistered: Boolean = false
    private val bindClosedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != KeyBindActivity.ACTION_BIND_KEY_CLOSED) return
            val closedPackage = intent.getStringExtra(KeyBindActivity.EXTRA_ADDON_PACKAGE)
            if (closedPackage != null && activeBindMode?.addonPackageName == closedPackage) {
                activeBindMode = null
                refreshAddonButtons()
            }
        }
    }

    private var phase: UpdatePhase = UpdatePhase.IDLE
    private var latestRelease: AppRelease? = null
    private var downloadPercent: Int = 0
    private var installHintMessage: String? = null

    private var activeAddonMode: ShortcutMode? = null
    private var addonPhase: AddonPhase = AddonPhase.IDLE
    private var addonPercent: Int = 0

    private val addonUpdateQueue = ArrayDeque<ShortcutMode>()
    private var addonBatchActive: Boolean = false
    private var addonBatchTotal: Int = 0
    private var addonBatchCompleted: Int = 0
    private var activeBatchMode: ShortcutMode? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AppUpdateStore(this)
        palette = resolvePalette()

        val identity = UpdateApkPolicy.installedIdentity(this)
        installedVersionName = identity.versionName
        installedVersion = StableReleaseVersion.parse(installedVersionName)

        UpdateApkFiles.discardStale(this)
        restoreCachedUpdateState()
        registerBindClosedReceiver()

        setContentView(buildContentView())
        refreshShortcutStates()
        refreshAddonButtons()
        renderUpdateUi()
    }

    override fun onResume() {
        super.onResume()
        refreshShortcutStates()
        refreshAddonButtons()
        renderUpdateUi()
        if (phase == UpdatePhase.READY) {
            val release = latestRelease
            if (release == null || !UpdateApkFiles.hasReadyUpdate(this, release.version)) {
                phase = if (release != null && isNewerThanInstalled(release)) {
                    UpdatePhase.AVAILABLE
                } else {
                    UpdatePhase.IDLE
                }
                renderUpdateUi()
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_INSTALL_APK && resultCode == RESULT_OK) {
            UpdateApkFiles.clearAll(this)
            phase = UpdatePhase.IDLE
            renderUpdateUi()
        } else if (requestCode == REQ_INSTALL_ADDON) {
            val finishedMode = activeBatchMode
            val succeeded = resultCode == RESULT_OK ||
                (finishedMode != null && !isAddonOutdated(finishedMode, latestRelease))
            if (succeeded) {
                UpdateApkFiles.clearAddon(this)
                if (addonBatchActive) {
                    addonBatchCompleted++
                    refreshAddonButtons()
                    mainHandler.post { processNextQueuedAddon() }
                    return
                }
            } else if (addonBatchActive) {
                stopAddonBatch(showToast = true)
            }
            refreshAddonButtons()
            renderUpdateUi()
        }
    }

    override fun onDestroy() {
        unregisterBindClosedReceiver()
        downloadCancelled.set(true)
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun registerBindClosedReceiver() {
        if (bindClosedReceiverRegistered) return
        val filter = IntentFilter(KeyBindActivity.ACTION_BIND_KEY_CLOSED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(bindClosedReceiver, filter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(bindClosedReceiver, filter)
        }
        bindClosedReceiverRegistered = true
    }

    private fun unregisterBindClosedReceiver() {
        if (!bindClosedReceiverRegistered) return
        bindClosedReceiverRegistered = false
        try {
            unregisterReceiver(bindClosedReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        }
    }

    private fun resolvePalette(): Palette {
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (dark) {
            Palette(
                background = Color.parseColor("#0E1117"),
                cardBackground = Color.parseColor("#171C26"),
                cardBorder = Color.parseColor("#263042"),
                divider = Color.parseColor("#242D3D"),
                primaryText = Color.parseColor("#F1F5F9"),
                secondaryText = Color.parseColor("#94A3B8"),
                accent = Color.parseColor("#3B82F6"),
                accentText = Color.WHITE,
                secondaryButtonBg = Color.parseColor("#242E40"),
                secondaryButtonText = Color.parseColor("#E2E8F0"),
                successBg = Color.parseColor("#143527"),
                successText = Color.parseColor("#6EE7B7"),
                errorText = Color.parseColor("#F87171")
            )
        } else {
            Palette(
                background = Color.parseColor("#F3F6FA"),
                cardBackground = Color.WHITE,
                cardBorder = Color.parseColor("#E2E8F0"),
                divider = Color.parseColor("#E9EEF5"),
                primaryText = Color.parseColor("#0F172A"),
                secondaryText = Color.parseColor("#475569"),
                accent = Color.parseColor("#1D4ED8"),
                accentText = Color.WHITE,
                secondaryButtonBg = Color.parseColor("#E8EEF7"),
                secondaryButtonText = Color.parseColor("#1E293B"),
                successBg = Color.parseColor("#DCFCE7"),
                successText = Color.parseColor("#166534"),
                errorText = Color.parseColor("#B91C1C")
            )
        }
    }

    private fun restoreCachedUpdateState() {
        val cached = store.loadLatest()
        latestRelease = cached
        phase = when {
            cached != null && isNewerThanInstalled(cached) -> {
                if (UpdateApkFiles.hasReadyUpdate(this, cached.version)) {
                    UpdatePhase.READY
                } else {
                    UpdatePhase.AVAILABLE
                }
            }
            store.hasChecked() -> UpdatePhase.UP_TO_DATE
            else -> UpdatePhase.IDLE
        }
    }

    private fun isNewerThanInstalled(release: AppRelease): Boolean {
        val current = installedVersion ?: return false
        return release.version > current
    }

    private fun isAnyDownloadBusy(): Boolean =
        phase in setOf(UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING) ||
            addonPhase != AddonPhase.IDLE ||
            addonBatchActive

    private fun buildContentView(): View {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(palette.background)
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val side = dp(16)
            setPadding(side, dp(20), side, dp(28))
        }

        scroll.setOnApplyWindowInsetsListener { view, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                top = bars.top
                bottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
            }
            view.setPadding(0, top, 0, bottom)
            insets
        }

        root.addView(buildHeader())
        root.addView(buildUpdatesCard())
        root.addView(buildShortcutsCard(getString(R.string.section_default_shortcuts), ShortcutModes.defaults))
        root.addView(buildShortcutsCard(getString(R.string.section_extra_shortcuts), ShortcutModes.extras))
        root.addView(buildFooter())

        scroll.addView(
            root,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return scroll
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }

        val icon = ImageView(this).apply {
            setImageResource(R.mipmap.ic_app)
            contentDescription = getString(R.string.app_name)
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52)).apply {
                marginEnd = dp(14)
            }
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.primaryText)
        }

        subtitleView = TextView(this).apply {
            textSize = 13.5f
            setTextColor(palette.secondaryText)
            setPadding(0, dp(2), 0, 0)
        }

        textCol.addView(title)
        textCol.addView(subtitleView)
        row.addView(icon)
        row.addView(textCol)
        return row
    }

    private fun buildUpdatesCard(): View {
        val card = makeCard()

        val heading = TextView(this).apply {
            text = getString(R.string.updates_title)
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.primaryText)
        }

        val installedView = TextView(this).apply {
            text = getString(R.string.updates_installed, installedVersionName)
            textSize = 13f
            setTextColor(palette.secondaryText)
            setPadding(0, dp(4), 0, 0)
        }

        updateStatusView = TextView(this).apply {
            textSize = 14f
            setTextColor(palette.primaryText)
            setPadding(0, dp(10), 0, 0)
        }

        updateNotesView = TextView(this).apply {
            textSize = 13f
            setTextColor(palette.secondaryText)
            setPadding(0, dp(6), 0, 0)
            visibility = View.GONE
        }

        updateProgressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

        primaryUpdateButton = makeStyledButton(primary = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            setOnClickListener { onPrimaryUpdateAction() }
        }

        updateAllAddonsButton = makeStyledButton(primary = true).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener { onUpdateAllAddonsClick() }
        }

        val secondaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        secondaryCheckButton = makeStyledButton(primary = false).apply {
            text = getString(R.string.updates_check_button)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { startUpdateCheck() }
        }

        cancelDownloadButton = makeStyledButton(primary = false).apply {
            text = getString(R.string.action_cancel)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener { cancelActiveDownload() }
        }

        val releasesButton = makeStyledButton(primary = false).apply {
            text = getString(R.string.updates_open_releases)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { openUrl(latestRelease?.releaseUrl ?: AppUpdateChecker.RELEASES_URL) }
        }

        secondaryRow.addView(secondaryCheckButton)
        secondaryRow.addView(cancelDownloadButton)
        secondaryRow.addView(releasesButton)

        card.addView(heading)
        card.addView(installedView)
        card.addView(updateStatusView)
        card.addView(updateNotesView)
        card.addView(updateProgressBar)
        card.addView(primaryUpdateButton)
        card.addView(updateAllAddonsButton)
        card.addView(secondaryRow)
        return card
    }

    private fun buildShortcutsCard(sectionTitle: String, modes: List<ShortcutMode>): View {
        val card = makeCard()

        val heading = TextView(this).apply {
            text = sectionTitle
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.primaryText)
            setPadding(0, 0, 0, dp(6))
        }
        card.addView(heading)

        modes.forEachIndexed { index, mode ->
            if (index > 0) {
                card.addView(
                    View(this).apply {
                        setBackgroundColor(palette.divider)
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(1)
                        )
                    }
                )
            }
            card.addView(buildShortcutRow(mode))
        }
        return card
    }

    private fun buildShortcutRow(mode: ShortcutMode): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                mode.trigger(this@MainActivity)
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.toast_shortcut_tested, getString(mode.labelRes)),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val icon = ImageView(this).apply {
            setImageResource(mode.iconRes)
            contentDescription = getString(mode.labelRes)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                marginEnd = dp(12)
            }
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        }

        val title = TextView(this).apply {
            text = getString(mode.labelRes)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.primaryText)
        }

        val desc = TextView(this).apply {
            text = getString(mode.descriptionRes)
            textSize = 12.5f
            setTextColor(palette.secondaryText)
            setPadding(0, dp(2), 0, 0)
        }

        val pillRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }

        val addonPill = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            maxLines = 1
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onAddonPillClick(mode) }
        }
        addonButtonByMode[mode] = addonPill

        val bindKeyPill = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            maxLines = 1
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
            setOnClickListener { onBindKeyPillClick(mode) }
        }
        bindKeyButtonByMode[mode] = bindKeyPill

        pillRow.addView(addonPill)
        pillRow.addView(bindKeyPill)

        val toggle = Switch(this).apply {
            contentDescription = getString(mode.labelRes)
            setOnCheckedChangeListener { _, isChecked ->
                if (!suppressSwitchCallbacks) {
                    mode.setEnabled(this@MainActivity, isChecked)
                    updateSubtitle()
                }
            }
        }
        switchByMode[mode] = toggle

        textCol.addView(title)
        textCol.addView(desc)
        textCol.addView(pillRow)
        row.addView(icon)
        row.addView(textCol)
        row.addView(toggle)
        return row
    }

    private fun buildFooter(): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }

        val hint = TextView(this).apply {
            text = getString(R.string.shortcuts_hint)
            textSize = 12.5f
            setTextColor(palette.secondaryText)
            setPadding(dp(4), 0, dp(4), dp(12))
        }

        val resetButton = makeStyledButton(primary = false).apply {
            text = getString(R.string.action_reset_defaults)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                ShortcutModes.all.forEach { it.resetToDefault(this@MainActivity) }
                refreshShortcutStates()
                Toast.makeText(this@MainActivity, R.string.toast_defaults_restored, Toast.LENGTH_SHORT).show()
            }
        }

        container.addView(hint)
        container.addView(resetButton)
        return container
    }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val pad = dp(16)
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(palette.cardBackground)
            setStroke(dp(1), palette.cardBorder)
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) }
    }

    private fun makeStyledButton(primary: Boolean): Button = Button(this).apply {
        isAllCaps = false
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        setTextColor(if (primary) palette.accentText else palette.secondaryButtonText)
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (primary) palette.accent else palette.secondaryButtonBg)
        }
        minHeight = dp(44)
        minimumHeight = dp(44)
        setPadding(dp(14), dp(8), dp(14), dp(8))
    }

    private fun stylePill(view: TextView, bgColor: Int, textColor: Int) {
        view.setTextColor(textColor)
        view.background = GradientDrawable().apply {
            cornerRadius = dp(999).toFloat()
            setColor(bgColor)
        }
    }

    private fun refreshShortcutStates() {
        suppressSwitchCallbacks = true
        try {
            for ((mode, toggle) in switchByMode) {
                toggle.isChecked = mode.isEnabled(this)
            }
        } finally {
            suppressSwitchCallbacks = false
        }
        updateSubtitle()
    }

    private fun targetAddonVersion(release: AppRelease?): StableReleaseVersion? {
        val fromRelease = release?.version
        val fromHub = installedVersion
        return when {
            fromRelease != null && fromHub != null -> if (fromRelease >= fromHub) fromRelease else fromHub
            else -> fromRelease ?: fromHub
        }
    }

    private fun isAddonOutdated(mode: ShortcutMode, release: AppRelease?): Boolean {
        val targetVer = targetAddonVersion(release) ?: return false
        val installed = mode.installedAddonIdentity(this) ?: return false
        val installedVer = StableReleaseVersion.parse(installed.versionName) ?: return false
        if (targetVer <= installedVer) return false
        val addonAssetsEnumerated = release != null &&
            release.version == targetVer &&
            release.assets.keys.any { it != "combined" }
        return !addonAssetsEnumerated || release?.assetForFlavor(mode.id) != null
    }

    private fun outdatedAddons(): List<ShortcutMode> {
        val release = latestRelease
        return ShortcutModes.all.filter { isAddonOutdated(it, release) }
    }

    private fun refreshAddonButtons() {
        val release = latestRelease
        val targetVer = targetAddonVersion(release)
        for ((mode, pill) in addonButtonByMode) {
            val bindPill = bindKeyButtonByMode[mode]
            val installed = mode.installedAddonIdentity(this)

            if (installed == null) {
                if (activeBindMode == mode) activeBindMode = null
                bindPill?.visibility = View.GONE
            } else if (bindPill != null) {
                bindPill.visibility = View.VISIBLE
                if (activeBindMode == mode) {
                    stylePill(bindPill, palette.accent, palette.accentText)
                    bindPill.text = getString(R.string.addon_bind_key_close)
                } else {
                    stylePill(bindPill, palette.secondaryButtonBg, palette.secondaryButtonText)
                    bindPill.text = getString(R.string.addon_bind_key)
                }
            }

            if (activeAddonMode == mode && addonPhase != AddonPhase.IDLE) {
                pill.isEnabled = false
                stylePill(pill, palette.secondaryButtonBg, palette.secondaryText)
                pill.text = when (addonPhase) {
                    AddonPhase.FETCHING -> getString(R.string.addon_fetching)
                    AddonPhase.DOWNLOADING -> getString(R.string.addon_downloading, addonPercent)
                    AddonPhase.VERIFYING -> getString(R.string.addon_verifying)
                    AddonPhase.IDLE -> getString(R.string.addon_install)
                }
                continue
            }

            pill.isEnabled = true
            val hasUpdate = isAddonOutdated(mode, release)

            when {
                hasUpdate && targetVer != null -> {
                    stylePill(pill, palette.accent, palette.accentText)
                    pill.text = getString(R.string.addon_update, targetVer.toString())
                }
                installed != null -> {
                    stylePill(pill, palette.successBg, palette.successText)
                    pill.text = getString(R.string.addon_installed)
                }
                else -> {
                    stylePill(pill, palette.secondaryButtonBg, palette.secondaryButtonText)
                    pill.text = getString(R.string.addon_install)
                }
            }
        }
    }

    private fun hasKeyBindActivity(packageName: String): Boolean {
        val component = ComponentName(packageName, KeyBindActivity::class.java.name)
        return try {
            @Suppress("DEPRECATION")
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getActivityInfo(component, PackageManager.ComponentInfoFlags.of(0L))
            } else {
                packageManager.getActivityInfo(component, 0)
            }
            info.exported && info.enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun onBindKeyPillClick(mode: ShortcutMode) {
        if (activeBindMode == mode) {
            closeBindMode(mode, showToast = true)
            return
        }
        activeBindMode?.let { previous ->
            closeBindMode(previous, showToast = false)
        }

        if (!hasKeyBindActivity(mode.addonPackageName)) {
            Toast.makeText(this, R.string.addon_bind_key_update_required, Toast.LENGTH_LONG).show()
            return
        }

        lastBindNonce = maxOf(System.currentTimeMillis(), lastBindNonce + 1L)
        val bindIntent = Intent(KeyBindActivity.ACTION_BIND_KEY).apply {
            component = ComponentName(mode.addonPackageName, KeyBindActivity::class.java.name)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(KeyBindActivity.EXTRA_BIND_NONCE, lastBindNonce)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic()
                    .setShareIdentityEnabled(true)
                    .toBundle()
                startActivity(bindIntent, options)
            } else {
                startActivity(bindIntent)
            }
            activeBindMode = mode
            refreshAddonButtons()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.addon_bind_key_update_required, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.addon_bind_key_update_required, Toast.LENGTH_LONG).show()
        }
    }

    private fun closeBindMode(mode: ShortcutMode, showToast: Boolean) {
        sendBroadcast(
            Intent(KeyBindActivity.ACTION_CLOSE_BIND_KEY)
                .setPackage(mode.addonPackageName)
        )
        if (activeBindMode == mode) {
            activeBindMode = null
        }
        refreshAddonButtons()
        if (showToast) {
            Toast.makeText(
                this,
                getString(R.string.addon_bind_key_closed, getString(mode.labelRes)),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun updateSubtitle() {
        val enabledCount = ShortcutModes.all.count { it.isEnabled(this) }
        subtitleView.text = getString(
            R.string.hub_subtitle,
            "v$installedVersionName",
            enabledCount,
            ShortcutModes.all.size
        )
    }

    private fun onUpdateAllAddonsClick() {
        if (isAnyDownloadBusy()) {
            Toast.makeText(this, R.string.addon_busy, Toast.LENGTH_SHORT).show()
            return
        }
        val outdated = outdatedAddons()
        if (outdated.isEmpty()) {
            renderUpdateUi()
            return
        }
        if (!ensureInstallPermission()) return

        addonUpdateQueue.clear()
        addonUpdateQueue.addAll(outdated)
        addonBatchTotal = outdated.size
        addonBatchCompleted = 0
        addonBatchActive = true
        processNextQueuedAddon()
    }

    private fun processNextQueuedAddon() {
        if (!addonBatchActive) return
        val next = addonUpdateQueue.removeFirstOrNull()
        if (next == null) {
            val completed = addonBatchCompleted
            stopAddonBatch(showToast = false)
            if (completed > 0) {
                Toast.makeText(this, getString(R.string.addon_batch_done, completed), Toast.LENGTH_SHORT).show()
            }
            return
        }
        activeBatchMode = next
        startAddonInstall(next)
    }

    private fun stopAddonBatch(showToast: Boolean) {
        addonUpdateQueue.clear()
        addonBatchActive = false
        addonBatchTotal = 0
        addonBatchCompleted = 0
        activeBatchMode = null
        if (showToast) {
            Toast.makeText(this, R.string.addon_batch_stopped, Toast.LENGTH_SHORT).show()
        }
        refreshAddonButtons()
        renderUpdateUi()
    }

    private fun onAddonPillClick(mode: ShortcutMode) {
        if (isAnyDownloadBusy()) {
            Toast.makeText(this, R.string.addon_busy, Toast.LENGTH_SHORT).show()
            return
        }
        val installed = mode.installedAddonIdentity(this)
        val hasUpdate = isAddonOutdated(mode, latestRelease)

        if (installed != null && !hasUpdate) {
            openAppDetails(mode.addonPackageName)
            return
        }

        if (!ensureInstallPermission()) return
        startAddonInstall(mode)
    }

    private fun startAddonInstall(mode: ShortcutMode) {
        downloadCancelled.set(false)
        activeAddonMode = mode
        addonPhase = AddonPhase.FETCHING
        addonPercent = 0
        refreshAddonButtons()
        if (addonBatchActive) renderUpdateUi()

        val appContext = applicationContext
        val label = getString(mode.labelRes)
        val hubVersion = installedVersion
        val cachedRelease = latestRelease?.takeIf { hubVersion == null || it.version >= hubVersion }
        executor.execute {
            try {
                val resolved = AppUpdateChecker.resolveAddonAsset(mode.id, cachedRelease, store)
                if (resolved == null) {
                    mainHandler.post {
                        finishAddonFlow(stopBatch = true)
                        Toast.makeText(
                            this,
                            getString(R.string.addon_not_published, label),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@execute
                }
                val (version, asset) = resolved
                mainHandler.post {
                    addonPhase = AddonPhase.DOWNLOADING
                    addonPercent = 0
                    refreshAddonButtons()
                    if (addonBatchActive) renderUpdateUi()
                }
                AppUpdateDownloader.downloadAndVerifyAddon(
                    context = appContext,
                    version = version,
                    asset = asset,
                    expectedPackageName = mode.addonPackageName,
                    isCancelled = { downloadCancelled.get() },
                    onProgress = { written ->
                        val pct = ((written * 100L) / asset.bytes.coerceAtLeast(1L))
                            .toInt()
                            .coerceIn(0, 100)
                        if (pct != addonPercent) {
                            addonPercent = pct
                            mainHandler.post {
                                if (activeAddonMode == mode && addonPhase == AddonPhase.DOWNLOADING) {
                                    refreshAddonButtons()
                                    if (addonBatchActive) renderUpdateUi()
                                }
                            }
                        }
                    },
                    onVerifying = {
                        mainHandler.post {
                            addonPhase = AddonPhase.VERIFYING
                            refreshAddonButtons()
                            if (addonBatchActive) renderUpdateUi()
                        }
                    }
                )
                mainHandler.post {
                    finishAddonFlow(stopBatch = false)
                    launchPackageInstaller(UpdateApkFiles.ADDON_FILE_NAME, REQ_INSTALL_ADDON)
                }
            } catch (_: UpdateIntegrityException) {
                mainHandler.post {
                    finishAddonFlow(stopBatch = true)
                    Toast.makeText(
                        this,
                        getString(R.string.addon_signature_mismatch, label),
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (_: IOException) {
                mainHandler.post {
                    finishAddonFlow(stopBatch = true)
                    if (!downloadCancelled.get()) {
                        Toast.makeText(
                            this,
                            getString(R.string.addon_download_failed, label),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (_: JSONException) {
                mainHandler.post {
                    finishAddonFlow(stopBatch = true)
                    Toast.makeText(
                        this,
                        getString(R.string.addon_download_failed, label),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun finishAddonFlow(stopBatch: Boolean) {
        activeAddonMode = null
        addonPhase = AddonPhase.IDLE
        addonPercent = 0
        if (stopBatch && addonBatchActive) {
            stopAddonBatch(showToast = false)
        } else {
            refreshAddonButtons()
            renderUpdateUi()
        }
    }

    private fun openAppDetails(targetPackage: String) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", targetPackage, null)
        )
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Ignore when system settings activity is unavailable.
        }
    }

    private fun onPrimaryUpdateAction() {
        if (addonPhase != AddonPhase.IDLE || addonBatchActive) {
            Toast.makeText(this, R.string.addon_busy, Toast.LENGTH_SHORT).show()
            return
        }
        when (phase) {
            UpdatePhase.AVAILABLE, UpdatePhase.DOWNLOAD_FAILED, UpdatePhase.SIGNATURE_MISMATCH -> {
                val release = latestRelease
                if (release != null && isNewerThanInstalled(release)) {
                    startDownload(release)
                } else {
                    startUpdateCheck()
                }
            }
            UpdatePhase.READY -> launchHubInstaller()
            UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING -> Unit
            else -> startUpdateCheck()
        }
    }

    private fun startUpdateCheck() {
        if (isAnyDownloadBusy()) return
        installHintMessage = null
        phase = UpdatePhase.CHECKING
        renderUpdateUi()

        executor.execute {
            val outcome: () -> Unit = try {
                val latest = AppUpdateChecker.fetchLatestRelease(store)
                store.saveLatest(latest)
                val ready = latest != null &&
                    isNewerThanInstalled(latest) &&
                    UpdateApkFiles.hasReadyUpdate(this, latest.version)
                val applySuccess: () -> Unit = {
                    latestRelease = latest
                    phase = when {
                        latest != null && isNewerThanInstalled(latest) && ready -> UpdatePhase.READY
                        latest != null && isNewerThanInstalled(latest) -> UpdatePhase.AVAILABLE
                        else -> UpdatePhase.UP_TO_DATE
                    }
                    renderUpdateUi()
                    refreshAddonButtons()
                }
                applySuccess
            } catch (_: UpdateRateLimited) {
                {
                    phase = UpdatePhase.RATE_LIMITED
                    renderUpdateUi()
                }
            } catch (_: IOException) {
                {
                    phase = UpdatePhase.CHECK_FAILED
                    renderUpdateUi()
                }
            } catch (_: JSONException) {
                {
                    phase = UpdatePhase.CHECK_FAILED
                    renderUpdateUi()
                }
            }
            mainHandler.post(outcome)
        }
    }

    private fun startDownload(release: AppRelease) {
        if (isAnyDownloadBusy()) return
        installHintMessage = null
        downloadCancelled.set(false)
        downloadPercent = 0
        phase = UpdatePhase.DOWNLOADING
        renderUpdateUi()

        val appContext = applicationContext
        executor.execute {
            try {
                AppUpdateDownloader.downloadAndVerify(
                    context = appContext,
                    release = release,
                    isCancelled = { downloadCancelled.get() },
                    onProgress = { written ->
                        val pct = ((written * 100L) / release.bytes.coerceAtLeast(1L))
                            .toInt()
                            .coerceIn(0, 100)
                        if (pct != downloadPercent) {
                            downloadPercent = pct
                            mainHandler.post {
                                if (phase == UpdatePhase.DOWNLOADING) {
                                    renderUpdateUi()
                                }
                            }
                        }
                    },
                    onVerifying = {
                        mainHandler.post {
                            phase = UpdatePhase.VERIFYING
                            renderUpdateUi()
                        }
                    }
                )
                mainHandler.post {
                    phase = UpdatePhase.READY
                    renderUpdateUi()
                }
            } catch (_: UpdateIntegrityException) {
                mainHandler.post {
                    phase = UpdatePhase.SIGNATURE_MISMATCH
                    renderUpdateUi()
                }
            } catch (_: IOException) {
                mainHandler.post {
                    phase = if (downloadCancelled.get()) {
                        UpdatePhase.AVAILABLE
                    } else {
                        UpdatePhase.DOWNLOAD_FAILED
                    }
                    renderUpdateUi()
                }
            }
        }
    }

    private fun cancelActiveDownload() {
        downloadCancelled.set(true)
        if (addonBatchActive) {
            stopAddonBatch(showToast = true)
            return
        }
        phase = if (latestRelease != null) UpdatePhase.AVAILABLE else UpdatePhase.IDLE
        renderUpdateUi()
    }

    private fun ensureInstallPermission(): Boolean {
        if (packageManager.canRequestPackageInstalls()) return true
        val message = getString(R.string.updates_install_permission)
        installHintMessage = message
        renderUpdateUi()
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        val permissionIntent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.fromParts("package", packageName, null)
        )
        try {
            startActivity(permissionIntent)
        } catch (_: ActivityNotFoundException) {
            installHintMessage = getString(R.string.updates_install_unavailable)
            renderUpdateUi()
        }
        return false
    }

    private fun launchHubInstaller() {
        val release = latestRelease
        if (release == null || !UpdateApkFiles.hasReadyUpdate(this, release.version)) {
            phase = UpdatePhase.AVAILABLE
            renderUpdateUi()
            return
        }
        if (!ensureInstallPermission()) return
        installHintMessage = null
        launchPackageInstaller(UpdateApkFiles.APK_FILE_NAME, REQ_INSTALL_APK)
    }

    @Suppress("DEPRECATION")
    private fun launchPackageInstaller(fileName: String, requestCode: Int) {
        try {
            startActivityForResult(UpdateInstaller.buildIntent(this, fileName), requestCode)
        } catch (_: IOException) {
            if (requestCode == REQ_INSTALL_ADDON && addonBatchActive) stopAddonBatch(showToast = false)
            showInstallerUnavailable()
        } catch (_: ActivityNotFoundException) {
            if (requestCode == REQ_INSTALL_ADDON && addonBatchActive) stopAddonBatch(showToast = false)
            showInstallerUnavailable()
        } catch (_: SecurityException) {
            if (requestCode == REQ_INSTALL_ADDON && addonBatchActive) stopAddonBatch(showToast = false)
            showInstallerUnavailable()
        }
    }

    private fun showInstallerUnavailable() {
        installHintMessage = getString(R.string.updates_install_unavailable)
        renderUpdateUi()
        Toast.makeText(this, R.string.updates_install_unavailable, Toast.LENGTH_LONG).show()
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            // Ignore when no browser is available on the device.
        }
    }

    private fun renderUpdateUi() {
        val release = latestRelease
        val isError = !addonBatchActive && phase in setOf(
            UpdatePhase.RATE_LIMITED,
            UpdatePhase.CHECK_FAILED,
            UpdatePhase.DOWNLOAD_FAILED,
            UpdatePhase.SIGNATURE_MISMATCH
        )
        updateStatusView.setTextColor(if (isError) palette.errorText else palette.primaryText)

        if (addonBatchActive) {
            val currentIndex = (addonBatchCompleted + 1).coerceAtMost(addonBatchTotal.coerceAtLeast(1))
            val currentLabel = (activeAddonMode ?: activeBatchMode)?.let { getString(it.labelRes) }.orEmpty()
            updateStatusView.text = getString(
                R.string.addon_updating_batch,
                currentIndex,
                addonBatchTotal.coerceAtLeast(1),
                currentLabel
            )
            updateNotesView.visibility = View.GONE
            updateProgressBar.visibility = View.VISIBLE
            when (addonPhase) {
                AddonPhase.DOWNLOADING -> {
                    updateProgressBar.isIndeterminate = false
                    updateProgressBar.progress = addonPercent
                }
                else -> updateProgressBar.isIndeterminate = true
            }
            primaryUpdateButton.visibility = View.GONE
            updateAllAddonsButton.visibility = View.GONE
            secondaryCheckButton.visibility = View.GONE
            cancelDownloadButton.visibility = View.VISIBLE
            return
        }

        updateStatusView.text = installHintMessage ?: when (phase) {
            UpdatePhase.IDLE -> getString(R.string.updates_idle)
            UpdatePhase.CHECKING -> getString(R.string.updates_checking)
            UpdatePhase.UP_TO_DATE -> getString(R.string.updates_up_to_date, installedVersionName)
            UpdatePhase.AVAILABLE -> {
                val sizeLabel = release?.let { Formatter.formatShortFileSize(this, it.bytes) }.orEmpty()
                getString(R.string.updates_available, release?.version?.toString().orEmpty(), sizeLabel)
            }
            UpdatePhase.DOWNLOADING -> getString(R.string.updates_downloading, downloadPercent)
            UpdatePhase.VERIFYING -> getString(R.string.updates_verifying)
            UpdatePhase.READY -> getString(R.string.updates_ready, release?.version?.toString().orEmpty())
            UpdatePhase.RATE_LIMITED -> getString(R.string.updates_rate_limited)
            UpdatePhase.CHECK_FAILED -> getString(R.string.updates_check_failed)
            UpdatePhase.DOWNLOAD_FAILED -> getString(R.string.updates_download_failed)
            UpdatePhase.SIGNATURE_MISMATCH -> getString(R.string.updates_signature_mismatch)
        }

        val showNotes = release != null &&
            isNewerThanInstalled(release) &&
            release.notes.isNotBlank() &&
            phase in setOf(UpdatePhase.AVAILABLE, UpdatePhase.READY, UpdatePhase.DOWNLOAD_FAILED)
        if (showNotes) {
            updateNotesView.text = release!!.notes.trim()
            updateNotesView.visibility = View.VISIBLE
        } else {
            updateNotesView.visibility = View.GONE
        }

        when (phase) {
            UpdatePhase.DOWNLOADING -> {
                updateProgressBar.visibility = View.VISIBLE
                updateProgressBar.isIndeterminate = false
                updateProgressBar.progress = downloadPercent
            }
            UpdatePhase.CHECKING, UpdatePhase.VERIFYING -> {
                updateProgressBar.visibility = View.VISIBLE
                updateProgressBar.isIndeterminate = true
            }
            else -> updateProgressBar.visibility = View.GONE
        }

        val busy = phase in setOf(UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING) ||
            addonPhase != AddonPhase.IDLE
        primaryUpdateButton.isEnabled = !busy
        primaryUpdateButton.visibility = if (busy) View.GONE else View.VISIBLE
        primaryUpdateButton.text = when (phase) {
            UpdatePhase.AVAILABLE, UpdatePhase.DOWNLOAD_FAILED, UpdatePhase.SIGNATURE_MISMATCH ->
                getString(R.string.updates_download_button)
            UpdatePhase.READY -> getString(R.string.updates_install_button)
            else -> getString(R.string.updates_check_button)
        }

        val outdated = outdatedAddons()
        if (!busy && outdated.isNotEmpty()) {
            updateAllAddonsButton.visibility = View.VISIBLE
            updateAllAddonsButton.text = getString(R.string.addon_update_all, outdated.size)
        } else {
            updateAllAddonsButton.visibility = View.GONE
        }

        val showSecondaryCheck = phase in setOf(
            UpdatePhase.AVAILABLE,
            UpdatePhase.READY,
            UpdatePhase.DOWNLOAD_FAILED,
            UpdatePhase.SIGNATURE_MISMATCH
        )
        secondaryCheckButton.visibility = if (showSecondaryCheck) View.VISIBLE else View.GONE
        cancelDownloadButton.visibility = if (phase == UpdatePhase.DOWNLOADING) View.VISIBLE else View.GONE
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val REQ_INSTALL_APK = 4102
        private const val REQ_INSTALL_ADDON = 4103
    }
}
