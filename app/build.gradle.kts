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
        targetSdk = 36 // il minimo per il Play Store dal 31/08/2026
        versionCode = 61
        versionName = "0.41.0"
        // Il ricevitore AirPlay (src/main/cpp): telefoni a 64 e 32 bit, ed emulatore.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    ndkVersion = "27.0.12077973"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }

    // Pacchetto del Play Store: tutte le lingue nell'APK di base, perche' il servizio avviato dalla shell legge solo quello.
    bundle { language { enableSplit = false } }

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
            // R8 toglie il codice inutilizzato delle librerie e mette nel pacchetto il file con cui il Play Store legge
            // gli errori; il codice dell'app resta com'e' (vedi proguard-rules.pro).
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Nomi delle funzioni di libairplay.so, per gli errori del codice nativo sul Play Store.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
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

    // Test unitari sul PC (gradle testDebugUnitTest): le classi di Android rispondono coi valori di base.
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation("androidx.car.app:app:1.4.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    // Solo Android 11: per leggere dal TLS di sistema il materiale di chiave dell'accoppiamento
    // del Debug wireless (adb/AdbPairing.kt). Libreria Apache-2.0 dentro l'APK, nessuna app esterna.
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
    // Riproduttore della radio via internet (radio/Radio.kt): flussi MP3, AAC e HLS. Apache-2.0, dentro l'APK.
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")
    // Cavi OBD USB (obd/ObdUsb.kt): i chip seriali FTDI, CH340, CP210x, PL2303 e CDC. MIT, dentro l'APK.
    implementation("com.github.mik3y:usb-serial-for-android:3.9.0")
    // Test unitari sul PC (app/src/test): .\build.ps1 testDebugUnitTest
    testImplementation("junit:junit:4.13.2")
    // org.json vero: quello di android.jar sul PC non fa niente (Backup, FuelTrip, FuelPrices).
    testImplementation("org.json:json:20240303")
}
