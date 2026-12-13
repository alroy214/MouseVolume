# MouseVolume

MouseVolume adds two Android shortcuts: **Volume Up** and **Volume Down**. Each shortcut adjusts media volume one step and closes, leaving the foreground app in place. You can launch them directly, or map them to mouse buttons on devices that support app shortcuts.

![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF) ![Release](https://img.shields.io/badge/Release-v1.0.2-3DDC84)

## Engineering approach

- **System integration:** one-shot activities call `AudioManager.adjustStreamVolume` for the media stream and request the native volume overlay.
- **Lifecycle:** the no-display activity finishes immediately; saved-instance-state handling avoids repeating the adjustment on recreation.
- **Packaging:** combined, up and down product flavors provide alternative launcher configurations for device-specific app pickers.

Requires Android 8.0 or later and the standard audio-settings permission. No Internet access, accessibility service, root or background service is required.

## Install and use

1. Download the signed APKs from the [latest stable release](https://github.com/alroy214/MouseVolume/releases/latest).
2. Install `app-combined-release.apk` to add both Volume Up and Volume Down launchers. Open each launcher to check that it changes the media volume.
3. On supported Samsung devices, open **Settings > General management > Mouse and trackpad > Additional button 1/2 > Open app** and assign the desired volume launcher to each button. Menu names and available options may vary by device and system version.
4. If the app picker shows only one entry for the combined app, uninstall it and install both `app-up-release.apk` and `app-down-release.apk`. These are separate apps that provide one volume control each.

The app changes volume once per launch and does not implement automatic repeat while a button is held. Mouse-button forwarding and repeated launches depend on the device, operating system, and connection method. If a shortcut does not respond, check that each launcher works directly, then check the mouse-button assignment and connection.

When migrating from a debug-signed build, uninstall the previous app before installing the release APKs and assign the buttons again. Future updates signed with the same release key can be installed over the matching release app.

## Release verification

Version 1.0.2 is the current published release at the time of this documentation update. The three APKs have GitHub-reported SHA-256 asset digests; compare the downloaded file with the matching digest before installation.

| APK | SHA-256 |
| --- | --- |
| [Combined](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-combined-release.apk) | `ee7be6b2a9dfcc2b1883eae5b6b104ad2b9e72ba9272ec36a5b7a9e47349bba4` |
| [Volume Up](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-up-release.apk) | `5cb18737e212332240a3aca2fea159b9ad75674c8e66ff713bda9a4231ff5baf` |
| [Volume Down](https://github.com/alroy214/MouseVolume/releases/download/v1.0.2/app-down-release.apk) | `f37a3440ceae0321799374624f0831282b8bdfc877c6beb8a1505177162acf38` |

These checksums apply only to version 1.0.2. For later releases use the matching asset digest.

## Build

Use JDK 17, Android SDK Platform 35, and Gradle 8.9. Open the project directory in Android Studio and select an installed Gradle 8.9 distribution if prompted. The Gradle wrapper JAR is intentionally not bundled. With Gradle 8.9 installed, run `gradle wrapper --gradle-version 8.9` to generate the wrapper, or run `gradle :app:assembleDebug` directly.

The three product flavors are `combined`, `up`, and `down`. Debug APKs are written to `app/build/outputs/apk/<flavor>/debug/`. GitHub Actions builds and checks all three debug variants on pull requests targeting main, pushes to main or through manual dispatch. Debug artifacts are intended for development and testing.

The project targets Android API 35 and uses Kotlin and Android APIs without additional runtime libraries beyond the Kotlin standard library.

## Publish a release

Configure the GitHub Actions repository secrets `MOUSEVOLUME_KEYSTORE_BASE64` (base64 of a dedicated PKCS12 keystore with alias `mousevolume`) and `MOUSEVOLUME_KEYSTORE_PASSWORD` (the store/key password). Keep the keystore and password securely backed up and retain the same signing identity for future updates. Never commit signing keys or passwords.

After increasing `versionName` and `versionCode`, run **Build and publish signed release APKs** manually from the main branch. The workflow builds and checks all three signed, non-debuggable release APKs before publishing them. Existing releases are not overwritten.

## License

MIT. See [LICENSE](LICENSE).
