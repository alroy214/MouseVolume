<h1 align="center">MouseVolume</h1>
<p align="center"><strong>Two Android shortcuts. One volume step per tap.</strong></p>
<div align="center">
<table>
  <tr>
    <td align="center"><img src="./app/src/main/res/mipmap-xxhdpi/ic_volume_up.png" width="72" height="72" alt=""><br><strong>Volume Up</strong></td>
    <td align="center"><img src="./app/src/main/res/mipmap-xxhdpi/ic_volume_down.png" width="72" height="72" alt=""><br><strong>Volume Down</strong></td>
  </tr>
</table>
</div>

<p align="center"><strong><a href="https://github.com/alroy214/MouseVolume/releases/latest">Download signed APKs ↗</a></strong> · Android 8.0+ · MIT</p>

The shortcuts close immediately after adjusting volume. The app you were using stays in the foreground. No background service, accessibility access, root, or internet permission.

## Choose an APK

| Download | What it installs |
| --- | --- |
| **[Combined · recommended](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-combined-release.apk)** | Both shortcuts in one app. |
| [Volume Up](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-up-release.apk) · [Volume Down](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-down-release.apk) | Two separate apps, useful when a shortcut picker only shows one entry per app. |

Install the combined APK and tap each launcher icon to try it. If you previously installed a debug-signed build, uninstall it before installing the signed release. Existing shortcut assignments may need to be set again.

<details>
<summary>Optional: map the shortcuts to mouse buttons</summary>

Use your device’s app-shortcut picker, if it has one. For example, on supported Samsung devices: **Settings → General management → Mouse and trackpad → Additional button 1/2 → Open app**.

If the picker shows only one entry for the combined APK, uninstall it and use the separate Up and Down APKs. The app changes volume once per launch; holding a button does not auto-repeat. Button forwarding depends on the device and connection.

</details>

## Engineering approach

- **System integration:** one-shot activities call `AudioManager.adjustStreamVolume` for the media stream and request the native volume overlay.
- **Lifecycle:** the no-display activity finishes immediately; saved-instance-state handling avoids repeating the adjustment on recreation.
- **Packaging:** combined, up and down product flavors provide alternative launcher configurations for device-specific app pickers.

Uses the standard audio-settings permission.

<details>
<summary>Verify APK checksums</summary>

SHA-256 digests reported by GitHub for version 1.0.2:

| APK | SHA-256 |
| --- | --- |
| [Combined](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-combined-release.apk) | `ee7be6b2a9dfcc2b1883eae5b6b104ad2b9e72ba9272ec36a5b7a9e47349bba4` |
| [Volume Up](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-up-release.apk) | `5cb18737e212332240a3aca2fea159b9ad75674c8e66ff713bda9a4231ff5baf` |
| [Volume Down](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-down-release.apk) | `f37a3440ceae0321799374624f0831282b8bdfc877c6beb8a1505177162acf38` |

These checksums apply only to version 1.0.2. For later releases use the matching asset digest.

</details>

## Build

Use JDK 17, Android SDK Platform 35, and Gradle 8.9. Open the project directory in Android Studio and select an installed Gradle 8.9 distribution if prompted. The Gradle wrapper JAR is intentionally not bundled. With Gradle 8.9 installed, run `gradle wrapper --gradle-version 8.9` to generate the wrapper, or run `gradle :app:assembleDebug` directly.

The three product flavors are `combined`, `up`, and `down`. Debug APKs are written to `app/build/outputs/apk/<flavor>/debug/`. GitHub Actions builds and checks all three debug variants on pull requests targeting main, pushes to main or through manual dispatch. Debug artifacts are intended for development and testing.

The project targets Android API 35 and uses Kotlin and Android APIs without additional runtime libraries beyond the Kotlin standard library.

## Publish a release

Configure the GitHub Actions repository secrets `MOUSEVOLUME_KEYSTORE_BASE64` (base64 of a dedicated PKCS12 keystore with alias `mousevolume`) and `MOUSEVOLUME_KEYSTORE_PASSWORD` (the store/key password). Keep the keystore and password securely backed up and retain the same signing identity for future updates. Never commit signing keys or passwords.

After increasing `versionName` and `versionCode`, run **Build and publish signed release APKs** manually from the main branch. The workflow builds and checks all three signed, non-debuggable release APKs before publishing them. Existing releases are not overwritten.

## License

MIT. See [LICENSE](LICENSE).
