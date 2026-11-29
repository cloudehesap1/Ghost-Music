plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.ghostmusic.camera"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    buildTypes { create("measure") { initWith(getByName("release")) } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    api(libs.camerax.core)
    implementation(libs.camerax.camera2)
    api(libs.camerax.lifecycle)
    implementation(libs.androidx.core.ktx)
}
