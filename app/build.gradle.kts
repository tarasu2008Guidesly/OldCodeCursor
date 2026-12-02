plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bhashalens.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.bhashalens.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.10.0"
    }

    signingConfigs {
        // One fixed key for every build, so a new APK installs as an UPDATE over the old one and keeps
        // the saved Gemini key and settings. The key is NOT in the repo: CI decodes it from the
        // BHASHALENS_KEYSTORE_BASE64 / BHASHALENS_KEYSTORE_PASSWORD repository secrets.
        val storePath = System.getenv("BHASHALENS_KEYSTORE_FILE")
        val storePass = System.getenv("BHASHALENS_KEYSTORE_PASSWORD")
        if (!storePath.isNullOrBlank() && !storePass.isNullOrBlank()) {
            create("sideload") {
                storeFile = file(storePath)
                storePassword = storePass
                keyAlias = "bhashalens"
                keyPassword = storePass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Without the secrets (e.g. a local build) fall back to the debug key.
            signingConfig = signingConfigs.findByName("sideload") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")

    // Hindi (Devanagari) text recognition, BUNDLED inside the APK.
    // Works offline from the first launch; no Google Play services download needed.
    implementation("com.google.mlkit:text-recognition-devanagari:16.0.1")

    // On-device Hindi -> English / Tamil translation. Each language pack downloads once (needs internet the first time).
    implementation("com.google.mlkit:translate:17.0.3")

    testImplementation("junit:junit:4.13.2")
}
