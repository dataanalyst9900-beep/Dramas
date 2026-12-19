plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.mytv"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.mytv"
        minSdk = 24
        targetSdk = 34
        // every GitHub Actions run has a higher number, which is how the in-app updater knows a build is newer
        val buildNo = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = buildNo
        versionName = "1.0"   // user-facing version: bump by hand (versionCode stays the build number so updates still work)
    }

    // one fixed key for every build, so a new APK can install over the old one
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("signing/mytv.jks")
            storePassword = "mytvmytv"
            keyAlias = "mytv"
            keyPassword = "mytvmytv"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // WireGuard userspace tunnel (used for the built-in VPN)
    implementation("com.wireguard.android:tunnel:1.0.20230706")
    // built-in fast player (ExoPlayer) + stream extractor, so videos play without YouTube's embedded page
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.2")
}
