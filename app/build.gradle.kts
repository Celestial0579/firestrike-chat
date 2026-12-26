// SPDX-License-Identifier: Apache-2.0

import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    // Store screenshots: JVM screenshot tests (StoreScreenshotsTest), rendered during `test`.
    alias(libs.plugins.paparazzi)
}

// App identity and version live in gradle.properties (single place).
val appId: String = providers.gradleProperty("APP_ID").get()
val appName: String = providers.gradleProperty("APP_NAME").get()
val appVersionCode: Int = providers.gradleProperty("VERSION_CODE").get().toInt()
val appVersionName: String = providers.gradleProperty("VERSION_NAME").get()
val sourceUrl: String = providers.gradleProperty("SOURCE_URL").orElse("").get().trim()
require(sourceUrl.isEmpty() || (sourceUrl.startsWith("https://") && !sourceUrl.contains("OWNER/REPO"))) {
    "SOURCE_URL in gradle.properties must be empty or the real https:// repository URL"
}
val privacyUrl: String = providers.gradleProperty("PRIVACY_URL").orElse("").get().trim()
require(privacyUrl.startsWith("https://") && privacyUrl.none { it.isWhitespace() || it == '"' || it == '\\' }) {
    "PRIVACY_URL in gradle.properties must be the https:// address of the privacy policy"
}

// Release signing: environment variables first, then the git-ignored keystore.properties.
// Without either, release outputs are built unsigned.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

fun signingValue(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("RELEASE_STORE_FILE", "storeFile")

android {
    namespace = "io.github.celestial0579.owuiclient"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    // Wake word frontend (src/main/cpp): AGP 8.13's default NDK, installed in the build image.
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = appId
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        resValue("string", "app_name", appName)
        buildConfigField("String", "SOURCE_URL", "\"" + sourceUrl.replace("\\", "").replace("\"", "") + "\"")
        buildConfigField("String", "PRIVACY_URL", "\"" + privacyUrl + "\"")

        // Native wake word frontend: phones (64 and 32 bit ARM) and x86_64 emulators. Also limits
        // the LiteRT libraries to these ABIs.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                // NDK r27: 16 KB page size support must be switched on (default from r28).
                arguments += listOf("-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = signingValue("RELEASE_STORE_PASSWORD", "storePassword")
                keyAlias = signingValue("RELEASE_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("RELEASE_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    // F-Droid: no Google-signed dependency metadata blob in APK/AAB.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        lintConfig = file("lint.xml")
        abortOnError = true
        checkReleaseBuilds = true
        htmlReport = true
        xmlReport = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/previous-compilation-data.bin")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

// -PstoreScreenshots=skip | only: the container build runs the debug unit tests in two calls, so
// the 1 GB layoutlib heap of the store screenshots never meets the other tests' worker. Without
// the property everything runs in one call, as before.
val storeScreenshots = providers.gradleProperty("storeScreenshots").orNull

tasks.withType<Test>().configureEach {
    // Keeps the forked unit-test JVM small for builds on memory-limited machines: one test JVM at a
    // time, restarted every 100 test classes so its heap cannot keep growing.
    maxHeapSize = "512m"
    maxParallelForks = 1
    forkEvery = 100
    // Store screenshots render once, in the debug unit tests; layoutlib needs a larger heap there.
    if (name == "testDebugUnitTest") {
        when (storeScreenshots) {
            "skip" -> {
                maxHeapSize = "768m"
                exclude("**/StoreScreenshotsTest*")
            }
            "only" -> {
                maxHeapSize = "1g"
                filter.includeTestsMatching("*.StoreScreenshotsTest*")
            }
            else -> maxHeapSize = "1g"
        }
    } else {
        exclude("**/StoreScreenshotsTest*")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.litert)

    testImplementation(libs.junit)
    testImplementation(project(":storeshots"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
