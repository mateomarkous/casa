plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val build = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "ar.mateo.casa"
    compileSdk = 36

    defaultConfig {
        applicationId = "ar.mateo.casa"
        minSdk = 29
        targetSdk = 34
        versionCode = build
        versionName = "1.$build"
    }

    signingConfigs {
        create("release") {
            storeFile = file("../release.jks")
            // La contraseña viene del secreto CASA_KEY_PASS de GitHub (mientras no esté cargado, usa la de antes)
            val pass = System.getenv("CASA_KEY_PASS")?.takeIf { it.isNotBlank() } ?: "casaapp"
            storePassword = pass
            keyAlias = "casa"
            keyPassword = pass
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    lint { checkReleaseBuilds = false; abortOnError = false }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-home:+")
    implementation("com.google.android.gms:play-services-home-types:+")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
