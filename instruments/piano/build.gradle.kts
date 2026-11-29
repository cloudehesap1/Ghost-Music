plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.ghostmusic.piano"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    buildTypes { create("measure") { initWith(getByName("release")) } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    api(project(":core:handtracking"))
    api(project(":core:settings"))
    testImplementation(libs.junit)
}
