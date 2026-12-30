plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.mousevolume"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.mousevolume"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.2.4"
    }
    val releaseStore = System.getenv("MOUSEVOLUME_KEYSTORE_PATH")
    signingConfigs {
        if (!releaseStore.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = System.getenv("MOUSEVOLUME_KEYSTORE_PASSWORD")
                keyAlias = "mousevolume"
                keyPassword = System.getenv("MOUSEVOLUME_KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("release") {
            isDebuggable = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    flavorDimensions += "mode"
    productFlavors {
        create("combined") { dimension = "mode" }
        create("up") { dimension = "mode"; applicationIdSuffix = ".up" }
        create("down") { dimension = "mode"; applicationIdSuffix = ".down" }
        create("playpause") { dimension = "mode"; applicationIdSuffix = ".playpause" }
        create("mute") { dimension = "mode"; applicationIdSuffix = ".mute" }
        create("next") { dimension = "mode"; applicationIdSuffix = ".next" }
        create("previous") { dimension = "mode"; applicationIdSuffix = ".previous" }
        create("fastforward") { dimension = "mode"; applicationIdSuffix = ".fastforward" }
        create("rewind") { dimension = "mode"; applicationIdSuffix = ".rewind" }
        create("stop") { dimension = "mode"; applicationIdSuffix = ".stop" }
        create("play") { dimension = "mode"; applicationIdSuffix = ".play" }
        create("pause") { dimension = "mode"; applicationIdSuffix = ".pause" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
