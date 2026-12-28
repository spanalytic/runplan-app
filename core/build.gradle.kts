import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Shared by everything: the Android phone app and Wear OS watch (jvm), the iPhone app (ios) and an
// Apple Watch app (watchos). Only plain Kotlin here, no java.* classes: see Day, Dates and Num.
kotlin {
    jvmToolchain(17)
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

    iosArm64()
    iosSimulatorArm64()
    watchosArm64()
    watchosDeviceArm64()
    watchosSimulatorArm64()

    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
