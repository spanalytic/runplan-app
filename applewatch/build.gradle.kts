plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// The Apple Watch app, apart from its screens, which are Swift (ios/Watch). Recording, coaching and what
// the watch and phone send each other are core's, as on the Galaxy Watch (:wear); this module is the
// watch's GPS, voice, buzzes, files and link to the iPhone.
kotlin {
    listOf(watchosArm64(), watchosDeviceArm64(), watchosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Watch"
            isStatic = true
            export(project(":core"))
            binaryOption("bundleId", "dev.runplan.watch")
        }
    }
    sourceSets {
        watchosMain.dependencies { api(project(":core")) }
        watchosTest.dependencies { implementation(kotlin("test")) }
    }
}
