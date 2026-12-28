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
        // 0.01 sequence reset (next: 0.02, 0.03 ... until bumped). versionCode stays
        // monotonic (4 > 3) because Android refuses to install a lower versionCode
        // over an existing app; versionName carries the visible 0.01 sequence.
        versionCode = 4
        versionName = "0.01"
        buildConfigField("String", "BUILD_TAG", "\"bf-0.01-reset-2026-12-28\"")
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
