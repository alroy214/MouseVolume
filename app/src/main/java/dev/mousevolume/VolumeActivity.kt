package dev.mousevolume

import android.app.Activity
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent

/** A one-shot system media control; no background components. */
abstract class MediaControlActivity : Activity() {
    protected abstract fun performAction(audioManager: AudioManager)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (savedInstanceState == null) {
                getSystemService(AudioManager::class.java)?.let(::performAction)
            }
        } finally {
            // Theme.NoDisplay requires the activity to finish before it resumes.
            finish()
        }
    }
}

internal fun dispatchVolumeAdjustment(audioManager: AudioManager, direction: Int) {
    audioManager.adjustStreamVolume(
        AudioManager.STREAM_MUSIC,
        direction,
        AudioManager.FLAG_SHOW_UI
    )
}

internal fun dispatchMediaKeyEvent(audioManager: AudioManager, keyCode: Int) {
    val eventTime = SystemClock.uptimeMillis()
    audioManager.dispatchMediaKeyEvent(
        KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0)
    )
    audioManager.dispatchMediaKeyEvent(
        KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0)
    )
}

/** A one-shot system media-volume control; no background components. */
abstract class VolumeActivity : MediaControlActivity() {
    protected abstract val direction: Int

    override fun performAction(audioManager: AudioManager) {
        dispatchVolumeAdjustment(audioManager, direction)
    }
}

class VolumeUpActivity : VolumeActivity() {
    override val direction = AudioManager.ADJUST_RAISE
}

class VolumeDownActivity : VolumeActivity() {
    override val direction = AudioManager.ADJUST_LOWER
}

/** A one-shot system media-key dispatch; no background components. */
abstract class MediaKeyActivity : MediaControlActivity() {
    protected abstract val keyCode: Int

    override fun performAction(audioManager: AudioManager) {
        dispatchMediaKeyEvent(audioManager, keyCode)
    }
}

class PlayPauseActivity : MediaKeyActivity() {
    override val keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
}
