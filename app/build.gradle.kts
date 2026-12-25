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

    // Release signing comes from the environment only (CI secrets / local env).
    // The keystore and passwords must never be committed. See docs/SIGNING_ROTATION_RU.md.
    val signingStorePath = System.getenv("BUNKER_URL_TEST_KEYSTORE_PATH")
    val signingStorePassword = System.getenv("BUNKER_URL_TEST_STORE_PASSWORD")
    val signingKeyAlias = System.getenv("BUNKER_URL_TEST_KEY_ALIAS")
    val signingKeyPassword = System.getenv("BUNKER_URL_TEST_KEY_PASSWORD")
    val signingReady = !signingStorePath.isNullOrBlank() &&
        !signingStorePassword.isNullOrBlank() &&
        !signingKeyAlias.isNullOrBlank() &&
        !signingKeyPassword.isNullOrBlank() &&
        file(signingStorePath).exists()

    signingConfigs {
        create("release") {
            if (signingReady) {
                storeFile = file(signingStorePath)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (signingReady) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
}
