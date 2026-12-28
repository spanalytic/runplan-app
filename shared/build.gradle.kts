import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

// The screens, the saved data and everything else the Android and iPhone apps have in common.
// Android's own parts (service, widgets, updater, watch link) are in :app; the iPhone's are in
// src/iosMain here and in ios/ (Swift).
kotlin {
    jvmToolchain(17)
    androidTarget { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
            binaryOption("bundleId", "dev.runplan.shared")
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(libs.cmp.runtime)
            api(libs.cmp.foundation)
            api(libs.cmp.material3)
            api(libs.cmp.ui)
            api(libs.cmp.material.icons)
            api(libs.cmp.lifecycle.runtime.compose)
            api(libs.cmp.navigation.compose)
            implementation(libs.cmp.components.resources)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
            implementation(libs.atomicfu)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        androidMain.dependencies {
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.activity.compose)
            implementation(libs.osmdroid)
        }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
}

android {
    namespace = "dev.runplan.shared"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

compose.resources { packageOfResClass = "dev.runplan.shared.res" }
