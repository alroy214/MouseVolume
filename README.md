# MouseVolume

Native Android volume control for Samsung Multi Control.

One Kotlin project; no runtime libraries apart from Kotlin standard library and Android APIs. One-shot media-volume controls for Samsung's Mouse and trackpad > Additional button > Open app. No Internet permission, services, Accessibility, root or external key mapper.

## Build
Use JDK 17, Android SDK Platform 35, Gradle 8.9. In Android Studio open this directory as a project; select an installed Gradle 8.9 distribution if prompted. The Gradle wrapper JAR is intentionally not bundled. With Gradle 8.9 installed, run `gradle wrapper --gradle-version 8.9` to generate the wrapper, or simply run `gradle :app:assembleDebug`. GitHub Actions builds all three variants on pushes to main or via manual dispatch. Download the APK artifact from the completed Actions run.

## Install and test
1. Build/install `combinedDebug` first (app/build/outputs/apk/combined/debug/app-combined-debug.apk). It declares two real launcher Activities (rather than aliases), with labels Volume Up and Volume Down, sharing one Kotlin implementation. Launch each icon manually to confirm one media-volume step and the system volume overlay.
2. In Samsung Settings > General management > Mouse and trackpad > Additional button 1/2 > Open app, check whether both entries appear. Select Volume Down and Volume Up respectively. Test with a directly connected mouse if available, then with Multi Control. Synapse must send the actual side-button events for this test, not only multimedia keys.
3. If the Samsung picker collapses the combined app into one entry, uninstall the combined variant and install `upDebug` and `downDebug`. These have distinct package IDs (`dev.mousevolume.up` and `dev.mousevolume.down`), distinct application labels, and identical shared code. APKs are in app/build/outputs/apk/up/debug and down/debug. No code changes needed.
4. Test rapid presses, holding the button, and whether the foreground window stays in focus. The app does not implement auto-repeat; it changes volume once per launch. Samsung/Multi Control may suppress repeated launches or may not forward mouse buttons at all. Windows-side Synapse macro behavior is not implemented or guaranteed by this app.

Tablet operation was confirmed by the user on version 1.0. Windows-side Razer/Synapse macro behavior remains unresolved. The project targets API 35 and is intended to run on newer Android versions as well, subject to OEM behavior.

## Releases
Debug builds are for CI/testing only. To publish a release, configure the GitHub Actions repository secrets `MOUSEVOLUME_KEYSTORE_BASE64` (base64 of a dedicated PKCS12 keystore with alias `mousevolume`) and `MOUSEVOLUME_KEYSTORE_PASSWORD` (the store/key password). Keep the keystore and password securely backed up; never commit them. Run **Build and publish signed release APKs** manually from the main branch after increasing the version. The workflow builds, verifies and publishes the three signed non-debuggable APKs; existing releases are not overwritten. The first migration from a debug APK requires uninstalling the previous version and assigning the mouse buttons again.

## License
MIT. See [LICENSE](LICENSE).
