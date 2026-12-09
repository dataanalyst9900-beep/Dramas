plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.maaz.dramatv"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.maaz.mytv"
        minSdk = 24
        targetSdk = 34
        // every GitHub Actions run has a higher number, which is how the in-app updater knows a build is newer
        val buildNo = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = buildNo
        versionName = "1.$buildNo"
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
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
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
}
