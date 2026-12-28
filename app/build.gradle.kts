plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.zebotech.downloader"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.zebotech.downloader"
        minSdk = 26; targetSdk = 35; val n = rootProject.file("version.txt").readText().trim()
        val (a, b, c) = n.split(".").map { it.toInt() }
        versionCode = a * 10000 + b * 100 + c; versionName = "${n}v"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { compose = true; buildConfig = true }
    signingConfigs { create("release") {
        storeFile = file("release.jks"); keyAlias = "zebo"
        storePassword = System.getenv("KS_PASS"); keyPassword = System.getenv("KS_PASS")
    } }
    buildTypes { release { signingConfig = signingConfigs.getByName("release") } }
    lint { checkReleaseBuilds = false }
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:aria2c:0.18.1")
}
