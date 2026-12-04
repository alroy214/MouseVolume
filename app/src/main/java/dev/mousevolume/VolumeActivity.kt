package dev.mousevolume

import android.app.Activity
import android.media.AudioManager
import android.os.Bundle

/** A one-shot system media-volume control; no background components. */
abstract class VolumeActivity : Activity() {
    protected abstract val direction: Int

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (savedInstanceState == null) {
                getSystemService(AudioManager::class.java)?.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    direction,
                    AudioManager.FLAG_SHOW_UI
                )
            }
        } finally {
            // Theme.NoDisplay requires the activity to finish before it resumes.
            finish()
        }
    }
}

class VolumeUpActivity : VolumeActivity() {
    override val direction = AudioManager.ADJUST_RAISE
}

class VolumeDownActivity : VolumeActivity() {
    override val direction = AudioManager.ADJUST_LOWER
}
