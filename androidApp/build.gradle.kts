import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ciBuildNumber = (
    System.getenv("PROJECT_BUILD_NUMBER")
        ?: System.getenv("VERSION_CODE")
        ?: System.getenv("CM_BUILD_NUMBER")
        ?: System.getenv("GITHUB_RUN_NUMBER")
        ?: "1"
).toIntOrNull()?.coerceAtLeast(1) ?: 1

val ciAppVersion = (System.getenv("APP_VERSION") ?: "1.0").trim().ifEmpty { "1.0" }
val keystorePath = (System.getenv("CM_KEYSTORE_PATH") ?: System.getenv("ANDROID_KEYSTORE_PATH") ?: "").trim()
val keystorePassword = (System.getenv("CM_KEYSTORE_PASSWORD") ?: System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: "").trim()
val keyAliasName = (System.getenv("CM_KEY_ALIAS") ?: System.getenv("ANDROID_KEY_ALIAS") ?: "").trim()
val keyPasswordVal = (System.getenv("CM_KEY_PASSWORD") ?: System.getenv("ANDROID_KEY_PASSWORD") ?: keystorePassword).trim()
val hasReleaseKeystore = keystorePath.isNotEmpty() && File(keystorePath).exists() && keystorePassword.isNotEmpty() && keyAliasName.isNotEmpty()

android {
    namespace = "cz.mares.foehammer"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "cz.mares.foehammer"
        minSdk = 24
        targetSdk = 37
        versionCode = ciBuildNumber
        versionName = "$ciAppVersion.$ciBuildNumber"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseKeystore) {
                storeFile = File(keystorePath)
                storePassword = keystorePassword
                keyAlias = keyAliasName
                keyPassword = keyPasswordVal.ifEmpty { keystorePassword }
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = false
            excludes += listOf(
                "**/libmlkit_google_ocr_pipeline.so",
                "**/libimage_processing_util_jni.so"
            )
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui-tooling-preview:1.13.0")
    debugImplementation("androidx.compose.ui:ui-tooling:1.13.0")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    implementation("com.google.android.gms:play-services-base:18.5.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
