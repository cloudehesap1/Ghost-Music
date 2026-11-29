import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.ghostmusic.handtracking"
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
    api(libs.mediapipe.tasks.vision)
    api(project(":core:camera"))
    implementation(libs.androidx.core.ktx)
}

// MediaPipe Hand Landmarker modeli (Apache 2.0). Depoya konmaz; derlemede indirilir ve SHA-256 ile doğrulanır.
// Kaynak: https://ai.google.dev/edge/mediapipe/solutions/vision/hand_landmarker
val handModelUrl = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
// SHA-256 gradle.properties içindeki ghost.handModelSha256 ile sabitlenir (ilk CI derlemesinde ölçüldü, 7 819 105 bayt).
val handModelSha256 = (project.findProperty("ghost.handModelSha256") as String?) ?: ""
val handModelFile = file("src/main/assets/hand_landmarker.task")

val downloadHandModel by tasks.registering {
    outputs.file(handModelFile)
    doLast {
        if (!handModelFile.exists() || handModelFile.length() < 1_000_000L) {
            handModelFile.parentFile.mkdirs()
            logger.lifecycle("El modeli indiriliyor: $handModelUrl")
            URI(handModelUrl).toURL().openStream().use { input ->
                handModelFile.outputStream().use { input.copyTo(it) }
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(handModelFile.readBytes())
            .joinToString("") { "%02x".format(it) }
        logger.lifecycle("hand_landmarker.task sha256=$digest boyut=${handModelFile.length()}")
        if (handModelSha256.isNotEmpty() && handModelSha256 != digest) {
            throw GradleException("El modeli SHA-256 uyuşmuyor: beklenen $handModelSha256, bulunan $digest")
        }
    }
}
tasks.named("preBuild") { dependsOn(downloadHandModel) }
