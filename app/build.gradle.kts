plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "gtd.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        // Provisional: the final id comes with the final name, and installs as a different app.
        applicationId = "gtd.app.prototipo"
        minSdk = 29
        targetSdk = 36
        versionCode = 4
        versionName = "0.3.1"
        // Phones and the computers that imitate them. 32-bit Intel phones no longer exist.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    // A list of dependencies encrypted for Google, which F-Droid does not accept.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    // They come already stripped. Doing it again would give another file where there is an NDK.
    packaging { jniLibs { keepDebugSymbols += "**/*.so" } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(project(":sync-android"))
    implementation(project(":nextcloud-tasks"))
    implementation(libs.activity.compose)
    implementation(libs.sqlite.bundled)
    implementation(libs.glance)
    androidTestImplementation(libs.android.test.runner)
    androidTestImplementation(libs.android.test.junit)
    androidTestImplementation(libs.android.test.compose)
    androidTestImplementation(libs.android.test.espresso)
}
