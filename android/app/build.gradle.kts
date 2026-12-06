plugins {
    id("com.android.application")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    id("com.google.devtools.ksp")
}

// The cache server address. Override with -Pvoimakiikari.baseUrl=... or the
// VOIMAKIIKARI_BASE_URL environment variable, for example to test against a local server.
val baseUrl: String = ((findProperty("voimakiikari.baseUrl") as String?)
    ?: System.getenv("VOIMAKIIKARI_BASE_URL")
    ?: "https://api.voimakiikari.net/")
    .let { if (it.endsWith("/")) it else "$it/" }

// Version: the release workflow passes -Pvoimakiikari.versionName from the git tag
// (v0.2.0-beta.1 -> 0.2.0-beta.1) and the matching versionCode, see android/RELEASING.md.
val appVersionName: String = (findProperty("voimakiikari.versionName") as String?) ?: "0.1.0-dev"
val appVersionCode: Int = (findProperty("voimakiikari.versionCode") as String?)?.toInt() ?: 1

// Release signing comes only from the environment (GitHub secrets in CI); the key is never in the repo.
val releaseKeystore: String? = System.getenv("VOIMAKIIKARI_KEYSTORE")?.takeIf { it.isNotBlank() }

android {
    namespace = "fi.voimakiikari.app"
    // Compose 1.13 (BOM 2026.11.01) needs to be compiled against API 37.1 or later.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "fi.voimakiikari"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "BASE_URL", "\"$baseUrl\"")
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("VOIMAKIIKARI_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("VOIMAKIIKARI_KEY_ALIAS")
                keyPassword = System.getenv("VOIMAKIIKARI_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            // Without the keystore variables the release APK is left unsigned (local builds).
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        localeFilters += listOf("en", "fi")
    }
}

dependencies {
    implementation(project(":registry"))

    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.work:work-runtime:2.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
