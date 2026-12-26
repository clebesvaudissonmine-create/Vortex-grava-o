plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 3
val keystore = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotEmpty() }

android {
    namespace = "com.vortex.gravador"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.vortex.gravador"
        minSdk = 29
        targetSdk = 35
        versionCode = buildNumber
        versionName = "0.4.$buildNumber"
    }
    buildFeatures { buildConfig = true }
    if (keystore != null) {
        signingConfigs.getByName("debug") {
            storeFile = file(keystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = "vortex"
            keyPassword = System.getenv("KEYSTORE_PASSWORD")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
