plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.insane.cortexai"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.insane.cortexai"
        minSdk = 26
        targetSdk = 34
        versionCode = 24
        versionName = "0.8.0"
        ndk { abiFilters.add("arm64-v8a") }
    }

    // Постоянная подпись: новые сборки ставятся поверх старой без удаления приложения.
    signingConfigs {
        create("cortex") {
            storeFile = file("cortex.keystore")
            storePassword = "cortex-ai"
            keyAlias = "cortex"
            keyPassword = "cortex-ai"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("cortex") }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("cortex")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    // Офлайн-распознавание речи (как в официальном demo Vosk)
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
}
