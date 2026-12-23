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
        versionCode = 40
        versionName = "4.0.0-dual-ui"
    }

    flavorDimensions += "edition"
    productFlavors {
        create("normal") {
            dimension = "edition"
            manifestPlaceholders["appLabel"] = "Bombi Cat Mobile"
        }
        create("creator") {
            dimension = "edition"
            applicationIdSuffix = ".creator"
            manifestPlaceholders["appLabel"] = "Bombi Cat Creator"
        }
        create("user") {
            dimension = "edition"
            applicationIdSuffix = ".user"
            manifestPlaceholders["appLabel"] = "Bombi Cat User"
        }
    }

    buildTypes {
        debug {
            // Debug build kept for local development only.
        }
        release {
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
