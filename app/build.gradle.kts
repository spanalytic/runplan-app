plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val ciBuild = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
/** The private key Google Play uploads are signed with. Only CI has it (repository secrets); without it the bundle is unsigned. */
val uploadKey = System.getenv("UPLOAD_KEYSTORE")?.takeIf { it.isNotBlank() }

android {
    namespace = "dev.runplan.app"
    compileSdk = 36

    defaultConfig {
        // Same applicationId as the watch app: required for the Wearable Data Layer.
        applicationId = "dev.runplan"
        minSdk = 26
        targetSdk = 35
        // CI run number, so every build is newer than the last and the in-app updater can compare
        versionCode = ciBuild
        versionName = "0.1.$ciBuild"
    }

    signingConfigs {
        // Shared, committed key so CI builds of phone + watch always match and update in place.
        // Fine for personal sideloading only: Google Play builds never use it.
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

    // Two versions of the same app. They have different ids, so both can be on one phone.
    flavorDimensions += "store"
    productFlavors {
        // Sideloaded from GitHub, updates itself (src/direct). Keep its id and key: installed copies depend on them.
        create("direct") { dimension = "store" }
        // Google Play: no self-updater (Play forbids it), newer target. The id can never change once uploaded.
        create("play") {
            dimension = "store"
            applicationId = "io.github.spanalytic.runplan"
            targetSdk = 36
            // Play needs every phone and watch upload to have its own code: phone ends in 0, watch in 1
            versionCode = ciBuild * 10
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
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.play.services.wearable)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)
    implementation(libs.osmdroid)
}
