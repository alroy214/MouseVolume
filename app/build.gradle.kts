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
        versionCode = 2
        versionName = "1.0.1"
    }
    flavorDimensions += "mode"
    productFlavors {
        create("combined") { dimension = "mode" }
        create("up") { dimension = "mode"; applicationIdSuffix = ".up" }
        create("down") { dimension = "mode"; applicationIdSuffix = ".down" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
