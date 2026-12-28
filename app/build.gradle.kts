plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.bee7.bubblefloat"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bee7.bubblefloat"
        minSdk = 26
        targetSdk = 35
        // Bumped so every APK is distinct on-device (versionCode 3 = shizuku step).
        versionCode = 3
        versionName = "0.3.0-shizuku-build3"
        buildConfigField("String", "BUILD_TAG", "\"bf-shizuku-2026-12-28\"")
    }

    buildFeatures {
        buildConfig = true
        // Required: IFreeformShellService.aidl is compiled only when this flag is
        // on. Without it the AIDL stub class is never generated and Kotlin
        // compilation of FreeformShellService.kt / ShizukuFreeformLauncher.kt
        // fails with unresolved references (the :app:compileDebugKotlin red build).
        aidl = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    // Shizuku API + provider (latest 13.x). The provider makes BubbleFloat show up
    // in Shizuku's Authorized applications list once registered in the manifest.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
