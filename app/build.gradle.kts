plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.musicfree"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.musicfree"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }

    buildTypes {
        release {
            isMinifyEnabled = true    // R8 strips unused code (the icon library is big)
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // ponytail: signed with the local debug key so anyone can build it; use your own keystore before publishing to Play Store.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

// APK file name: musicFree-v1.0-debug.apk / musicFree-v1.0-release.apk
base.archivesName = "musicFree-v${android.defaultConfig.versionName}"

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")

    testImplementation("junit:junit:4.13.2")
}
