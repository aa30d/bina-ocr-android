import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Optional release signing. Export these four variables (locally or in CI) and
// `assembleRelease` produces a signed, installable APK. Without them the release
// APK stays unsigned, like a stock Android Studio project.
val releaseKeystorePath: String? = System.getenv("BINA_KEYSTORE_PATH")
val releaseStorePassword: String? = System.getenv("BINA_KEYSTORE_PASSWORD")
val releaseKeyAlias: String? = System.getenv("BINA_KEY_ALIAS")
val releaseKeyPassword: String? = System.getenv("BINA_KEY_PASSWORD")
val hasReleaseSigning = listOf(releaseKeystorePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
    .none { it.isNullOrBlank() }

android {
    namespace = "ir.bina.ocr"
    compileSdk = 36

    defaultConfig {
        applicationId = "ir.bina.ocr"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // LiteRT 2.4.1 ships a Kotlin API module built with a newer compiler than
        // ours. This app only uses its Java Interpreter API, so the metadata gate
        // would reject the jar without any benefit.
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    implementation("androidx.compose.ui:ui:1.8.3")
    implementation("androidx.compose.ui:ui-graphics:1.8.3")
    implementation("androidx.compose.foundation:foundation:1.8.3")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // LiteRT runtime (formerly TensorFlow Lite). The Rizeh readers are INT4
    // LiteRT flatbuffers with five width signatures; the legacy Interpreter API
    // is the CPU/XNNPACK path that is still shipped in the 2.x runtime.
    implementation("com.google.ai.edge.litert:litert:2.4.1")

    // ONNX Runtime, used by the Bina 0.4 Microscopy detectors and reader.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

    testImplementation("junit:junit:4.13.2")

    debugImplementation("androidx.compose.ui:ui-tooling:1.8.3")
    implementation("androidx.compose.ui:ui-tooling-preview:1.8.3")
}
