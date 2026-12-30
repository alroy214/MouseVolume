<h1 align="center">MouseVolume</h1>
<p align="center"><strong>One-tap Android volume &amp; media shortcuts — plus a combined hub with toggleable modes and verified GitHub updates.</strong></p>
<div align="center">
<table>
  <tr>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_app.png" width="64" height="64" alt=""><br><strong>Mouse Volume</strong></td>
    <td align="center"><img src="./app/src/main/res/mipmap-xxhdpi/ic_volume_up.png" width="64" height="64" alt=""><br><strong>Volume Up</strong></td>
    <td align="center"><img src="./app/src/main/res/mipmap-xxhdpi/ic_volume_down.png" width="64" height="64" alt=""><br><strong>Volume Down</strong></td>
    <td align="center"><img src="./app/src/main/res/mipmap-xxhdpi/ic_play_pause.png" width="64" height="64" alt=""><br><strong>Play/Pause</strong></td>
  </tr>
</table>
</div>

<p align="center"><strong><a href="https://github.com/alroy214/MouseVolume/releases/latest">Download signed APKs ↗</a></strong> · Android 8.0+ · MIT</p>

Each shortcut closes immediately after adjusting volume or dispatching a media key event. The app you were using stays in the foreground. No background service, accessibility access, or root required.

## Choose an APK

| Download | What it installs |
| --- | --- |
| **[Combined · recommended](https://github.com/alroy214/MouseVolume/releases/latest/download/app-combined-release.apk)** | Settings hub (`Mouse Volume`), **2 default shortcuts** (Volume Up, Volume Down), **9 optional media shortcuts** (disabled by default, including Play/Pause, toggleable in-app), and a single-channel GitHub Releases updater. |
| [Volume Up](https://github.com/alroy214/MouseVolume/releases/latest/download/app-up-release.apk) · [Volume Down](https://github.com/alroy214/MouseVolume/releases/latest/download/app-down-release.apk) · [Play/Pause](https://github.com/alroy214/MouseVolume/releases/latest/download/app-playpause-release.apk) | Ultra-minimal standalone apps (no UI, no internet permission), useful when a shortcut picker only shows one entry per app. |

Install the combined APK, open **Mouse Volume** to toggle whichever shortcuts you want visible, or tap any shortcut icon directly. If you previously installed a debug-signed build, uninstall it before installing the signed release. Existing shortcut assignments may need to be set again.

## Shortcuts in Combined

- **Enabled by default:** Volume Up, Volume Down
- **Optional (disabled by default — enable anytime in the Mouse Volume app):** Play/Pause, Mute, Next Track, Previous Track, Fast Forward, Rewind, Stop, Play, Pause

<div align="center">
<table>
  <tr>
    <td align="center"><img src="./app/src/main/res/mipmap-xxhdpi/ic_play_pause.png" width="52" height="52" alt=""><br>Play/Pause</td>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_mute.png" width="52" height="52" alt=""><br>Mute</td>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_next.png" width="52" height="52" alt=""><br>Next</td>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_previous.png" width="52" height="52" alt=""><br>Previous</td>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_fast_forward.png" width="52" height="52" alt=""><br>Fast Forward</td>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_rewind.png" width="52" height="52" alt=""><br>Rewind</td>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_stop.png" width="52" height="52" alt=""><br>Stop</td>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_play.png" width="52" height="52" alt=""><br>Play</td>
    <td align="center"><img src="./app/src/combined/res/mipmap-xxhdpi/ic_pause.png" width="52" height="52" alt=""><br>Pause</td>
  </tr>
</table>
</div>

<details>
<summary>Optional: map the shortcuts to mouse buttons</summary>

Use your device’s app-shortcut picker, if it has one. For example, on supported Samsung devices: **Settings → General management → Mouse and trackpad → Additional button 1/2 → Open app**.

If the picker shows only one entry for the combined APK, uninstall it and use the separate Up, Down, and Play/Pause APKs. Each volume shortcut changes volume once per launch; holding a button does not auto-repeat. Button forwarding depends on the device and connection.

</details>

## Engineering approach

- **System integration:** one-shot `Theme.NoDisplay` activities call `AudioManager.adjustStreamVolume` (for Volume Up, Volume Down, and Mute) and `AudioManager.dispatchMediaKeyEvent` (for Play/Pause, Next, Previous, Fast Forward, Rewind, Stop, Play, and Pause).
- **Lifecycle:** every shortcut activity finishes immediately in `onCreate`; saved-instance-state handling avoids repeating the action on recreation.
- **Toggleable modes (`combined`):** `MainActivity` toggles each shortcut's launcher component via `PackageManager.setComponentEnabledSetting` so disabled shortcuts stay hidden from launchers and button pickers.
- **In-app updates (`combined`):** manual single-channel check against official `alroy214/MouseVolume` GitHub Releases, verifying exact asset size, SHA-256 digest, package name, higher `versionCode`, and matching APK signing certificate before handing off to Android's system package installer via a private read-only `ContentProvider`.
- **Packaging:** `combined`, `up`, `down`, and `playpause` product flavors. Standalone APKs declare only `MODIFY_AUDIO_SETTINGS`; `combined` additionally declares `INTERNET` and `REQUEST_INSTALL_PACKAGES` for its updater.

<details>
<summary>Verify APK checksums</summary>

SHA-256 digests reported by GitHub for version 1.0.2:

| APK | SHA-256 |
| --- | --- |
| [Combined](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-combined-release.apk) | `ee7be6b2a9dfcc2b1883eae5b6b104ad2b9e72ba9272ec36a5b7a9e47349bba4` |
| [Volume Up](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-up-release.apk) | `5cb18737e212332240a3aca2fea159b9ad75674c8e66ff713bda9a4231ff5baf` |
| [Volume Down](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-down-release.apk) | `f37a3440ceae0321799374624f0831282b8bdfc877c6beb8a1505177162acf38` |

These checksums apply only to version 1.0.2. For later releases (including `v1.1.0`) use the matching asset digest on the GitHub release page.

</details>

## Build

Use JDK 17, Android SDK Platform 35, and Gradle 8.9. Open the project directory in Android Studio and select an installed Gradle 8.9 distribution if prompted. The Gradle wrapper JAR is intentionally not bundled. With Gradle 8.9 installed, run `gradle wrapper --gradle-version 8.9` to generate the wrapper, or run `gradle :app:assembleDebug` directly.

The four product flavors are `combined`, `up`, `down`, and `playpause`. Debug APKs are written to `app/build/outputs/apk/<flavor>/debug/`. On same-repository pull requests, pushes to `main`, or manual dispatch, GitHub Actions builds, checks, and publishes all four non-debuggable APKs signed with the permanent MouseVolume key directly (without ZIP packaging) as a rolling pre-release (`preview-pr-<number>` or `preview-latest`), so preview installs update in place. Fork pull requests fall back to unsigned/debug verification without signing secrets.

The project targets Android API 35 and uses Kotlin and Android APIs without additional runtime libraries beyond the Kotlin standard library.

## Publish a release

Configure the GitHub Actions repository secrets `MOUSEVOLUME_KEYSTORE_BASE64` (base64 of a dedicated PKCS12 keystore with alias `mousevolume`) and `MOUSEVOLUME_KEYSTORE_PASSWORD` (the store/key password). Keep the keystore and password securely backed up and retain the same signing identity for future updates. Never commit signing keys or passwords.

After increasing `versionName` and `versionCode`, run **Build and publish signed release APKs** manually from the main branch. The workflow builds and checks all four signed, non-debuggable release APKs before publishing them. Existing releases are not overwritten.

## License

MIT. See [LICENSE](LICENSE).
