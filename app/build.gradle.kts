import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.dagger.hilt)
}

// Release signing credentials are supplied locally via keystore.properties (gitignored),
// never hardcoded here. Until that file exists, release builds simply have no
// signingConfig assigned (same as before), so this is a no-op for local/CI builds
// that aren't producing a real release artifact.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

fun signingValue(property: String, environment: String): String? =
    keystoreProperties.getProperty(property) ?: System.getenv(environment)

android {
    namespace = "com.memoryvault.app"
    // 36.1 (SDK extension level 20): androidx.pdf needs a compile SDK of extension level 19 or higher. The app still targets 36.
    compileSdk {
        version = release(36) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.memoryvault.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        // The upload key comes from keystore.properties (git-ignored) or MEMORYVAULT_* environment variables, never from a committed file.
        if (signingValue("storeFile", "MEMORYVAULT_STORE_FILE") != null) {
            create("release") {
                storeFile = file(signingValue("storeFile", "MEMORYVAULT_STORE_FILE")!!)
                storePassword = signingValue("storePassword", "MEMORYVAULT_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "MEMORYVAULT_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "MEMORYVAULT_KEY_PASSWORD")
            }
        }
    }

    // The exported Room schemas (one file per database version) are test assets for MigrationTest.
    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }

    // The measurement build: a debug build under its own application id (com.memoryvault.app.lab), so quality runs and
    // experiments have their own data folder and can never open, change or re-embed the real vault of the installed app.
    // Build and test it with -Plab: ./gradlew :app:assembleLab :app:assembleLabAndroidTest -Plab
    testBuildType = if (project.hasProperty("lab")) "lab" else "debug"

    buildTypes {
        create("lab") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".lab"
            matchingFallbacks += "debug"
        }
        release {
            if (signingValue("storeFile", "MEMORYVAULT_STORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            // The native engines (LiteRT-LM, SQLCipher) are shipped for arm64-v8a and x86_64; ship arm64 only for real devices.
            // For a release build that must run on the emulator: -Pabis=arm64-v8a,x86_64
            val abis = (project.findProperty("abis") as String?) ?: "arm64-v8a"
            ndk { abiFilters += abis.split(",").map { it.trim() } }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // The release build (R8 and all) under the lab application id and debug key, to run it on the phone next to the real app.
        create("labRelease") {
            initWith(getByName("release"))
            applicationIdSuffix = ".lab"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }

    packaging {
        // Native libraries are extracted to disk at install time. Needed first by llama.cpp (removed, task P9.4); every
        // measurement of LiteRT-LM on the phone was made this way, so it stays until a device run shows the other works.
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // DataStore
    implementation(libs.androidx.datastore)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.pdf.document.service)
    implementation(libs.mlkit.text.recognition.devanagari)
    implementation(libs.mlkit.document.scanner)

    // ML Kit OCR

    implementation(libs.mlkit.text.recognition)

    // On-device text embeddings (model bundled in assets)
    implementation(libs.mediapipe.tasks.text)

    // SAF folder auto-indexing
    implementation(libs.androidx.documentfile)

    // Security
    implementation(libs.tink.android)
    // Only the compatibility test uses the deprecated library, to write files the way earlier versions did.
    androidTestImplementation(libs.androidx.security.crypto)
    implementation(libs.androidx.biometric)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    // Unit tests
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.okhttp.mockwebserver)

    // Instrumented tests
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.room.testing)
    // Google's LiteRT-LM runtime: runs the language model on the GPU or CPU (see ml/llm).
    implementation(libs.litertlm.android)
    // No test calls it; it keeps the instrumented test runner and Espresso newer than Compose's test library asks for.
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Some tests build multi-megabyte inputs; the default 512 MB test heap is too tight when other tools run alongside.
tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
}
