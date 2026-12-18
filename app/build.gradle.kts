plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.erl.gaitkeeper"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.erl.gaitkeeper"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.8"
        // -Ptrial builds a separate copy (com.erl.gaitkeeper.trial) that installs alongside the real
        // app, so screenshots and tests never touch real patients.
        if (project.hasProperty("trial")) applicationIdSuffix = ".trial"
    }

    signingConfigs {
        // On GitHub Actions the release key is restored from a secret to the file named in
        // SIGNING_KEYSTORE (the same debug-type key as every earlier release); locally the usual
        // ~/.android/debug.keystore is used.
        getByName("debug") {
            System.getenv("SIGNING_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { storeFile = file(it) }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key so assembleRelease gives an APK you can
            // sideload straight away. Swap in a real key before any store upload.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
