package dev.mousevolume

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

/**
 * Temporary foreground activity for standalone add-ons so hardware shortcuts that require an open
 * foreground app (such as Samsung Book Cover Keyboard APP1/APP2/APP3 long-press assignment) can
 * bind this add-on package.
 *
 * Off by default: only opens its UI when explicitly launched by Mouse Volume (combined) with a
 * fresh one-shot nonce, and closes either via its Close button or a close signal from Mouse Volume.
 * If launched without a fresh bind request (for example, if a launcher/OS ever invokes this
 * component directly on key press), it silently executes the add-on's audio action and finishes.
 */
class KeyBindActivity : Activity() {
    private var bindSessionActive: Boolean = false
    private var closeReceiverRegistered: Boolean = false

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_CLOSE_BIND_KEY) {
                finishSilently()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (intent?.action == ACTION_CLOSE_BIND_KEY) {
            finishSilently()
            return
        }

        val restored = savedInstanceState?.getBoolean(STATE_BIND_ACTIVE, false) == true
        if (!restored && !consumeFreshBindRequest(intent)) {
            if (savedInstanceState == null) {
                performAddonAction()
            }
            finishSilently()
            return
        }

        bindSessionActive = true
        registerCloseReceiver()
        setContentView(buildContentView())
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        when {
            intent?.action == ACTION_CLOSE_BIND_KEY -> finishSilently()
            consumeFreshBindRequest(intent) -> {
                bindSessionActive = true
            }
            !bindSessionActive -> {
                performAddonAction()
                finishSilently()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (bindSessionActive) {
            outState.putBoolean(STATE_BIND_ACTIVE, true)
        }
    }

    override fun onDestroy() {
        unregisterCloseReceiver()
        if (bindSessionActive && isFinishing) {
            notifyHubClosed()
        }
        super.onDestroy()
    }

    private fun consumeFreshBindRequest(launchIntent: Intent?): Boolean {
        if (launchIntent?.action != ACTION_BIND_KEY) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (launchedFromPackage != HUB_PACKAGE) return false
        }
        val nonce = launchIntent.getLongExtra(EXTRA_BIND_NONCE, 0L)
        val now = System.currentTimeMillis()
        if (nonce <= 0L || abs(now - nonce) > MAX_BIND_REQUEST_AGE_MS) return false

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val lastNonce = prefs.getLong(KEY_LAST_NONCE, 0L)
        if (nonce <= lastNonce) return false
        prefs.edit().putLong(KEY_LAST_NONCE, nonce).apply()
        return true
    }

    private fun registerCloseReceiver() {
        if (closeReceiverRegistered) return
        val filter = IntentFilter(ACTION_CLOSE_BIND_KEY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(closeReceiver, filter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(closeReceiver, filter)
        }
        closeReceiverRegistered = true
    }

    private fun unregisterCloseReceiver() {
        if (!closeReceiverRegistered) return
        closeReceiverRegistered = false
        try {
            unregisterReceiver(closeReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered.
        }
    }

    private fun notifyHubClosed() {
        try {
            sendBroadcast(
                Intent(ACTION_BIND_KEY_CLOSED)
                    .setPackage(HUB_PACKAGE)
                    .putExtra(EXTRA_ADDON_PACKAGE, packageName)
            )
        } catch (_: SecurityException) {
            // Hub not installed or unavailable; safe to ignore.
        }
    }

    private fun finishSilently() {
        finishAndRemoveTask()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun performAddonAction() {
        val audioManager = getSystemService(AudioManager::class.java) ?: return
        when (packageName) {
            "dev.mousevolume.up" -> dispatchVolumeAdjustment(audioManager, AudioManager.ADJUST_RAISE)
            "dev.mousevolume.down" -> dispatchVolumeAdjustment(audioManager, AudioManager.ADJUST_LOWER)
            "dev.mousevolume.playpause" -> dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            "dev.mousevolume.mute" -> dispatchVolumeAdjustment(audioManager, AudioManager.ADJUST_TOGGLE_MUTE)
            "dev.mousevolume.next" -> dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_NEXT)
            "dev.mousevolume.previous" -> dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            "dev.mousevolume.fastforward" -> dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
            "dev.mousevolume.rewind" -> dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_REWIND)
            "dev.mousevolume.stop" -> dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_STOP)
            "dev.mousevolume.play" -> dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_PLAY)
            "dev.mousevolume.pause" -> dispatchMediaKeyEvent(audioManager, KeyEvent.KEYCODE_MEDIA_PAUSE)
        }
    }

    private fun buildContentView(): View {
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (dark) Color.parseColor("#0E1117") else Color.parseColor("#F3F6FA")
        val cardBg = if (dark) Color.parseColor("#171C26") else Color.WHITE
        val cardBorder = if (dark) Color.parseColor("#263042") else Color.parseColor("#E2E8F0")
        val primaryText = if (dark) Color.parseColor("#F1F5F9") else Color.parseColor("#0F172A")
        val secondaryText = if (dark) Color.parseColor("#94A3B8") else Color.parseColor("#475569")
        val accent = if (dark) Color.parseColor("#3B82F6") else Color.parseColor("#1D4ED8")
        val badgeBg = if (dark) Color.parseColor("#1E3A5F") else Color.parseColor("#DBEAFE")
        val badgeText = if (dark) Color.parseColor("#93C5FD") else Color.parseColor("#1E40AF")

        val scroll = ScrollView(this).apply {
            setBackgroundColor(bgColor)
            isFillViewport = true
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

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = dp(20)
            setPadding(pad, pad, pad, pad)
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = dp(24)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(cardBg)
                setStroke(dp(1), cardBorder)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val appLabel = applicationInfo.loadLabel(packageManager).toString()

        val iconView = ImageView(this).apply {
            setImageDrawable(applicationInfo.loadIcon(packageManager))
            contentDescription = appLabel
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                bottomMargin = dp(14)
            }
        }

        val titleView = TextView(this).apply {
            text = appLabel
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(primaryText)
            gravity = Gravity.CENTER
        }

        val badgeView = TextView(this).apply {
            text = getString(R.string.keybind_badge)
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(badgeText)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(badgeBg)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(18)
            }
        }

        val instructionsView = TextView(this).apply {
            text = getString(R.string.keybind_instructions, appLabel)
            textSize = 14.5f
            setLineSpacing(dp(4).toFloat(), 1f)
            setTextColor(primaryText)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

        val noteView = TextView(this).apply {
            text = getString(R.string.keybind_note)
            textSize = 13f
            setTextColor(secondaryText)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(22) }
        }

        val closeButton = Button(this).apply {
            text = getString(R.string.keybind_done)
            isAllCaps = false
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(accent)
            }
            minHeight = dp(48)
            minimumHeight = dp(48)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { finishSilently() }
        }

        card.addView(iconView)
        card.addView(titleView)
        card.addView(badgeView)
        card.addView(instructionsView)
        card.addView(noteView)
        card.addView(closeButton)

        outer.addView(card)
        scroll.addView(
            outer,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return scroll
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val ACTION_BIND_KEY = "dev.mousevolume.action.BIND_KEY"
        const val ACTION_CLOSE_BIND_KEY = "dev.mousevolume.action.CLOSE_BIND_KEY"
        const val ACTION_BIND_KEY_CLOSED = "dev.mousevolume.action.BIND_KEY_CLOSED"
        const val EXTRA_BIND_NONCE = "dev.mousevolume.extra.BIND_NONCE"
        const val EXTRA_ADDON_PACKAGE = "dev.mousevolume.extra.ADDON_PACKAGE"
        private const val HUB_PACKAGE = "dev.mousevolume"
        private const val PREFS_NAME = "key_bind_state"
        private const val KEY_LAST_NONCE = "last_bind_nonce"
        private const val STATE_BIND_ACTIVE = "bind_session_active"
        private const val MAX_BIND_REQUEST_AGE_MS = 15_000L
    }
}
