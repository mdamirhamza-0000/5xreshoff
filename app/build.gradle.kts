plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.reshoff.shortsguard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.reshoff.shortsguard"
        minSdk = 28 // GLOBAL_ACTION_LOCK_SCREEN needs API 28
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
