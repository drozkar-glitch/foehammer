import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.application")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    listOf(
        iosX64(),
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
        }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.9.3")
            implementation("androidx.core:core-ktx:1.13.1")
            implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
            implementation("com.google.android.gms:play-services-base:18.5.0")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
        }
    }
}

val resolvedVersionCode: Int = (
    System.getenv("VERSION_CODE")
        ?: System.getenv("CM_BUILD_NUMBER")
        ?: System.getenv("GITHUB_RUN_NUMBER")
        ?: project.findProperty("VERSION_CODE")?.toString()
)?.toIntOrNull()?.coerceAtLeast(1) ?: 1

val resolvedVersionName: String = (
    System.getenv("VERSION_NAME")
        ?: System.getenv("APP_VERSION")
        ?: project.findProperty("VERSION_NAME")?.toString()
)?.takeIf { it.isNotBlank() } ?: "1.0.0"

val keystorePath: String? = (
    System.getenv("CM_KEYSTORE_PATH")
        ?: System.getenv("ANDROID_KEYSTORE_PATH")
        ?: project.findProperty("ANDROID_KEYSTORE_PATH")?.toString()
)?.takeIf { it.isNotBlank() && File(it).exists() }

val keystorePassword: String? =
    System.getenv("CM_KEYSTORE_PASSWORD")
        ?: System.getenv("ANDROID_KEYSTORE_PASSWORD")
        ?: project.findProperty("ANDROID_KEYSTORE_PASSWORD")?.toString()

val keyAliasValue: String? =
    System.getenv("CM_KEY_ALIAS")
        ?: System.getenv("ANDROID_KEY_ALIAS")
        ?: project.findProperty("ANDROID_KEY_ALIAS")?.toString()

val keyPasswordValue: String? =
    System.getenv("CM_KEY_PASSWORD")
        ?: System.getenv("ANDROID_KEY_PASSWORD")
        ?: project.findProperty("ANDROID_KEY_PASSWORD")?.toString()

android {
    namespace = "cz.mares.foehammer"
    compileSdk = 36

    defaultConfig {
        applicationId = "cz.mares.foehammer"
        minSdk = 24
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
    }

    signingConfigs {
        if (keystorePath != null && !keystorePassword.isNullOrBlank() && !keyAliasValue.isNullOrBlank()) {
            create("release") {
                storeFile = File(keystorePath)
                storePassword = keystorePassword
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue?.takeIf { it.isNotBlank() } ?: keystorePassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfigs.findByName("release")?.let {
                signingConfig = it
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            excludes += listOf(
                "**/libmlkit_google_ocr_pipeline.so",
                "**/libimage_processing_util_jni.so"
            )
        }
    }
}
