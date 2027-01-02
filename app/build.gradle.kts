import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.steven.nightlybudget"
    // Built against Android 17 QPR2 (API 37.2) so every API the app calls exists at compile time,
    // and it runs on Android 17. The target stays Android 16 (API 36), the release this phone is
    // on: targeting a platform one level ahead would opt the app into behaviour changes the driver
    // cannot test yet. minSdk 26 is the floor the store, the widget and Glance support.
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.steven.nightlybudget"
        minSdk = 26
        targetSdk = 36
        // The on-device smoke suite: the only check that proves the real store, the real clock and a
        // real Compose tree work on the phone rather than only under Robolectric.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 152
        versionName = "11.83"

        ndk {
            // The bundled text recogniser ships native libraries; package only phone ABIs so the
            // debug APK stays a sensible download size.
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
            // `-PemuAbi` adds the emulator's ABI so the same build can be checked in a VM.
            // Phones keep the two ABIs above, so the shipped APK is unchanged.
            if (project.hasProperty("emuAbi")) abiFilters += "x86_64"
        }
    }

    // Release signing comes from keystore.properties, which is never committed. Without it the
    // release build stays unsigned instead of quietly producing an APK nobody can install.
    val keystoreProperties = rootProject.file("keystore.properties")
    val signing = keystoreProperties.takeIf { it.exists() }?.let { file ->
        val properties = Properties()
        file.inputStream().use { properties.load(it) }
        properties
    }

    signingConfigs {
        if (signing != null) {
            create("release") {
                storeFile = rootProject.file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            // A Play upload should not be a 37 MB unminified APK. R8 with the default optimize
            // rules; the libraries this app uses (Compose, Haze, Glance, ML Kit) ship their own
            // consumer rules, and the launch + screens are checked after shrinking.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // The Money tab prints the version so an installed APK can be identified without adb.
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.window:window:1.5.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("com.plaid.link:sdk-core:6.4.0")
    // Frosted chrome (material-3-frosted skill): real backdrop blur for the app bar and the nav
    // capsule, over the content that scrolls beneath them. All Haze artifacts share one version.
    implementation("dev.chrisbanes.haze:haze:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur-materials:2.2.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")
    // A widget the launcher forgot to redraw still follows the clock while the app is shut.
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // Offer screenshots are read by the text recogniser bundled in the app, so it works offline.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Play Billing sells the Pro options (tax pack, mileage deduction, sealed weekly backup).
    implementation("com.android.billingclient:billing-ktx:8.3.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    // createComposeRule launches an empty ComponentActivity; this manifest declares it (debug only).
    debugImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    // Composes the real widget on the JVM: the only way to catch a widget crash without a device.
    testImplementation("androidx.glance:glance-appwidget-testing:1.2.0")
}
