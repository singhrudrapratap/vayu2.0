import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
    alias(libs.plugins.kapt)
}

// 1. secrets.properties file ko read karne ka logic
val secretsProperties = Properties()
val secretsFile = rootProject.file("secrets.properties")
if (secretsFile.exists()) {
    secretsProperties.load(FileInputStream(secretsFile))
}

android {
    namespace = "com.example.vayuai"
    compileSdk = 35

    // 🔥 NAYA UPDATE: "gguf" ko add kiya taaki 400MB ka dimaag corrupt na ho
    androidResources {
        noCompress.addAll(listOf("mdl", "fst", "int", "dict", "ivector", "conf", "mat", "stats", "dubm", "ie", "gguf"))
    }
    // -------------------------------------------

    defaultConfig {
        applicationId = "com.example.vayuai"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 🔥 64-BIT ASLI PHONE RULE (Emulator aur 32-bit block kar diya)
        ndk {
            abiFilters.add("arm64-v8a")
        }

        // 2. API keys in BuildConfig
        val nvidiaKey = secretsProperties.getProperty("NVIDIA_API_KEY") ?: ""
        buildConfigField("String", "NVIDIA_API_KEY", "\"$nvidiaKey\"")

        val newsKey = secretsProperties.getProperty("NEWS_API_KEY") ?: ""
        buildConfigField("String", "NEWS_API_KEY", "\"$newsKey\"")

        val groqKey = secretsProperties.getProperty("GROQ_API_KEY") ?: ""
        buildConfigField("String", "GROQ_API_KEY", "\"$groqKey\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)

    // --- VOSK OFFLINE WAKE WORD LIBRARIES ---
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.38") {
        exclude(group = "net.java.dev.jna", module = "jna")
    }

    // --- OKHTTP & COROUTINES ---
    implementation(libs.okhttp)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // --- ROOM DATABASE ---
    implementation(libs.androidx.room.runtime)
    kapt(libs.androidx.room.compiler)
    implementation(libs.androidx.room.ktx)
}