plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing (D92). The key and its password never live in the repository
// or in a file: release.ps1 asks the author for the password and passes it
// through the environment for one build only.
val releaseKeystore: String? = System.getenv("SERENAS_KEYSTORE")
val releasePassword: String? = System.getenv("SERENAS_KEY_PASSWORD")

android {
    signingConfigs {
        if (releaseKeystore != null && releasePassword != null) create("release") {
            storeFile = file(releaseKeystore)
            storePassword = releasePassword
            keyAlias = "serenas"
            keyPassword = releasePassword
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.findByName("release")
            // D102: R8 drops the unused parts of the libraries (most of the 26 MB APK) and
            // unused resources. Keep each release's mapping.txt to read its stack traces.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // D99: development builds live next to the author's everyday release install
        // instead of replacing it (a different key could not update it anyway).
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
        }
        // D102: the release build as R8 shapes it, but as "Serenas (dev)" with the debug key,
        // so it can be checked on the phone without the release key.
        create("r8test") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-r8"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
        // D99, one-off: the release key but debuggable, so the author's data can be put
        // into the release package with run-as. Never published: release.ps1 -Migration.
        create("migration") {
            initWith(getByName("release"))
            isDebuggable = true
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    namespace = "app.serenas"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.serenas"
        minSdk = 29  // D34
        targetSdk = 36
        versionCode = 3
        versionName = "0.1.2"
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Marketing screenshots of the real screens with made-up data, rendered on the JVM (Robolectric).
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { test ->
            // Written only when asked: ./gradlew :app:testDebugUnitTest -Pscreenshots
            if (project.hasProperty("screenshots")) {
                test.systemProperty("screenshots.dir", rootProject.file("../public/docs/img").absolutePath)
                test.outputs.upToDateWhen { false }
            }
        }
    }
}

dependencies {
    implementation(project(":core"))

    implementation(platform("androidx.compose:compose-bom:2026.02.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation(platform("androidx.compose:compose-bom:2026.02.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("junit:junit:4.13.2")
}
