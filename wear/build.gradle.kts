plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val ciBuild = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
/** The private key Google Play uploads are signed with. Only CI has it (repository secrets); without it the bundle is unsigned. */
val uploadKey = System.getenv("UPLOAD_KEYSTORE")?.takeIf { it.isNotBlank() }

android {
    namespace = "dev.runplan.wear"
    compileSdk = 36

    defaultConfig {
        // Must match the phone app for the Wearable Data Layer to connect them.
        applicationId = "dev.runplan"
        minSdk = 30
        targetSdk = 34
        // CI run number, so every build is newer than the last and the in-app updater can compare
        versionCode = ciBuild
        versionName = "0.1.$ciBuild"
    }

    signingConfigs {
        create("shared") {
            storeFile = rootProject.file("keystore/shared-debug.keystore")
            storePassword = "runplan"
            keyAlias = "runplan"
            keyPassword = "runplan"
        }
        if (uploadKey != null) create("upload") {
            storeFile = file(uploadKey)
            storePassword = System.getenv("UPLOAD_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("UPLOAD_KEY_ALIAS")
            keyPassword = System.getenv("UPLOAD_KEYSTORE_PASSWORD")
        }
    }

    // The same two versions as the phone app. A watch app only talks to the phone app with its own id and key.
    flavorDimensions += "store"
    productFlavors {
        create("direct") { dimension = "store" }
        create("play") {
            dimension = "store"
            applicationId = "io.github.spanalytic.runplan"
            targetSdk = 35
            versionCode = ciBuild * 10 + 1   // see the phone app
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("shared") }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("upload")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(project(":voice"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.wear.compose.material)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear)
    implementation(libs.wear.ongoing)
    implementation(libs.play.services.wearable)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)
    // Not used directly: play-services-wearable brings a 2019 one that mishandles permission answers,
    // and the release build's checks refuse it.
    constraints { implementation(libs.androidx.fragment) }
}
