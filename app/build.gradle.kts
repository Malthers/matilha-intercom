// Copyright (c) 2026 Malthers
// Matilha Intercom — intercomunicador de moto sem internet.
// Licensed under the MIT License. See the LICENSE file.

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.matilha.intercom"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.matilha.intercom"
        minSdk = 26
        targetSdk = 34
        versionCode = 30500
        versionName = "3.5.0"
    }

    // Duas edições do mesmo código: normal (limite de 6 pessoas) e
    // sem limite. Só muda o teto de participantes do líder.
    flavorDimensions += "edicao"
    productFlavors {
        create("limite6") {
            dimension = "edicao"
            versionCode = 30000
            versionName = "3.0.0"
            buildConfigField("int", "MAX_PARTICIPANTS", "6")
        }
        create("semlimite") {
            dimension = "edicao"
            versionCode = 30500
            versionName = "3.5.0"
            buildConfigField("int", "MAX_PARTICIPANTS", "0")
        }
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
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    testImplementation("junit:junit:4.13.2")
}
