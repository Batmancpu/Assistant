import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val release = Properties().apply {
    rootProject.file("release.properties").inputStream().use { load(it) }
}

android {
    namespace = "com.mangoloads.siri"
    compileSdk = 35
    defaultConfig {
        applicationId = release.getProperty("PACKAGE_ID")
        minSdk = 35
        targetSdk = 35
        versionCode = release.getProperty("VERSION_CODE").toInt()
        versionName = release.getProperty("VERSION_NAME")
        ndk { abiFilters += "arm64-v8a" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += "onnx" }
}
dependencies {
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    testImplementation("junit:junit:4.13.2")
}
