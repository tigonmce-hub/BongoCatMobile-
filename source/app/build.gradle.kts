plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.bongocat"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.bongocat"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "2.6"
    }
}
