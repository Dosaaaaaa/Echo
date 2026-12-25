import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Signing is opt-in: drop a keystore.properties next to the root build file
// (see README) to sign release builds. Without it the build still works and
// falls back to the standard debug signing, so a fresh clone compiles as-is.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasSigning = keystoreProps.getProperty("storeFile")
    ?.let { rootProject.file(it).exists() } == true

android {
    namespace = "com.veil.messages"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.veil.messages"
        minSdk = 26
        targetSdk = 36
        versionCode = 19
        versionName = "1.20-echo"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                // PKCS12 keystore: the key password must match the store password.
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // The phone this is developed against runs a real Echo install holding messages
        // that exist nowhere else. A suffixed applicationId gives the debug build its own
        // package and its own data directory, so it can be installed alongside the real app
        // and used as the test rig. src/debug/res relabels it "Echo (debug)" on the launcher.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // R8, from S08. Two things it buys an app that is only ever sideloaded: a smaller
            // APK, and class and method names that no longer read like a map of the codebase to
            // anyone who pulls it apart. See proguard-rules.pro for what is kept and why.
            isMinifyEnabled = true
            // Without a keystore the APK would otherwise ship unsigned, and Android
            // refuses to install an unsigned APK. Debug signing keeps a fresh clone
            // installable; the debug key is public, so real builds need a keystore.
            signingConfig = signingConfigs.getByName(if (hasSigning) "release" else "debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = true }

    lint {
        // Don't fail the release build on lint warnings for this sideload APK.
        abortOnError = false
        checkReleaseBuilds = false
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/NOTICE.md", "META-INF/LICENSE.md",
                "META-INF/NOTICE", "META-INF/LICENSE",
                "META-INF/DEPENDENCIES", "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    // >= 1.3.0 required for the ActivityResult APIs used with FragmentActivity.
    implementation("androidx.fragment:fragment-ktx:1.8.5")

    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // The blur behind the bars. 1.6.10 is the newest that Kotlin 2.1 and this Compose can read;
    // it asks for no permission.
    implementation("dev.chrisbanes.haze:haze:1.6.10")

    // Encrypted-at-rest storage for messages, credentials and the app-lock PIN.
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    // Biometric / device-credential unlock for the locker.
    implementation("androidx.biometric:biometric:1.1.0")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
