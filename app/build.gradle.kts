import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

// Screenshot baselines live in the repo, next to the tests that draw them:
//   ./gradlew :app:recordRoborazziDebug   (after an intended UI change)
//   ./gradlew :app:verifyRoborazziDebug   (fails on any unintended change)
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

// Upload key, kept out of the repo. CI writes keystore.properties from secrets.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// Google Maps key (restricted to this package and its signing SHA-1s), never
// committed: MAPS_API_KEY from the environment (CI secret) or local.properties.
// Without one the app falls back to the bundled dot map.
val mapsApiKey: String = providers.environmentVariable("MAPS_API_KEY").orNull?.takeIf { it.isNotBlank() }
    ?: Properties().run {
        val file = rootProject.file("local.properties")
        if (file.exists()) file.inputStream().use { load(it) }
        getProperty("MAPS_API_KEY").orEmpty()
    }

android {
    namespace = "me.aashishvanand.speed"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "me.aashishvanand.speed"
        minSdk = 24
        targetSdk = 37
        versionCode = providers.gradleProperty("app.versionCode").get().toInt()
        versionName = providers.gradleProperty("app.versionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["mapsApiKey"] = mapsApiKey
        buildConfigField("boolean", "HAS_MAPS_KEY", mapsApiKey.isNotEmpty().toString())
    }

    signingConfigs {
        if (keystoreProperties.isNotEmpty()) {
            create("upload") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("upload")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time on API 24–25.
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // Emulator matrix for the instrumented smoke test, run on demand:
        //   ./gradlew :app:formFactorsGroupDebugAndroidTest
        // TV isn't here: Gradle Managed Devices has no Android TV system images.
        managedDevices {
            localDevices {
                create("phone") {
                    device = "Pixel 8"
                    apiLevel = 34
                    systemImageSource = "aosp-atd"
                }
                create("tablet") {
                    device = "Pixel Tablet"
                    apiLevel = 34
                    systemImageSource = "aosp-atd"
                }
                create("fold") {
                    device = "Pixel Fold"
                    apiLevel = 34
                    systemImageSource = "aosp-atd"
                }
            }
            groups {
                create("formFactors") {
                    targetDevices.add(localDevices["phone"])
                    targetDevices.add(localDevices["tablet"])
                    targetDevices.add(localDevices["fold"])
                }
            }
        }
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric reflects into java.io on JDK 17+.
            it.jvmArgs(
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
                "--enable-native-access=ALL-UNNAMED"
            )
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(project(":data"))

    // androidx.test needs 1.2.0, but AGP pins the test classpath to the app's
    // version (1.1.0 through maps-compose), which then can't resolve.
    constraints { implementation(libs.androidx.concurrent.futures) }
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.compose.material3.adaptive.layout)
    implementation(libs.compose.material3.adaptive.navigation)
    implementation(libs.tv.material)
    implementation(libs.androidx.window)
    implementation(libs.maps.compose)
    implementation(libs.play.services.maps)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.window.testing)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.rule)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.compose.ui.test.junit4)
}
