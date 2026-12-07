plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.timelog"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.timelog"
        minSdk = 29
        targetSdk = 34
        versionCode = 5
        versionName = "2.3-alpha"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
