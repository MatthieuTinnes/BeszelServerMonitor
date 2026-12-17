plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.matthieu.beszelservermonitor"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.matthieu.beszelservermonitor"
        minSdk = 26
        targetSdk = 37
        versionCode = providers.gradleProperty("VERSION_CODE").get().toInt()
        versionName = providers.gradleProperty("VERSION_NAME").get()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // F-Droid's scanner rejects the encrypted dependency metadata block AGP adds to the APK
    // signing block, and its reproducible-build check compares our signed APK with its rebuild.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // AGP strips native libraries by default even when they're prebuilt binaries pulled in from a
    // dependency's AAR (e.g. datastore's libdatastore_shared_counter.so) rather than compiled by
    // this project. The stripped output depends on the exact NDK strip tool available in the build
    // environment, so it isn't reproducible across machines: F-Droid's rebuild would produce
    // different bytes for the same .so than ours. Keeping them unstripped removes that variable.
    packaging {
        jniLibs {
            keepDebugSymbols.add("**/*.so")
        }
    }

    // The release workflow signs through AGP rather than running zipalign + apksigner on the
    // unsigned APK: re-aligning changes the zip entries' padding, so the published APK would no
    // longer match F-Droid's rebuild byte for byte and its reproducible-build check would fail.
    // Without KEYSTORE_FILE (local builds, F-Droid) the release APK stays unsigned.
    signingConfigs {
        val keystorePath = providers.environmentVariable("KEYSTORE_FILE").orNull
        if (!keystorePath.isNullOrBlank()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Robolectric reaches into jdk.internal.access.SharedSecrets to fake raw
                // FileDescriptors when booting the SDK 36 sandbox; JDK 17+ hides it unless exported.
                it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
                // The store screenshot generator renders every screen many times and overwrites
                // fastlane/metadata: it only runs when asked for with -PstoreScreenshots
                // (see docs/store-screenshots.md), never as part of `test`.
                if (providers.gradleProperty("storeScreenshots").isPresent) {
                    it.filter.includeTestsMatching("*.storescreenshots.*")
                    it.outputs.upToDateWhen { false }
                } else {
                    it.exclude("**/storescreenshots/**")
                }
            }
        }
    }
    androidResources {
        // English is the default locale (values/), French lives in values-fr/.
        localeFilters += listOf("en", "fr")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.biometric)

    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    // Store screenshot generator (storescreenshots/): renders the real screens on the JVM.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    debugImplementation(libs.androidx.ui.test.manifest)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
