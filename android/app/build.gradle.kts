plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.rarandorn.kirimaja"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.rarandorn.kirimaja"
        minSdk = 23
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Build pertama memakai debug key supaya APK rilis langsung bisa dipasang.
            signingConfig = signingConfigs.getByName("debug")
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

// Tanpa dependensi eksternal: hanya framework Android + Kotlin stdlib.
// Tidak ada AdMob, Firebase, Analytics, Billing, ataupun library berat.
dependencies {
}
