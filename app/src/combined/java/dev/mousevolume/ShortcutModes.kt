package dev.mousevolume

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent

internal data class ShortcutMode(
    val id: String,
    val activityClass: Class<out Activity>,
    val labelRes: Int,
    val descriptionRes: Int,
    val iconRes: Int,
    val defaultEnabled: Boolean,
    private val action: (AudioManager) -> Unit
) {
    fun componentName(context: Context): ComponentName =
        ComponentName(context, activityClass)

    fun isEnabled(context: Context): Boolean = when (
        context.packageManager.getComponentEnabledSetting(componentName(context))
    ) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
        else -> defaultEnabled
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        context.packageManager.setComponentEnabledSetting(
            componentName(context),
            state,
            PackageManager.DONT_KILL_APP
        )
    }

    fun resetToDefault(context: Context) {
        context.packageManager.setComponentEnabledSetting(
            componentName(context),
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP
        )
    }

    val addonPackageName: String get() = "dev.mousevolume.$id"

    val addonAssetName: String get() = "app-$id-release.apk"

    fun installedAddonIdentity(context: Context): UpdateApkIdentity? =
        UpdateApkPolicy.installedPackageIdentity(context, addonPackageName)

    fun trigger(context: Context) {
        context.getSystemService(AudioManager::class.java)?.let(action)
    }
}

internal object ShortcutModes {
    private fun volumeAction(direction: Int): (AudioManager) -> Unit = { audio ->
        audio.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
    }

    private fun mediaKeyAction(keyCode: Int): (AudioManager) -> Unit = { audio ->
        val eventTime = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(
            KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0)
        )
        audio.dispatchMediaKeyEvent(
            KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0)
        )
    }

    val defaults: List<ShortcutMode> = listOf(
        ShortcutMode(
            id = "up",
            activityClass = VolumeUpActivity::class.java,
            labelRes = R.string.volume_up,
            descriptionRes = R.string.desc_volume_up,
            iconRes = R.mipmap.ic_volume_up,
            defaultEnabled = true,
            action = volumeAction(AudioManager.ADJUST_RAISE)
        ),
        ShortcutMode(
            id = "down",
            activityClass = VolumeDownActivity::class.java,
            labelRes = R.string.volume_down,
            descriptionRes = R.string.desc_volume_down,
            iconRes = R.mipmap.ic_volume_down,
            defaultEnabled = true,
            action = volumeAction(AudioManager.ADJUST_LOWER)
        )
    )

    val extras: List<ShortcutMode> = listOf(
        ShortcutMode(
            id = "playpause",
            activityClass = PlayPauseActivity::class.java,
            labelRes = R.string.play_pause,
            descriptionRes = R.string.desc_play_pause,
            iconRes = R.mipmap.ic_play_pause,
            defaultEnabled = false,
            action = mediaKeyAction(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        ),
        ShortcutMode(
            id = "mute",
            activityClass = MuteActivity::class.java,
            labelRes = R.string.mute,
            descriptionRes = R.string.desc_mute,
            iconRes = R.mipmap.ic_mute,
            defaultEnabled = false,
            action = volumeAction(AudioManager.ADJUST_TOGGLE_MUTE)
        ),
        ShortcutMode(
            id = "next",
            activityClass = NextTrackActivity::class.java,
            labelRes = R.string.next_track,
            descriptionRes = R.string.desc_next_track,
            iconRes = R.mipmap.ic_next,
            defaultEnabled = false,
            action = mediaKeyAction(KeyEvent.KEYCODE_MEDIA_NEXT)
        ),
        ShortcutMode(
            id = "previous",
            activityClass = PreviousTrackActivity::class.java,
            labelRes = R.string.previous_track,
            descriptionRes = R.string.desc_previous_track,
            iconRes = R.mipmap.ic_previous,
            defaultEnabled = false,
            action = mediaKeyAction(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        ),
        ShortcutMode(
            id = "fastforward",
            activityClass = FastForwardActivity::class.java,
            labelRes = R.string.fast_forward,
            descriptionRes = R.string.desc_fast_forward,
            iconRes = R.mipmap.ic_fast_forward,
            defaultEnabled = false,
            action = mediaKeyAction(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
        ),
        ShortcutMode(
            id = "rewind",
            activityClass = RewindActivity::class.java,
            labelRes = R.string.rewind,
            descriptionRes = R.string.desc_rewind,
            iconRes = R.mipmap.ic_rewind,
            defaultEnabled = false,
            action = mediaKeyAction(KeyEvent.KEYCODE_MEDIA_REWIND)
        ),
        ShortcutMode(
            id = "stop",
            activityClass = StopActivity::class.java,
            labelRes = R.string.stop,
            descriptionRes = R.string.desc_stop,
            iconRes = R.mipmap.ic_stop,
            defaultEnabled = false,
            action = mediaKeyAction(KeyEvent.KEYCODE_MEDIA_STOP)
        ),
        ShortcutMode(
            id = "play",
            activityClass = PlayActivity::class.java,
            labelRes = R.string.play,
            descriptionRes = R.string.desc_play,
            iconRes = R.mipmap.ic_play,
            defaultEnabled = false,
            action = mediaKeyAction(KeyEvent.KEYCODE_MEDIA_PLAY)
        ),
        ShortcutMode(
            id = "pause",
            activityClass = PauseActivity::class.java,
            labelRes = R.string.pause,
            descriptionRes = R.string.desc_pause,
            iconRes = R.mipmap.ic_pause,
            defaultEnabled = false,
            action = mediaKeyAction(KeyEvent.KEYCODE_MEDIA_PAUSE)
        )
    )

    val all: List<ShortcutMode> = defaults + extras
}
