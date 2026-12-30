package dev.mousevolume

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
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

/** Settings hub for the combined MouseVolume flavor: manage shortcuts and install signed GitHub updates. */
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
    private lateinit var secondaryCheckButton: Button
    private lateinit var cancelDownloadButton: Button

    private val switchByMode = linkedMapOf<ShortcutMode, Switch>()
    private var suppressSwitchCallbacks = false

    private var phase: UpdatePhase = UpdatePhase.IDLE
    private var latestRelease: AppRelease? = null
    private var downloadPercent: Int = 0
    private var installHintMessage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = AppUpdateStore(this)
        palette = resolvePalette()

        val identity = UpdateApkPolicy.installedIdentity(this)
        installedVersionName = identity.versionName
        installedVersion = StableReleaseVersion.parse(installedVersionName)

        UpdateApkFiles.discardStale(this)
        restoreCachedUpdateState()

        setContentView(buildContentView())
        refreshShortcutStates()
        renderUpdateUi()
    }

    override fun onResume() {
        super.onResume()
        refreshShortcutStates()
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
        }
    }

    override fun onDestroy() {
        downloadCancelled.set(true)
        executor.shutdownNow()
        super.onDestroy()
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
                marginEnd = dp(8)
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

    private fun updateSubtitle() {
        val enabledCount = ShortcutModes.all.count { it.isEnabled(this) }
        subtitleView.text = getString(
            R.string.hub_subtitle,
            "v$installedVersionName",
            enabledCount,
            ShortcutModes.all.size
        )
    }

    private fun onPrimaryUpdateAction() {
        when (phase) {
            UpdatePhase.AVAILABLE, UpdatePhase.DOWNLOAD_FAILED, UpdatePhase.SIGNATURE_MISMATCH -> {
                val release = latestRelease
                if (release != null && isNewerThanInstalled(release)) {
                    startDownload(release)
                } else {
                    startUpdateCheck()
                }
            }
            UpdatePhase.READY -> launchInstaller()
            UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING -> Unit
            else -> startUpdateCheck()
        }
    }

    private fun startUpdateCheck() {
        if (phase == UpdatePhase.CHECKING || phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.VERIFYING) {
            return
        }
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
        if (phase == UpdatePhase.DOWNLOADING || phase == UpdatePhase.VERIFYING) return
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
        phase = if (latestRelease != null) UpdatePhase.AVAILABLE else UpdatePhase.IDLE
        renderUpdateUi()
    }

    @Suppress("DEPRECATION")
    private fun launchInstaller() {
        val release = latestRelease
        if (release == null || !UpdateApkFiles.hasReadyUpdate(this, release.version)) {
            phase = UpdatePhase.AVAILABLE
            renderUpdateUi()
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            installHintMessage = getString(R.string.updates_install_permission)
            renderUpdateUi()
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
            return
        }
        installHintMessage = null
        try {
            startActivityForResult(UpdateInstaller.buildIntent(this), REQ_INSTALL_APK)
        } catch (_: IOException) {
            installHintMessage = getString(R.string.updates_install_unavailable)
            renderUpdateUi()
        } catch (_: ActivityNotFoundException) {
            installHintMessage = getString(R.string.updates_install_unavailable)
            renderUpdateUi()
        } catch (_: SecurityException) {
            installHintMessage = getString(R.string.updates_install_unavailable)
            renderUpdateUi()
        }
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
        val isError = phase in setOf(
            UpdatePhase.RATE_LIMITED,
            UpdatePhase.CHECK_FAILED,
            UpdatePhase.DOWNLOAD_FAILED,
            UpdatePhase.SIGNATURE_MISMATCH
        )
        updateStatusView.setTextColor(if (isError) palette.errorText else palette.primaryText)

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

        val busy = phase in setOf(UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING)
        primaryUpdateButton.isEnabled = !busy
        primaryUpdateButton.visibility = if (busy) View.GONE else View.VISIBLE
        primaryUpdateButton.text = when (phase) {
            UpdatePhase.AVAILABLE, UpdatePhase.DOWNLOAD_FAILED, UpdatePhase.SIGNATURE_MISMATCH ->
                getString(R.string.updates_download_button)
            UpdatePhase.READY -> getString(R.string.updates_install_button)
            else -> getString(R.string.updates_check_button)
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
    }
}
