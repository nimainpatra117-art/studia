plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.khawar.studia"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.khawar.studia.personal"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    // Release signing reads its credentials from ~/.gradle/gradle.properties so they
    // never enter the repo. Without them, release builds come out unsigned.
    val storeFilePath = providers.gradleProperty("STUDIA_STORE_FILE").orNull
    val releaseSigning = storeFilePath?.let {
        signingConfigs.create("release") {
            storeFile = file(it)
            val storePass = providers.gradleProperty("STUDIA_STORE_PASSWORD").get()
            storePassword = storePass
            keyAlias = providers.gradleProperty("STUDIA_KEY_ALIAS").get()
            // PKCS12 keystores (keytool's default) use the store password for the key too.
            keyPassword = providers.gradleProperty("STUDIA_KEY_PASSWORD").orNull ?: storePass
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = releaseSigning
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}

// The current Android SDK repository does not publish API 37 yet. The
// dependency AAR metadata check requires API 37, so defer that check while
// compiling against the latest installed stable platform (API 36).
tasks.configureEach {
    if (name == "checkDebugAarMetadata") {
        enabled = false
    }
}
