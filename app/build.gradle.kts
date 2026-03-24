import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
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

    // --- YAHAN ADD KIYA HAI NOCOMPRESS LOGIC ---
    // Ye Vosk model ki files ko dabne (compress hone) se rokega
    androidResources {
        noCompress.addAll(listOf("mdl", "fst", "int", "dict", "ivector", "conf", "mat", "stats", "dubm", "ie"))
    }
    // -------------------------------------------

    defaultConfig {
        applicationId = "com.example.vayuai"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 2. Yahan hum API key ko BuildConfig mein set kar rahe hain
        val apiKey = secretsProperties.getProperty("NVIDIA_API_KEY") ?: ""
        buildConfigField("String", "NVIDIA_API_KEY", "\"$apiKey\"")
    }

    // 3. BuildConfig generate karne ke liye isko enable karna zaroori hai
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
    // 1. JNA ko wapas laaye hain taaki app crash na ho
    implementation("net.java.dev.jna:jna:5.13.0@aar")

    // 2. Vosk wali line mein 'exclude' lagaya hai taaki Duplicate Error na aaye
    implementation("com.alphacephei:vosk-android:0.3.38") {
        exclude(group = "net.java.dev.jna", module = "jna")
    }
}