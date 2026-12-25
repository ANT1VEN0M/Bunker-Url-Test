plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.bunker.urltest"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.bunker.urltest"
        minSdk = 24
        targetSdk = 35
        versionCode = 15
        versionName = "1.1.10"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86"))
        }
    }

    // SIGNING ROTATION REQUIRED: storeFile/passwords below are legacy literals
    // tracked in git history — treat this key as exposed. See docs/SIGNING_ROTATION_RU.md.
    // Do not delete app/bunker-release.jks until a rotated key is in CI secrets
    // and build.gradle.kts reads it from the environment (pattern: Bunker-Clipboard-Android).
    signingConfigs {
        create("release") {
            storeFile = file("bunker-release.jks")
            storePassword = "bunker2026"
            keyAlias = "bunker"
            keyPassword = "bunker2026"
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    implementation(libs.work.runtime.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
}
