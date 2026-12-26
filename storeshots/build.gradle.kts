// SPDX-License-Identifier: Apache-2.0

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Plain JVM helpers for app/src/test/.../StoreScreenshotsTest: the Android unit test sources are
// compiled against android.jar, which has no java.awt or javax.imageio, so all image code lives here.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Same version as the Paparazzi Gradle plugin, which adds it to the app's unit tests anyway.
    compileOnly(libs.paparazzi)
}
