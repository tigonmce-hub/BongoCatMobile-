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
        applicationId = "com.example.bongocat"
        minSdk = 26
        targetSdk = 34
        versionCode = 50
        versionName = "4.3.4 beta" // Public beta for everyone
        resValue("string", "app_name", "Bombi Cat Mobile 4.3.4 beta")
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