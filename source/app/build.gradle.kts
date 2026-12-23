plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    buildFeatures { aidl = true }
    namespace = "com.example.bongocat"
    compileSdk = 35

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.example.bongocat.beta"
        minSdk = 26
        targetSdk = 34
        versionCode = 38
        versionName = "3.1.9-natal-beta-device"
    }

    flavorDimensions += "edition"
    productFlavors {
        create("creator") {
            dimension = "edition"
            applicationIdSuffix = ".creator"
            manifestPlaceholders["appLabel"] = "Bombi Cat Beta for Creators"
        }
        create("user") {
            dimension = "edition"
            applicationIdSuffix = ".user"
            manifestPlaceholders["appLabel"] = "Bombi Cat Beta for Users"
        }
    }

    buildTypes {
        debug {
            // Debug build kept for local development only.
        }
        release {
            // Test release: signed with the standard debug key so the tester
            // can install it. Replace with a private release keystore before
            // public distribution.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}