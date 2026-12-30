# Approved launcher artwork

All 12 icons share the same 887 x 887 glossy squircle silhouette and transparent alpha mask:

- `volume_up.png` (`ic_volume_up`) — cyan/blue two-wave speaker
- `volume_down.png` (`ic_volume_down`) — purple/blue one-wave speaker
- `play_pause.png` (`ic_play_pause`) — emerald/teal play/pause glyph
- `mute.png` (`ic_mute`) — coral/crimson muted speaker
- `next_track.png` (`ic_next`) — sky/royal-blue next-track glyph
- `previous_track.png` (`ic_previous`) — periwinkle/indigo previous-track glyph
- `fast_forward.png` (`ic_fast_forward`) — tangerine/orange double-forward glyph
- `rewind.png` (`ic_rewind`) — golden/amber double-rewind glyph
- `stop.png` (`ic_stop`) — magenta/berry stop square
- `play.png` (`ic_play`) — fresh emerald play triangle
- `pause.png` (`ic_pause`) — orchid/plum pause bars
- `app_hub.png` (`ic_app`) — slate/midnight mouse hub icon (`combined` only)

All 11 shortcut launcher resources live in `app/src/main/res/` so every standalone flavor and `combined` share them cleanly, while `ic_app` lives in `app/src/combined/res/`. Legacy mipmaps use 48, 72, 96, 144, and 192 pixels for mdpi through xxxhdpi. Adaptive foregrounds scale each tile uniformly to 54dp within a transparent 108dp canvas.
