plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// URL zip assets halaman mushaf. Di GitHub Actions otomatis diisi:
// https://github.com/<owner>/<repo>/releases/download/quran-assets/quran-pages.zip
val assetsUrl: String = (findProperty("assetsUrl") as String?)
    ?: "https://github.com/USERNAME/FihaQuran/releases/download/quran-assets/quran-pages.zip"

val ciVersionCode: Int = (findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val keystoreFile: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "com.fiha.quran"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fiha.quran"
        minSdk = 24
        targetSdk = 34
        versionCode = ciVersionCode
        versionName = "1.0.0"
        buildConfigField("String", "ASSETS_URL", "\"$assetsUrl\"")
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            if (keystoreFile != null) {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Tanpa secret keystore -> ditandatangani debug key (tetap bisa di-install).
            signingConfig = if (keystoreFile != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/*.version",
                "/META-INF/*.kotlin_module",
                "/kotlin/**",
                "/DebugProbesKt.bin"
            )
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

// Sengaja TANPA dependency (tanpa AndroidX/Compose) supaya APK sangat kecil.
dependencies {
}
