plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.tapgrab"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.tapgrab"
        minSdk = 30 // AccessibilityService.takeScreenshot needs Android 11
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // A fixed key, so each new build installs over the previous one.
    // It is public if the repo is public: make a private key before distributing the app.
    signingConfigs {
        create("personal") {
            storeFile = file("personal.keystore")
            storePassword = "android"
            keyAlias = "personal"
            keyPassword = "android"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("personal")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    // Bundled models: OCR runs on the phone with no download.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-devanagari:16.0.1")
    testImplementation("junit:junit:4.13.2")
}
