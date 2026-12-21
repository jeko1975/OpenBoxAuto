plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.openboxauto"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.openboxauto"
        minSdk = 29
        targetSdk = 34
        versionCode = 24
        versionName = "0.18.0"
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    // Firma della release: solo da variabili d'ambiente (i secret di GitHub Actions, vedi
    // .github/workflows/release.yml), mai chiavi o password nel repository. Senza
    // OPENBOX_KEYSTORE_FILE la release esce non firmata (app-release-unsigned.apk), mai con
    // la chiave di debug.
    val releaseKeystore = System.getenv("OPENBOX_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
    signingConfigs {
        if (releaseKeystore != null) create("release") {
            storeFile = file(releaseKeystore)
            storePassword = System.getenv("OPENBOX_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("OPENBOX_KEY_ALIAS")
            keyPassword = System.getenv("OPENBOX_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.car.app:app:1.4.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")}
