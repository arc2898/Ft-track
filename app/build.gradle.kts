import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Optional release signing. If `keystore.properties` exists in the project
// root (never committed — see .gitignore), a signed release APK is produced;
// otherwise the release stays unsigned (matching CI, which has no keystore).
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}
val releaseKeystore = keystoreProps.getProperty("storeFile")?.let { rootProject.file(it) }
val hasReleaseSigning = keystorePropsFile.exists() &&
    !keystoreProps.getProperty("storeFile").isNullOrBlank() &&
    releaseKeystore?.exists() == true

android {
    namespace = "com.arc2898.selftrack"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.arc2898.selftrack"
        minSdk = 26
        targetSdk = 37
        versionCode = 112
        versionName = "1.1.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = releaseKeystore
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release") else null
            // NOTE: release optimization (R8 shrink/obfuscate) was breaking
            // release-only runtime behaviour ("app keeps stopping"; debug is
            // the only working build). Keep release robust; re-enable + add
            // keep rules in proguard once verified on-device.
            optimization {
                enable = false
            }
        }

        // Prerelease: same signing/robustness as release, marked "-prerelease".
        create("prerelease") {
            initWith(getByName("release"))
            versionNameSuffix = "-prerelease"
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests {
            // Robolectric needs real resources/manifest to emulate the app.
            isIncludeAndroidResources = true
        }
    }
}

// One JVM per test class: Robolectric boots a full Android environment, and
// app-level singletons (the engine's dispatchers, the SQLiteOpenHelper) plus
// their background threads would otherwise leak from one test class into the
// next and make the suite order-dependent.
tasks.withType<Test>().configureEach {
    forkEvery = 1
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
