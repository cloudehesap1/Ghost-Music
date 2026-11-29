plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.ghostmusic.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ghostmusic.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-mvp"
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        // YALNIZCA TEST İÇİN. Play Store'a yüklenecek sürüm kendi gizli anahtarınızla imzalanmalıdır.
        create("testKey") {
            storeFile = file("test-signing.keystore")
            storePassword = "ghostmusic"
            keyAlias = "ghost"
            keyPassword = "ghostmusic"
        }
    }

    buildTypes {
        getByName("debug") {
            buildConfigField("boolean", "MEASUREMENT_TOOLS", "true")
            signingConfig = signingConfigs.getByName("testKey")
        }
        getByName("release") {
            isMinifyEnabled = false
            buildConfigField("boolean", "MEASUREMENT_TOOLS", "false")
            signingConfig = signingConfigs.getByName("testKey")
        }
        // Performans ölçümü için: release gibi optimize, ama ölçüm ve test ekranları açık.
        create("measure") {
            initWith(getByName("release"))
            buildConfigField("boolean", "MEASUREMENT_TOOLS", "true")
            matchingFallbacks += listOf("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // FLAC ve model sıkıştırılmadan paketlenir: C++ tarafı doğrudan bellek eşlemesiyle okur.
        noCompress += listOf("flac", "task")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            pickFirsts += listOf("**/libc++_shared.so")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core:audio"))
    implementation(project(":core:camera"))
    implementation(project(":core:handtracking"))
    implementation(project(":core:settings"))
    implementation(project(":instruments:piano"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
}
