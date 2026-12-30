package dev.mousevolume

import android.media.AudioManager
import android.view.KeyEvent

/** Optional one-shot media and volume shortcuts available in the combined flavor. */
class MuteActivity : VolumeActivity() {
    override val direction = AudioManager.ADJUST_TOGGLE_MUTE
}

class NextTrackActivity : MediaKeyActivity() {
    override val keyCode = KeyEvent.KEYCODE_MEDIA_NEXT
}

class PreviousTrackActivity : MediaKeyActivity() {
    override val keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS
}

class FastForwardActivity : MediaKeyActivity() {
    override val keyCode = KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
}

class RewindActivity : MediaKeyActivity() {
    override val keyCode = KeyEvent.KEYCODE_MEDIA_REWIND
}

class StopActivity : MediaKeyActivity() {
    override val keyCode = KeyEvent.KEYCODE_MEDIA_STOP
}

class PlayActivity : MediaKeyActivity() {
    override val keyCode = KeyEvent.KEYCODE_MEDIA_PLAY
}

class PauseActivity : MediaKeyActivity() {
    override val keyCode = KeyEvent.KEYCODE_MEDIA_PAUSE
}
