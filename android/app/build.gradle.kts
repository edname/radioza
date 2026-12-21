import java.util.Properties

plugins { id("com.android.application") }

/** Numatytasis serveris. Bandymams su vietiniu: `./gradlew -Pradioza.base=http://10.0.2.2:8091 assembleDebug`. */
val relayBase: String = (findProperty("radioza.base") as String?) ?: "https://radioza.lt"

/**
 * Kur platinama (svetainė ar Google Play): `web` (numatyta, radioza.lt/android – su savaiminiu atnaujinimo
 * pranešimu, Updates.kt) arba `play` (`./gradlew -Pradioza.store=play bundleRelease` – be jo: Play politika draudžia
 * programai atsinaujinti ne per Play). Kitkas – vienodas: tas pats paketas, raktas ir versija.
 */
val store: String = (findProperty("radioza.store") as String?) ?: "web"

/**
 * Pasirašymas. Įprastai – šio kompiuterio `~/.android/debug.keystore` (juo pasirašytos ir ligšiolinės radioza.lt versijos).
 * Google Play versijai arba su `-Pradioza.sign=new` – atskiras raktas iš `~/.radioza-release/release.properties`
 * (storeFile, storePassword, keyAlias, keyPassword). Raktai niekada nelaikomi git'e.
 */
val releaseProps = File(System.getProperty("user.home"), ".radioza-release/release.properties")
val useNewKey = store == "play" || findProperty("radioza.sign") == "new"

android {
    namespace = "lt.radioza"
    compileSdk = 36

    defaultConfig {
        // Nekeisti: jau įdiegta programa atnaujinama tik su tuo pačiu paketu ir tuo pačiu raktu (~/.android/debug.keystore).
        applicationId = "lt.androidaz.worldradio"
        minSdk = 29
        targetSdk = 36 // Play: naujoms programoms ir atnaujinimams nuo 2026-08-31 – 36
        versionCode = 38
        versionName = "0.38"
        buildConfigField("String", "RELAY_BASE", "\"$relayBase\"")
        buildConfigField("String", "STORE", "\"$store\"")
    }

    buildFeatures { buildConfig = true }

    // Viešas APK (radioza.lt/android) pasirašomas tuo pačiu raktu kaip ankstesnės versijos – kitaip atnaujinti ant viršaus
    // neleistų (reikėtų ištrinti programą ir prarasti mėgstamas).
    signingConfigs {
        if (useNewKey) create("release") {
            check(releaseProps.exists()) { "Nėra ${releaseProps.path} – naujo rakto" }
            val rp = Properties().apply { releaseProps.inputStream().use { load(it) } }
            storeFile = file(rp.getProperty("storeFile"))
            storePassword = rp.getProperty("storePassword")
            keyAlias = rp.getProperty("keyAlias")
            keyPassword = rp.getProperty("keyPassword")
        }
        create("radioza") {
            storeFile = file(System.getProperty("user.home") + "/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (useNewKey) "release" else "radioza")
            isMinifyEnabled = false // be išorinių bibliotekų, APK ~3 MB – R8 nereikia
        }
    }

    testOptions { unitTests.isReturnDefaultValues = true } // android.util.Log JVM testuose

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // org.json JVM testams (Android jį turi pats)
}
