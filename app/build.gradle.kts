import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Din TMDB-nyckel kan läggas i local.properties (raden: tmdb.key=DIN_NYCKEL) så slipper du skriva den på TV:n.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Signeringsnyckeln för vänversionen (skapas en gång, se keystore/LÄS-MIG.txt). Får ALDRIG tappas bort.
val vannerKeyProps = Properties().apply {
    val f = rootProject.file("keystore/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// GitHub-repot där vänversionen publiceras, t.ex. github.repo=johan/skridelimate i local.properties.
val githubRepo: String = localProps.getProperty("github.repo", "").trim()
val vannerUpdateUrl: String = localProps.getProperty("update.url", "").trim().ifBlank {
    if (githubRepo.isNotBlank()) "https://github.com/$githubRepo/releases/latest/download/update.json" else ""
}

// Versionsnummer för vänversionen: sätts av publicera.ps1, annars "minuter sedan 1970" så att varje bygge blir nyare.
val vannerVersionCode: Int = (findProperty("vannerVersionCode") as String?)?.toIntOrNull()
    ?: (System.currentTimeMillis() / 60_000).toInt()
val vannerVersionName: String = (findProperty("vannerVersionName") as String?) ?: "1.0-dev"

// Testversion (-Pbeta=true): egen app bredvid den riktiga ("Fullmoon BETA"), som hämtar sina
// uppdateringar från releasen "beta" i stället för den som vännerna får.
val isBeta: Boolean = (findProperty("beta") as String?) == "true"
val betaUpdateUrl: String =
    if (githubRepo.isNotBlank()) "https://github.com/$githubRepo/releases/download/beta/update.json" else ""
val vannerName = if (isBeta) "Fullmoon BETA" else "Fullmoon IPTV"

android {
    namespace = "se.soffan.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "se.soffan.tv"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "TMDB_KEY", "\"${localProps.getProperty("tmdb.key", "").trim()}\"")
        buildConfigField("String", "UPDATE_URL", "\"\"")
        buildConfigField("String", "APP_NAME", "\"SkrideliMate\"")
        buildConfigField("boolean", "FULLMOON", "false")
    }

    signingConfigs {
        if (vannerKeyProps.getProperty("storeFile") != null) {
            create("vanner") {
                storeFile = rootProject.file(vannerKeyProps.getProperty("storeFile"))
                storePassword = vannerKeyProps.getProperty("storePassword")
                keyAlias = vannerKeyProps.getProperty("keyAlias")
                keyPassword = vannerKeyProps.getProperty("keyPassword")
            }
        }
    }

    // Två utgåvor av samma app:
    //  egen   – din version (samma som förut, behåller dina inställningar)
    //  vanner – versionen du delar med vänner: eget app-id, egen nyckel och automatiska uppdateringar
    flavorDimensions += "utgava"
    productFlavors {
        create("egen") {
            dimension = "utgava"
            applicationId = "se.soffan.tv"
            resValue("string", "app_name", "SkrideliMate")
            signingConfig = signingConfigs.getByName("debug")
        }
        create("vanner") {
            dimension = "utgava"
            applicationId = if (isBeta) "se.skridelimate.tv.beta" else "se.skridelimate.tv"
            versionCode = vannerVersionCode
            versionName = vannerVersionName + if (isBeta) "-beta" else ""
            resValue("string", "app_name", vannerName)
            buildConfigField("String", "APP_NAME", "\"$vannerName\"")
            buildConfigField("boolean", "FULLMOON", "true")
            buildConfigField("String", "UPDATE_URL", "\"${if (isBeta) betaUpdateUrl else vannerUpdateUrl}\"")
            signingConfig = signingConfigs.findByName("vanner") ?: signingConfigs.getByName("debug")
        }
    }

    buildTypes {
        release {
            // Optimerad version: mycket snabbare på TV:n än debug-versionen.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Signeringen väljs per utgåva (se productFlavors ovan).
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")

    // Compose for TV
    implementation("androidx.tv:tv-material:1.0.0")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Videouppspelning (HLS, MPEG-TS, MP4, MKV …)
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    // Bilder (affischer, logotyper)
    implementation("io.coil-kt:coil-compose:2.7.0")

    // FileProvider för att installera uppdateringar
    implementation("androidx.core:core:1.13.1")

    // QR-kod för inställning från mobilen
    implementation("com.google.zxing:core:3.5.3")

    // Nätverk
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Installerar Compose färdigoptimerade kod-profiler på TV:n → snabbare start och mjukare scroll
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
}
