// SPDX-License-Identifier: AGPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Versione per i negozi di app (Google Play, App Store): senza le funzioni che i negozi vietano,
// come il blocco della pubblicità di altre app (ADR-0042). Si compila con -Peduwisp.negozio=true.
val perNegozio = providers.gradleProperty("eduwisp.negozio").orNull == "true"

android {
    namespace = "org.eduwisp.family"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        // App sul telefono personale del figlio (ADR-0024), fuori da Google Play.
        applicationId = "org.eduwisp.family"
        minSdk = 24
        targetSdk = 36
        versionCode = 12
        versionName = "1.1.0"
        buildConfigField("boolean", "BLOCCO_PUBBLICITA", (!perNegozio).toString())
    }

    androidResources {
        // Lingua dell'app sceglibile nelle impostazioni di Android (13 e successivi).
        generateLocaleConfig = true
    }

    buildTypes {
        debug {
            // Solo per provare con un server locale sull'emulatore (http://10.0.2.2:8000).
            manifestPlaceholders["reteConfig"] = "@xml/network_security_config_debug"
        }
        release {
            manifestPlaceholders["reteConfig"] = "@xml/network_security_config"
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time e simili su Android 7 (prima di Android 8 non ci sono).
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }

    // Build riproducibili: niente blocco di metadati delle dipendenze nell'APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.zxing.embedded)
    testImplementation(libs.junit)
    // org.json reale per i test sulla JVM (in android.jar è solo uno stub).
    testImplementation(libs.json)
}
