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
        // Bumped so every APK is distinct on-device (versionCode 2 = parking step).
        versionCode = 2
        versionName = "0.2.0-parking-build2"
        buildConfigField("String", "BUILD_TAG", "\"bf-park-2026-12-28\"")
    }

    buildFeatures {
        buildConfig = true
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
}
