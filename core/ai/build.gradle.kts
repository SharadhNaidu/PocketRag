plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.objectbox)
}

android {
    namespace = "com.pocketrag.core.ai"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // MediaPipe
    implementation(libs.mediapipe.tasks.genai)
    implementation(libs.mediapipe.tasks.text)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // PDF text extraction
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
}
