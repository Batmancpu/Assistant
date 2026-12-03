plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.mangoloads.assistant"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.mangoloads.assistant"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1"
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
