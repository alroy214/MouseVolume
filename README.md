<h1 align="center">MouseVolume</h1>
<p align="center"><strong>One-tap Android volume &amp; media shortcuts — combined hub with toggleable modes, one-tap standalone add-on installs, and verified GitHub updates.</strong></p>
<div align="center">
<table>
  <tr>
    <td align="center" valign="top" width="156"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_app.png" width="56" height="56" alt="Mouse Volume"><br><strong>Mouse Volume</strong></td>
    <td align="center" valign="top" width="156"><img src="./app/src/main/res/mipmap-xxhdpi/ic_play_pause.png" width="56" height="56" alt="Play/Pause"><br><strong>Play/Pause</strong></td>
  </tr>
  <tr>
    <td align="center" valign="top" width="156"><img src="./app/src/main/res/mipmap-xxhdpi/ic_volume_up.png" width="56" height="56" alt="Volume Up"><br><strong>Volume Up</strong></td>
    <td align="center" valign="top" width="156"><img src="./app/src/main/res/mipmap-xxhdpi/ic_volume_down.png" width="56" height="56" alt="Volume Down"><br><strong>Volume Down</strong></td>
  </tr>
</table>
</div>

<p align="center"><strong><a href="https://github.com/alroy214/MouseVolume/releases/latest">Download signed APKs ↗</a></strong> · Android 8.0+ · MIT</p>

Each shortcut closes immediately after adjusting volume or dispatching a media key event. The app you were using stays in the foreground. No background service, accessibility access, or root required.

## Choose an APK

| Download | What it installs |
| --- | --- |
| **[Combined · recommended](https://github.com/alroy214/MouseVolume/releases/latest/download/app-combined-release.apk)** | Settings hub (`Mouse Volume`), **2 default shortcuts** (Volume Up, Volume Down), **9 optional media shortcuts** (disabled by default, toggleable in-app), **one-tap standalone add-on installer** for all 11 actions, and a single-channel GitHub Releases updater. |
| **Standalone add-on APKs** (11 ultra-minimal apps) | Single-shortcut apps with no UI and no internet permission (only `MODIFY_AUDIO_SETTINGS`) — ideal for package-only pickers like Samsung `Cmd + ...` shortcuts. Install any of them right from inside **Mouse Volume**, or download directly from [Releases](https://github.com/alroy214/MouseVolume/releases/latest). |

Install the combined APK, open **Mouse Volume** to toggle shortcuts or tap **Install add-on** on any action to install it as its own independent app. If you previously installed a debug-signed build, uninstall it once before installing the signed release.

## All 11 Shortcuts (Combined & Standalone Add-ons)

- **Enabled by default in Combined:** Volume Up, Volume Down
- **Optional in Combined (disabled by default — toggle or install as standalone add-on in-app):** Play/Pause, Mute, Next Track, Previous Track, Fast Forward, Rewind, Stop, Play, Pause

<div align="center">
<table>
  <tr>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_play_pause.png" width="56" height="56" alt="Play/Pause"><br>Play/Pause</td>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_mute.png" width="56" height="56" alt="Mute"><br>Mute</td>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_next.png" width="56" height="56" alt="Next"><br>Next</td>
  </tr>
  <tr>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_previous.png" width="56" height="56" alt="Previous"><br>Previous</td>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_fast_forward.png" width="56" height="56" alt="Fast Forward"><br>Forward</td>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_rewind.png" width="56" height="56" alt="Rewind"><br>Rewind</td>
  </tr>
  <tr>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_stop.png" width="56" height="56" alt="Stop"><br>Stop</td>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_play.png" width="56" height="56" alt="Play"><br>Play</td>
    <td align="center" valign="top" width="112"><img src="./app/src/main/res/mipmap-xxhdpi/ic_pause.png" width="56" height="56" alt="Pause"><br>Pause</td>
  </tr>
</table>
</div>

<details>
<summary>Optional: map the shortcuts to mouse buttons or keyboard shortcuts</summary>

Use your device’s app-shortcut picker, if it has one. For example, on supported Samsung devices:
- **Mouse buttons:** **Settings → General management → Mouse and trackpad → Additional button 1/2 → Open app**
- **Keyboard shortcuts (`Cmd + ...`):** **Settings → General management → Physical keyboard → App shortcuts**
- **Samsung Book Cover Keyboard favorite app keys (`Fn + APP1 / APP2 / APP3`, including DeX):**
  1. Open **Mouse Volume** and install the desired shortcut as a standalone add-on (**Install add-on**).
  2. Tap **Bind key** next to that installed add-on to open its temporary foreground binding window.
  3. While that window is focused, press and hold **Fn + APP1 / APP2 / APP3** for ~3 seconds until Samsung saves the shortcut.
  4. Tap **Done & close** (or **Close bind** in **Mouse Volume**). From then on, pressing the key triggers the action silently in the background with no window or flash.

If a picker only lets you select one entry per app package (such as Samsung `Cmd + ...` or `APP1`–`APP3` shortcuts), open **Mouse Volume** and tap **Install add-on** on the specific shortcuts you want — each add-on installs as its own lightweight package (`dev.mousevolume.<mode>`) with no UI window during normal execution.

</details>

## Engineering approach

- **System integration:** one-shot `Theme.NoDisplay` activities call `AudioManager.adjustStreamVolume` (for Volume Up, Volume Down, and Mute) and `AudioManager.dispatchMediaKeyEvent` (for Play/Pause, Next, Previous, Fast Forward, Rewind, Stop, Play, and Pause).
- **Lifecycle:** every shortcut activity finishes immediately in `onCreate`; saved-instance-state handling avoids repeating the action on recreation.
- **Temporary key-bind mode (standalone add-ons):** each standalone add-on includes a non-launcher `KeyBindActivity` (off by default, hidden from launchers and Recents) that only opens its binding screen when invoked from `Mouse Volume` with a fresh one-shot nonce (plus caller identity check on Android 14+), and closes cleanly on demand or via **Close bind**. If invoked directly without a fresh bind request, it silently dispatches the add-on's audio action and finishes immediately.
- **Toggleable modes (`combined`):** `MainActivity` toggles each shortcut's launcher component via `PackageManager.setComponentEnabledSetting` so disabled shortcuts stay hidden from launchers and button pickers.
- **In-app updates & standalone add-ons (`combined`):** single-channel check against official `alroy214/MouseVolume` GitHub Releases (with ETag caching and automatic `github.com/releases/latest` fallback on shared-IP rate limits), supporting one-tap add-on installs and sequential **Update all add-ons**, verifying exact byte size, SHA-256 digest when present, expected package name, and matching RSA signing certificate before handing off to Android's package installer via a private read-only `ContentProvider`.
- **Packaging:** 12 product flavors (`combined`, `up`, `down`, `playpause`, `mute`, `next`, `previous`, `fastforward`, `rewind`, `stop`, `play`, `pause`) published with versioned APK names (`MouseVolume-<flavor>-v<version>.apk`). Standalone APKs declare only `MODIFY_AUDIO_SETTINGS`; `combined` additionally declares `INTERNET`, `REQUEST_INSTALL_PACKAGES`, and `<queries>` for the 11 add-on package IDs.

## Build

Use JDK 17, Android SDK Platform 35, and Gradle 8.9. Open the project directory in Android Studio and select an installed Gradle 8.9 distribution if prompted. The Gradle wrapper JAR is intentionally not bundled. With Gradle 8.9 installed, run `gradle wrapper --gradle-version 8.9` to generate the wrapper, or run `gradle :app:assembleDebug` directly.

The 12 product flavors are `combined`, `up`, `down`, `playpause`, `mute`, `next`, `previous`, `fastforward`, `rewind`, `stop`, `play`, and `pause`. On same-repository pull requests, pushes to `main`, or manual dispatch, GitHub Actions builds, checks, and publishes all 12 non-debuggable APKs signed with the permanent MouseVolume key directly (without ZIP packaging) as a rolling pre-release (`preview-pr-<number>` or `dev-main`), so preview installs update in place. Fork pull requests fall back to debug verification without signing secrets.

The project targets Android API 35 and uses Kotlin and Android APIs without additional runtime libraries beyond the Kotlin standard library.

## Publish a release

Configure the GitHub Actions repository secrets `MOUSEVOLUME_KEYSTORE_BASE64` (base64 of a dedicated PKCS12 keystore with alias `mousevolume`) and `MOUSEVOLUME_KEYSTORE_PASSWORD` (the store/key password). Keep the keystore and password securely backed up and retain the same signing identity for future updates. Never commit signing keys or passwords.

After increasing `versionName` and `versionCode`, run **Build and publish signed release APKs** manually from the main branch. The workflow builds and checks all 12 signed, non-debuggable release APKs before publishing them. Existing releases are not overwritten.

## License

MIT. See [LICENSE](LICENSE).
