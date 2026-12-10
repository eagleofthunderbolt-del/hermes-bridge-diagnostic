plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "org.hermes.bridge"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.hermes.bridge"
        minSdk = 26
        targetSdk = 32
        versionCode = 19
        versionName = "0.5.2"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
